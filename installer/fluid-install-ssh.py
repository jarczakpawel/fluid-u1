#!/usr/bin/env python3
import argparse
import base64
from collections import deque
from concurrent.futures import ThreadPoolExecutor
import ctypes
from dataclasses import dataclass
import hashlib
from http.client import HTTPException
import ipaddress
import json
import locale
import os
from pathlib import Path
import queue
import re
import shlex
import socket
import ssl
import sys
import threading
import time
import uuid
import tkinter as tk
from tkinter import filedialog, ttk
from urllib.error import HTTPError
from urllib.parse import urlsplit
from urllib.request import Request, urlopen

import certifi
import paramiko
from zeroconf import IPVersion, ServiceBrowser, ServiceInfo, ServiceStateChange, Zeroconf
from fluid_installer_music import InstallerMusic, find_track
from fluid_installer_theme import (
    ACCENT, DANGER, INK, MUTED, SUCCESS, SURFACE, TEXT, FluidRail, InstallerTheme, dark_titlebar,
)


MAGIC = bytes.fromhex("88 1a 47 df")
LIMIT = 1024**3
BLOCK = 256 * 1024
PART = 256 * 1024
CHANNELS = 24
STATE_HOME = "LOCALAPPDATA" if os.name == "nt" else "XDG_CONFIG_HOME"
DATA_DIR = Path(os.environ.get(STATE_HOME) or Path.home() / ".config") / "FluidU1 Installer"
SHA256 = re.compile(r"[0-9a-fA-F]{64}")
GITHUB_RELEASE_REPO = "jarczakpawel/fluid-u1"
PUBLIC_RELEASES_API = f"https://api.github.com/repos/{GITHUB_RELEASE_REPO}/releases"
PUBLIC_ASSET_PREFIX = f"https://github.com/{GITHUB_RELEASE_REPO}/releases/download/"
GITHUB_PAGE_SIZE = 20
SNAPMAKER_SERVICE = "_snapmaker._tcp.local."
PRINTER_SERVICES = [SNAPMAKER_SERVICE, "_moonraker._tcp.local.", "_klipper._tcp.local."]
LOCALES = json.loads(Path(__file__).with_name("fluid-installer-locales.json").read_text(encoding="utf-8"))
ENGLISH_STRINGS = LOCALES[0]["strings"]
if sys.platform.startswith("linux"):
    LOCALES = [item for item in LOCALES if item["direction"] == "ltr"]


def system_locale():
    if os.name == "nt":
        kernel = ctypes.windll.kernel32
        name = ctypes.create_unicode_buffer(85)
        if kernel.LCIDToLocaleName(kernel.GetUserDefaultUILanguage(), name, len(name), 0):
            return name.value
        if kernel.GetUserDefaultLocaleName(name, len(name)):
            return name.value
    return (os.environ.get("LC_ALL") or os.environ.get("LC_MESSAGES")
            or os.environ.get("LANG") or locale.getlocale()[0] or "")


def locale_index(name):
    codes = [item["code"].casefold() for item in LOCALES]
    name = name.replace("_", "-").split(".")[0].split("@")[0].casefold()
    if name in codes:
        return codes.index(name)
    language = name.split("-")[0]
    if language == "zh" and any(part in ("hant", "hk", "mo", "tw") for part in name.split("-")):
        return codes.index("zh-tw")
    if language == "pt":
        return codes.index("pt-pt")
    return next((index for index, code in enumerate(codes) if code.startswith(language + "-")), 0)

REMOTE_COMMON = """
import hashlib
import json
import os
from pathlib import Path
import shutil
import sys
from urllib.request import urlopen

def klipper_status(fields):
    with urlopen('http://127.0.0.1:7125/printer/objects/query?' + fields, timeout=5) as response:
        return json.load(response)['result']['status']

def require_idle():
    status = klipper_status('webhooks&print_stats&idle_timeout&virtual_sdcard&heater_bed&extruder&extruder1&extruder2&extruder3')
    if status['webhooks']['state'] in ('shutdown', 'error'):
        # Nothing prints or heats, and the update may be what gets Klipper running again.
        return
    if (status['webhooks']['state'] != 'ready'
            or status['print_stats']['state'] not in ('standby', 'complete', 'cancelled', 'error')
            or status['idle_timeout']['state'] not in ('Idle', 'Ready')
            or status['virtual_sdcard']['is_active'] is not False):
        raise RuntimeError('Drukarka musi być bezczynna.')
    for name in ('heater_bed', 'extruder', 'extruder1', 'extruder2', 'extruder3'):
        if status[name]['target'] != 0 or status[name]['power'] != 0:
            raise RuntimeError('Wyłącz grzanie przed przygotowaniem aktualizacji.')

def file_sha(path):
    with path.open('rb') as source:
        digest = hashlib.sha256()
        for block in iter(lambda: source.read(262144), b''):
            digest.update(block)
        return digest.hexdigest()

def boot_state():
    slot = next((word.split('=', 1)[1] for word in Path('/proc/cmdline').read_text().split()
                 if word.startswith(('android_slotsufix=', 'androidboot.slot_suffix='))), '')
    return {
        'boot_id': Path('/proc/sys/kernel/random/boot_id').read_text().strip(),
        'slot': slot.lstrip('_'),
    }

def require_no_hold():
    if os.path.lexists('/userdata/.u1-q57-native-kms-hard-hold'):
        raise RuntimeError('Aktywna blokada Q57. Aktualizacja wstrzymana.')

def report_error(error):
    print('ERROR ' + str(error), flush=True)
    sys.exit(1)
"""

RECEIVE = REMOTE_COMMON + """
import fcntl
from http.client import HTTPException
import re
import signal
import socket
import threading
import time
from urllib.request import Request

PART = 262144
FOLDER = Path('/userdata/gcodes/firmware')
BUSY = 'Na drukarce działa już aktualizacja.'
addresses = socket.getaddrinfo
socket.getaddrinfo = lambda *args, **options: sorted(
    addresses(*args, **options), key=lambda row: row[0] != socket.AF_INET)

def finish(text, code):
    try:
        print(text, flush=True)
    finally:
        os._exit(code)

class Image:
    def __init__(self, size, expected):
        self.size, self.expected = size, expected
        self.count = (size + PART - 1) // PART
        self.target = FOLDER / ('Fluid-' + expected[:16] + '.bin')
        self.work = FOLDER / ('.fluid-upload-' + expected[:16])
        self.guard = threading.Lock()
        self.arriving = self.feeding = 0
        self.error = None
        self.work.mkdir(exist_ok=True)
        flags = os.O_RDWR | os.O_CREAT | os.O_NOFOLLOW | os.O_CLOEXEC
        self.data = os.open(self.work / 'image.part', flags, 0o600)
        os.fchmod(self.data, 0o644)
        self.marks = os.open(self.work / 'parts', flags, 0o600)
        self.have = bytearray(os.pread(self.marks, self.count, 0).ljust(self.count, bytes(1)))
        self.stored = sum(self.length(index) for index in range(self.count) if self.have[index])

    def length(self, index):
        return min(PART, self.size - index * PART)

    def missing(self):
        return [index for index in range(self.count) if not self.have[index]]

    def moved(self, amount):
        with self.guard:
            self.arriving += amount

    def store(self, index, data):
        if index == 0 and not data.startswith(bytes.fromhex('88 1a 47 df')):
            raise RuntimeError('Nieprawidłowy nagłówek obrazu.')
        at = index * PART
        try:
            while data:
                written = os.pwrite(self.data, data, at)
                data, at = data[written:], at + written
            with self.guard:
                if not self.have[index]:
                    os.pwrite(self.marks, bytes([1]), index)
                    self.have[index] = 1
                    self.stored += self.length(index)
        except OSError as error:
            raise RuntimeError(str(error)) from error

    def take(self, stream, index):
        left, pieces = self.length(index), []
        try:
            while left:
                piece = stream.read(min(left, 32768))
                if not piece:
                    raise EOFError('connection closed')
                pieces.append(piece)
                left -= len(piece)
                self.moved(len(piece))
            self.store(index, b''.join(pieces))
        finally:
            self.moved(left - self.length(index))

    def feed(self, stream):
        while len(head := stream.read(4)) == 4:
            index = int.from_bytes(head, 'big')
            if index >= self.count:
                raise RuntimeError('Przesyłanie obrazu przerwane.')
            self.take(stream, index)

    def connection(self, client):
        with self.guard:
            self.feeding += 1
        try:
            with client, client.makefile('rb') as stream:
                self.feed(stream)
        except (OSError, EOFError):
            pass
        except Exception as error:
            self.error = error
        finally:
            with self.guard:
                self.feeding -= 1

    def listen(self, listener):
        while True:
            client = listener.accept()[0]
            threading.Thread(target=self.connection, args=(client,), daemon=True).start()

    def download(self, url, given_up):
        failures, start = 0, self.stored
        while (missing := self.missing()) and not given_up.is_set():
            index, before = missing[0], self.stored
            try:
                with urlopen(Request(url, headers={'Range': 'bytes=%d-' % (index * PART)}), timeout=20) as source:
                    if not source.geturl().startswith('https://'):
                        raise OSError('HTTPS')
                    if source.status != 206:
                        for _ in range(index):
                            source.read(PART)
                    while index < self.count and not self.have[index] and not given_up.is_set():
                        self.take(source, index)
                        index += 1
            except (OSError, EOFError, ValueError, HTTPException):
                pass
            except Exception as error:
                self.error = error
                return
            failures = 0 if self.stored > before else failures + 1
            if failures > (4 if self.stored > start else 1):
                break
            time.sleep(failures)
        given_up.set()

    def collect(self, url):
        listener = socket.create_server(('127.0.0.1', 0), backlog=64)
        threading.Thread(target=self.listen, args=(listener,), daemon=True).start()
        given_up = threading.Event()
        if url:
            threading.Thread(target=self.download, args=(url, given_up), daemon=True).start()
        else:
            given_up.set()
        shown = moved = offered = None
        beat = 0
        while self.stored < self.size:
            if self.error:
                raise self.error
            now, reached = time.monotonic(), min(self.size, self.stored + self.arriving)
            if reached != shown:
                moved = now
            if reached != shown or now - beat > 2:
                shown, beat = reached, now
                print('AT', reached, flush=True)
            if url and offered is None and self.stored + self.arriving == 0 and now - moved > 20:
                given_up.set()
            if given_up.is_set() and not self.feeding and (offered is None or now - max(offered, moved) > 15):
                offered = now
                print('PORT', listener.getsockname()[1], bytes(self.have).hex()[1::2], flush=True)
            if now - moved > 180:
                raise RuntimeError('Przesyłanie obrazu przerwane.')
            time.sleep(0.2)
        listener.close()
        print('AT', self.size, flush=True)

    def valid(self):
        os.fsync(self.data)
        return file_sha(self.work / 'image.part') == self.expected

    def clear(self):
        os.ftruncate(self.marks, 0)
        os.ftruncate(self.data, 0)
        self.have, self.stored = bytearray(self.count), 0

def take_over():
    lock = open('/run/fluid-ssh-receive.lock', 'a+')
    for attempt in range(100):
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            break
        except BlockingIOError:
            if attempt % 20 == 0:
                lock.seek(0)
                owner = lock.read().strip()
                try:
                    if b'fluid-ssh-receive' in Path('/proc', owner, 'cmdline').read_bytes():
                        os.kill(int(owner), signal.SIGTERM if attempt < 40 else signal.SIGKILL)
                except (OSError, ValueError):
                    pass
            time.sleep(0.1)
    else:
        raise RuntimeError(BUSY)
    lock.truncate(0)
    lock.write(str(os.getpid()))
    lock.flush()
    return lock

def clean(keep):
    for entry in FOLDER.iterdir():
        if entry.name.startswith('.fluid-upload-') and entry != keep.work and not entry.is_symlink():
            shutil.rmtree(entry, ignore_errors=True)
        elif entry != keep.target and re.fullmatch('Fluid-[0-9a-f]{16}[.]bin', entry.name) and entry.is_file():
            entry.unlink()

def lifeline(image):
    try:
        image.feed(sys.stdin.buffer)
    except Exception:
        pass
    os._exit(1)

def receive():
    size, expected, url = int(sys.argv[1]), sys.argv[2], sys.argv[3]
    if os.geteuid() != 0:
        raise RuntimeError('Wymagany jest dostęp SSH jako root.')
    for path in ('/usr/bin/upfileUnpack', '/usr/bin/updateEngine', '/home/lava/bin/systemUpgrade.sh'):
        if not Path(path).is_file():
            raise RuntimeError('Nie rozpoznano aktualizatora Snapmaker U1.')
    require_no_hold()
    require_idle()
    with open('/run/fluid-ssh-installer.lock', 'a') as updater:
        try:
            fcntl.flock(updater, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            raise RuntimeError(BUSY) from None
    lock = take_over()
    signal.signal(signal.SIGTERM, lambda *_: finish('ERROR ' + BUSY, 1))
    FOLDER.mkdir(exist_ok=True)
    image = Image(size, expected)
    clean(image)
    ready = image.target.is_file() and not image.target.is_symlink() and file_sha(image.target) == expected
    if not ready:
        if shutil.disk_usage(FOLDER).free < 2 * size - image.stored:
            raise RuntimeError('Za mało wolnego miejsca na przesłanie i przygotowanie obrazu.')
        threading.Thread(target=lifeline, args=(image,), daemon=True).start()
        image.collect(url)
        if not image.valid():
            image.clear()
            image.collect(url)
            if not image.valid():
                image.clear()
                raise RuntimeError('Suma SHA-256 obrazu na U1 się nie zgadza.')
    require_no_hold()
    require_idle()
    if not ready:
        os.replace(image.work / 'image.part', image.target)
    shutil.rmtree(image.work, ignore_errors=True)
    os.sync()
    finish(image.target.name, 0)

try:
    receive()
except Exception as error:
    finish('ERROR ' + str(error), 1)
"""

LAUNCH = REMOTE_COMMON + """
import contextlib
import fcntl
import pwd
import re
import stat
import subprocess
import time

CARRY = Path('/userdata/.fluid-update-carry')
WIFI_LIVE = Path('/etc/wpa_supplicant.conf')
WIFI_SAVED = Path('/home/lava/printer_data/gui/wpa_supplicant.conf')

def private_write(path, data, owner=(0, 0)):
    temporary = path.with_name('.' + path.name + '.fluid')
    temporary.unlink(missing_ok=True)
    descriptor = os.open(temporary, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o600)
    with os.fdopen(descriptor, 'wb') as target:
        os.fchown(target.fileno(), *owner)
        target.write(data)
        target.flush()
        os.fsync(target.fileno())
    os.replace(temporary, path)

def small(path):
    try:
        return path.read_bytes() if path.is_file() and path.stat().st_size <= 262144 else b''
    except OSError:
        return b''

def keep_access(state):
    wifi = small(WIFI_LIVE)
    if b'network=' in wifi and small(WIFI_SAVED) != wifi:
        lava = pwd.getpwnam('lava')
        WIFI_SAVED.parent.mkdir(parents=True, exist_ok=True)
        private_write(WIFI_SAVED, wifi, (lava.pw_uid, lava.pw_gid))
    if os.path.lexists(CARRY):
        shutil.rmtree(CARRY)
    CARRY.mkdir(mode=0o700)
    CARRY.chmod(0o700)
    files = []
    for directory in (Path('/etc/dropbear'), Path('/var/run/dropbear')):
        if directory.is_dir():
            for entry in sorted(directory.iterdir()):
                if re.fullmatch('dropbear_(?:ed25519|ecdsa|rsa|dss)_host_key', entry.name) and small(entry):
                    private_write(CARRY / entry.name, small(entry))
                    files.append(entry.name)
            break
    keys = small(Path('/root/.ssh/authorized_keys'))
    if keys:
        private_write(CARRY / 'authorized_keys', keys)
        files.append('authorized_keys')
    private_write(CARRY / 'carry.json', json.dumps({'format': 1, 'boot_id': state['boot_id'],
                  'created': int(time.time()), 'reason': 'ssh-installer', 'files': files}).encode())

def require_upgrade_space(oem):
    # Programs stay in place until the reboot, so count what the update and the migration free afterwards.
    # The first start measures again.
    fs = os.statvfs(oem)
    free, entries = fs.f_bavail * fs.f_frsize, fs.f_favail
    folders = [oem / 'overlay']
    apps, config = oem / 'apps', oem / 'printer_data/config'
    if not apps.is_symlink():
        for name in ('helixscreen', 'multiace', 'tailscale', 'octoeverywhere'):
            latest = apps / name / 'latest'
            if latest.is_symlink() and re.fullmatch(('OctoPrint-OctoEverywhere' if name == 'octoeverywhere' else name)
                                                    + r'-[0-9][a-zA-Z0-9_.+-]*', os.readlink(latest)):
                folders.append(apps / name)
        legacy = apps / 'tailscale-1.92.5'
        if all((legacy / name).is_file() for name in ('tailscale', 'tailscaled')):
            folders.append(legacy)
    if not config.parent.is_symlink() and not config.is_symlink():
        folders += [folder for folder in config.glob('extended*')
                    if re.fullmatch('extended([.]backup[.][0-9]+)?', folder.name)
                    and any((folder / name).is_file() for name in ('extended.cfg', 'extended2.cfg'))]
    if free >= 4 << 20 and entries >= 32:  # the journal of the update
        for folder in [None, *folders]:
            for root, names, files in (os.walk(folder) if folder and not folder.is_symlink() else ()):
                for name in names + files:
                    with contextlib.suppress(FileNotFoundError):
                        info = os.lstat(os.path.join(root, name))
                        if stat.S_ISDIR(info.st_mode) or info.st_nlink == 1:
                            free += info.st_blocks * 512
                            entries += 1
            if free >= 96 << 20 and entries >= 1024:
                return
    raise RuntimeError('Za mało wolnego miejsca na przesłanie i przygotowanie obrazu.')

def launch():
    expected, token = sys.argv[1:]
    state = boot_state()
    if os.geteuid() != 0:
        raise RuntimeError('Wymagany jest dostęp SSH jako root.')
    if state['slot'] not in ('a', 'b'):
        raise RuntimeError('Nie rozpoznano aktywnego slotu A/B.')
    updater = Path('/home/lava/bin/systemUpgrade.sh')
    if 'upgrade_all' not in updater.read_text(errors='replace'):
        raise RuntimeError('Nie rozpoznano aktualizatora Snapmaker U1.')
    image = Path('/userdata/gcodes/firmware') / ('Fluid-' + expected[:16] + '.bin')
    if image.is_symlink() or file_sha(image) != expected:
        raise RuntimeError('Obraz na U1 zmienił się od weryfikacji.')
    if subprocess.run(['/usr/bin/upfileUnpack', '-i', str(image), '-c'], timeout=300,
                      stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode:
        raise RuntimeError('Nieprawidłowy nagłówek obrazu.')
    fs = os.statvfs('/userdata')
    if fs.f_bavail * fs.f_frsize < max(2 * image.stat().st_size, 256 << 20) or fs.f_favail < 2048:
        raise RuntimeError('Za mało wolnego miejsca na przesłanie i przygotowanie obrazu.')
    require_upgrade_space(Path('/oem'))
    journal = Path('/userdata') / ('.fluid-ssh-' + token)
    journal.mkdir(mode=0o700)
    with open('/run/fluid-ssh-installer.lock', 'a') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        for process in Path('/proc').iterdir():
            if not process.name.isdigit() or int(process.name) == os.getpid():
                continue
            try:
                name = (process / 'comm').read_text().strip()
                args = (process / 'cmdline').read_bytes().split(bytes([0]))
            except OSError:
                continue
            if name in ('upfileUnpack', 'updateEngine') or os.fsencode(updater) in args:
                raise RuntimeError('Na drukarce działa już aktualizacja.')
        require_no_hold()
        require_idle()
        (journal / 'before.json').write_text(json.dumps(state))
        keep_access(state)
        os.sync()
        worker = ('import pathlib,subprocess,sys; '
                  'code=subprocess.call(sys.argv[2:]); '
                  'pathlib.Path(sys.argv[1]).write_text(str(code))')
        with (journal / 'updater.log').open('ab') as log:
            subprocess.Popen([sys.executable, '-c', worker, str(journal / 'exit'),
                              str(updater), 'upgrade', 'all', str(image)],
                             stdin=subprocess.DEVNULL, stdout=log, stderr=log,
                             start_new_session=True, pass_fds=(lock.fileno(),))
    print('STARTED', flush=True)

try:
    launch()
except Exception as error:
    report_error(error)
"""

READBACK = REMOTE_COMMON + """
import subprocess

def readback():
    state = boot_state()
    token = sys.argv[1]
    journal = Path('/userdata') / ('.fluid-ssh-' + token)
    state['before'] = json.loads((journal / 'before.json').read_text())
    try:
        state['exit'] = int((journal / 'exit').read_text())
    except FileNotFoundError:
        state['exit'] = None
    state['gui_sha256'] = None
    state['ready'] = False
    state['mali_ready'] = False
    state['panel_sync'] = False
    state['firstboot'] = None
    try:
        status = Path('/run/fluidu1-firstboot-status.json')
        if not status.is_file():
            status = Path('/userdata/fluid-usb-firstboot-status.json')
        row = json.loads(status.read_text()) if status.stat().st_size <= 8192 else {}
        if row.get('format') == 1 and status.stat().st_mtime > (journal / 'before.json').stat().st_mtime - 5:
            state['firstboot'] = {key: row.get(key) for key in ('stage', 'step', 'steps', 'result', 'reason', 'code')}
    except (OSError, ValueError, AttributeError):
        pass
    if state['boot_id'] != state['before']['boot_id']:
        for process in Path('/proc').iterdir():
            if not process.name.isdigit():
                continue
            executable = process / 'exe'
            try:
                if os.readlink(executable) == '/usr/bin/gui':
                    state['gui_sha256'] = file_sha(executable)
                    break
            except OSError:
                continue
        try:
            state['ready'] = klipper_status('webhooks')['webhooks']['state'] == 'ready'
        except (OSError, KeyError, ValueError):
            pass
        try:
            health = subprocess.run(
                ['/usr/bin/python3', '/userdata/u1-mali-health.py', '--json'],
                capture_output=True, text=True, timeout=5, check=True)
            state['mali_ready'] = json.loads(health.stdout).get('gpu_device_ready') is True
        except (OSError, subprocess.SubprocessError, ValueError):
            pass
        state['mali_in_use'] = False
        for process in Path('/proc').iterdir():
            try:
                if (process.name.isdigit() and os.readlink(process / 'exe') == '/usr/bin/gui' and
                        any(os.readlink(entry) == '/dev/mali0' for entry in (process / 'fd').iterdir())):
                    state['mali_in_use'] = True
            except OSError:
                continue
        try:
            state['panel_sync'] = Path('/run/u1_gui_display_mode').read_text().startswith('mode=same-mode-sync ')
        except OSError:
            pass
    print(json.dumps(state))

try:
    readback()
except Exception as error:
    report_error(error)
"""


@dataclass(frozen=True)
class Release:
    version: str
    url: str
    sha256: str
    gui_sha256: str = ""
    target_firmware: str = ""
    checksum_url: str = ""
    install_metadata_url: str = ""
    size: int = 0


@dataclass(frozen=True)
class Staged:
    filename: str
    address: str
    login: str
    password: str
    sha256: str
    gui_sha256: str = ""
    target_firmware: str = ""


def require_https(url):
    parsed = urlsplit(url)
    if parsed.scheme != "https" or not parsed.hostname or parsed.username is not None:
        raise ValueError("Katalog i obrazy wydań muszą używać HTTPS.")


def trusted():
    context = ssl.create_default_context()
    context.load_verify_locations(certifi.where())
    return context


def fetch(url, offset=0):
    require_https(url)
    request = Request(url, headers={"Range": f"bytes={offset}-"} if offset else {})
    response = urlopen(request, timeout=15, context=trusted())
    try:
        require_https(response.geturl())
        if offset and response.status != 206:
            for _ in range(offset // PART):
                response.read(PART)
    except BaseException:
        response.close()
        raise
    return response


def fetch_small(url, limit):
    with fetch(url) as response:
        contents = response.read(limit + 1)
    if len(contents) > limit:
        raise ValueError("Nieprawidłowy katalog wydań FluidU1.")
    return contents


def github_assets(release):
    if release["draft"]:
        return
    tag = release["tag_name"]
    assets = {
        row["name"]: row for row in release["assets"]
        if row.get("state") == "uploaded"
        and row["browser_download_url"].startswith(PUBLIC_ASSET_PREFIX)
    }

    def companion(name):
        return assets.get(name, {}).get("browser_download_url", "")

    for name, asset in assets.items():
        if not name.lower().endswith(".bin") or not 4 <= asset["size"] <= LIMIT:
            continue
        digest = asset.get("digest") or ""
        if digest.startswith("sha256:") and SHA256.fullmatch(digest[7:]):
            digest = digest[7:].lower()
        else:
            digest = ""
        checksum_url = companion(name + ".sha256")
        if digest or checksum_url:
            yield Release(f"{tag} · {name}", asset["browser_download_url"], digest,
                          checksum_url=checksum_url, install_metadata_url=companion(name + ".install.json"),
                          size=asset["size"])


def github_releases():
    def request(suffix):
        return json.loads(fetch_small(PUBLIC_RELEASES_API + suffix, 1024 * 1024))

    try:
        latest = request("/latest")
    except HTTPError as error:
        if error.code != 404:
            raise
        error.close()
        latest = None
    releases = list(github_assets(latest)) if latest else []
    page = 1
    while True:
        rows = request(f"?per_page={GITHUB_PAGE_SIZE}&page={page}")
        if not isinstance(rows, list):
            raise ValueError("Nieprawidłowy katalog wydań FluidU1.")
        for row in rows:
            if latest is None or row["id"] != latest["id"]:
                releases.extend(github_assets(row))
        if len(rows) < GITHUB_PAGE_SIZE:
            return releases
        page += 1


def get_releases(url):
    if url == PUBLIC_RELEASES_API:
        return github_releases()
    catalog = json.loads(fetch_small(url, 1024 * 1024))
    releases = {}
    for row in catalog["releases"]:
        version, url, sha256 = row["version"], row["url"], row["sha256"]
        require_https(url)
        if not version or version in releases or not SHA256.fullmatch(sha256):
            raise ValueError("Nieprawidłowy katalog wydań FluidU1.")
        gui_sha256, target_firmware = image_identity(row)
        releases[version] = Release(version, url, sha256.lower(), gui_sha256, target_firmware)
    latest = releases.pop(catalog["latest"])
    return [latest, *releases.values()]


def image_identity(row):
    gui_sha256, target = row.get("gui_sha256", ""), row.get("target_firmware", "")
    if not gui_sha256 and not target:
        return "", ""
    if (not isinstance(gui_sha256, str) or not SHA256.fullmatch(gui_sha256)
            or not isinstance(target, str) or not target.strip()):
        raise ValueError("Wydanie ma niepełne dane weryfikacji po restarcie.")
    return gui_sha256.lower(), target


def local_identity(path, sha256):
    metadata = path.with_name(path.name + ".install.json")
    if not metadata.exists():
        return "", ""
    return checked_install_identity(json.loads(metadata.read_text(encoding="utf-8-sig")), sha256)


def checked_install_identity(row, sha256):
    if not isinstance(row.get("sha256"), str) or row["sha256"].lower() != sha256:
        raise ValueError("Metadane instalacji nie pasują do sumy wybranego obrazu.")
    return image_identity(row)


def release_checksum(release):
    if release.sha256:
        return release.sha256
    text = fetch_small(release.checksum_url, 2048).decode("ascii")
    digest, *_ = text.split(maxsplit=1) or [""]
    if not SHA256.fullmatch(digest):
        raise ValueError("Nieprawidłowy katalog wydań FluidU1.")
    return digest.lower()


def release_identity(release, sha256):
    if not release.install_metadata_url:
        return release.gui_sha256, release.target_firmware
    return checked_install_identity(json.loads(fetch_small(release.install_metadata_url, 16384)), sha256)


def check_image(path, sha256):
    if path.suffix.lower() != ".bin" or not SHA256.fullmatch(sha256):
        raise ValueError("Wybierz pełny obraz .bin i podaj jego sumę SHA-256.")
    digest = hashlib.sha256()
    with path.open("rb") as source:
        if source.read(len(MAGIC)) != MAGIC:
            raise ValueError("Plik nie ma nagłówka obrazu Local Update U1.")
        source.seek(0)
        size = 0
        for block in iter(lambda: source.read(BLOCK), b""):
            size += len(block)
            if size > LIMIT:
                raise ValueError("Obraz przekracza 1 GiB.")
            digest.update(block)
    if digest.hexdigest() != sha256.lower():
        raise ValueError("Suma SHA-256 pliku nie zgadza się z sumą wydania.")
    return size


def release_size(release):
    size = release.size
    if not size:
        with fetch(release.url) as response:
            size = int(response.headers.get("Content-Length", "0"))
    if size > LIMIT:
        raise ValueError("Obraz przekracza 1 GiB.")
    if size < len(MAGIC):
        raise ValueError("Pobrano niepełny obraz.")
    return size


def part_length(size, index):
    return min(PART, size - index * PART)


class LocalImage:
    url = ""

    def __init__(self, path, size):
        self.path, self.size = path, size

    def parts(self, missing):
        with self.path.open("rb") as source:
            for index in missing:
                source.seek(index * PART)
                data = source.read(part_length(self.size, index))
                if len(data) != part_length(self.size, index):
                    raise ValueError("Plik zmienił się podczas przesyłania.")
                yield index, data


class OnlineImage:
    def __init__(self, url, size):
        self.url, self.size = url, size

    def parts(self, missing):
        waiting, failures = deque(missing), 0
        while waiting:
            position = waiting[0]
            try:
                with fetch(self.url, position * PART) as source:
                    while waiting and waiting[0] - position < 16:
                        data = source.read(part_length(self.size, position))
                        if len(data) != part_length(self.size, position):
                            raise OSError("Pobrano niepełny obraz.")
                        if position == waiting[0]:
                            waiting.popleft()
                            failures = 0
                            yield position, data
                        position += 1
            except (OSError, HTTPException):
                failures += 1
                if failures > 4:
                    raise
                time.sleep(failures)


def is_u1(address):
    for port, resource in ((80, "/printer/info"), (7125, "/printer/info"),
                           (7125, "/machine/system_info")):
        try:
            with urlopen(f"http://{address}:{port}{resource}", timeout=0.35) as response:
                info = json.loads(response.read(65536))["result"]
            model = json.dumps(info).lower()
            if re.search(r"snapmaker[\s_-]*u1\b", model):
                return address
        except (OSError, ValueError, KeyError):
            continue
    return None


def advertised_ipv4(value):
    try:
        address = ipaddress.IPv4Address(value)
    except (ValueError, TypeError):
        return None
    if (address.is_unspecified or address.is_multicast or address.is_loopback
            or address == ipaddress.IPv4Address("255.255.255.255")):
        return None
    return str(address)


def mdns_candidate(info):
    fields = {(key.decode("utf-8", "replace").lower()): (value or b"").decode("utf-8", "replace").strip()
              for key, value in info.properties.items()}
    identity = " ".join([fields.get("machine_type", ""), fields.get("device_name", ""),
                         info.name.removesuffix("." + info.type)])
    address = advertised_ipv4(fields.get("ip"))
    if not address:
        address = next((valid for value in info.parsed_addresses(IPVersion.V4Only)
                        if (valid := advertised_ipv4(value))), None)
    if not address:
        return None
    if re.search(r"\bsnapmaker[\s_-]*u1\b", identity, re.IGNORECASE):
        return address
    if info.type == SNAPMAKER_SERVICE and re.search(r"\b(?:u1|lava)\b", identity, re.IGNORECASE):
        return address
    return is_u1(address)


def discover_mdns(browse_seconds=2.5):
    instances = set()
    lock = threading.Lock()

    def on_change(zeroconf, service_type, name, state_change):
        with lock:
            if state_change == ServiceStateChange.Removed:
                instances.discard((service_type, name))
            else:
                instances.add((service_type, name))

    with Zeroconf(ip_version=IPVersion.V4Only) as zeroconf:
        browser = ServiceBrowser(zeroconf, PRINTER_SERVICES, handlers=[on_change])
        try:
            time.sleep(browse_seconds)
            with lock:
                names = sorted(instances)

            def resolve(entry):
                info = ServiceInfo(*entry)
                info.load_from_cache(zeroconf)
                if not info.properties or not (info.properties.get(b"ip") or info.addresses):
                    info.request(zeroconf, timeout=900)
                return mdns_candidate(info)

            with ThreadPoolExecutor(max_workers=12) as pool:
                return sorted({host for host in pool.map(resolve, names) if host},
                              key=ipaddress.IPv4Address)
        finally:
            browser.cancel()


def discover():
    try:
        found = discover_mdns()
    except OSError:
        found = []
    if found:
        return found
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as route:
            route.connect(("192.0.2.1", 9))
            local = ipaddress.IPv4Address(route.getsockname()[0])
    except OSError:
        return []
    if not (local.is_private or local.is_link_local) or local.is_loopback:
        return []
    addresses = ipaddress.IPv4Network(f"{local}/24", strict=False).hosts()
    with ThreadPoolExecutor(max_workers=24) as pool:
        return [host for host in pool.map(is_u1, (str(ip) for ip in addresses if ip != local)) if host]


class ConfirmHost(paramiko.MissingHostKeyPolicy):
    def __init__(self, confirm):
        self.confirm = confirm

    def missing_host_key(self, client, hostname, key):
        if not self.confirm(hostname, key_fingerprint(key)):
            raise paramiko.SSHException("Klucz hosta nie został zaakceptowany.")
        client.get_host_keys().add(hostname, key.get_name(), key)
        client.save_host_keys(str(DATA_DIR / "known_hosts"))


def key_fingerprint(key):
    digest = base64.b64encode(hashlib.sha256(key.asbytes()).digest()).decode().rstrip("=")
    return f"{key.get_name()} SHA256:{digest}"


def remember_key(address, key):
    known = DATA_DIR / "known_hosts"
    hosts = paramiko.HostKeys(str(known) if known.exists() else None)
    while address in hosts:
        del hosts[address]
    hosts.add(address, key.get_name(), key)
    hosts.save(str(known))


def ssh_client(address, confirm=None):
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    client = paramiko.SSHClient()
    known = DATA_DIR / "known_hosts"
    if known.exists():
        client.load_host_keys(str(known))
    if address not in client.get_host_keys():
        client.load_system_host_keys()
    if confirm:
        client.set_missing_host_key_policy(ConfirmHost(confirm))
    return client


def connect(client, address, login, password):
    identity = os.environ.get('FLUID_INSTALLER_IDENTITY_FILE')
    if identity:
        identity = Path(identity).expanduser()
        if not identity.is_file() or identity.stat().st_mode & 0o077:
            raise ValueError('Klucz prywatny SSH nie istnieje lub ma zbyt szerokie uprawnienia.')
    client.connect(address, username=login, password=password or None,
                   key_filename=str(identity) if identity else None,
                   timeout=7, banner_timeout=7, auth_timeout=10,
                   allow_agent=False, look_for_keys=False)


def send(client, stdin, port, parts, failures):
    guard = threading.Lock()

    def pump(write):
        while True:
            with guard:
                try:
                    part = next(parts, None)
                except Exception as error:
                    failures.append(error)
                    client.close()
                    return
            if part is None:
                return
            write(part[0].to_bytes(4, "big") + part[1])

    def channel(first):
        try:
            try:
                line = client.get_transport().open_channel("direct-tcpip", ("127.0.0.1", port),
                                                           ("127.0.0.1", 0), timeout=15)
            except paramiko.ChannelException:
                if first:
                    pump(stdin.channel.sendall)
                return
            with line:
                if first:
                    for _ in range(CHANNELS - 1):
                        threading.Thread(target=channel, args=(False,), daemon=True).start()
                pump(line.sendall)
                line.shutdown_write()
                line.settimeout(60)
                line.recv(1)
        except (OSError, EOFError, AttributeError, paramiko.SSHException):
            pass

    threading.Thread(target=channel, args=(True,), daemon=True).start()


def receive(client, image, sha256, progress):
    source = RECEIVE.encode()
    starter = f'import sys;exec(compile(sys.stdin.buffer.read({len(source)}),"fluid-ssh-receive","exec"))'
    stdin, stdout, _stderr = client.exec_command(
        shlex.join(["python3", "-c", starter, str(image.size), sha256, image.url]), timeout=40)
    failures = []
    label = "Pobieranie obrazu" if image.url else "Przesyłanie do U1"
    try:
        stdin.channel.sendall(source)
        while line := stdout.readline():
            word, _, rest = line.strip().partition(" ")
            if word == "AT":
                progress(label, int(rest), image.size)
            elif word == "PORT":
                label = "Przesyłanie do U1"
                port, have = rest.split()
                missing = [index for index, mark in enumerate(have) if mark == "0"]
                send(client, stdin, int(port), image.parts(missing), failures)
            elif word == "ERROR":
                raise RuntimeError(rest or "U1 nie uruchomiła odbioru pliku przez SSH.")
            elif word == f"Fluid-{sha256[:16]}.bin":
                return word
        raise EOFError("U1 nie uruchomiła odbioru pliku przez SSH.")
    except (OSError, EOFError, paramiko.SSHException):
        if failures:
            raise RuntimeError(str(failures[0])) from failures[0]
        raise


def deliver(address, login, password, image, sha256, confirm, confirm_changed, progress, note):
    reached, lost = -1, 0

    def follow(label, amount, total):
        nonlocal reached, lost
        if amount >= reached:
            lost = 0 if amount > reached else lost
            reached = amount
        progress(label, amount, total)

    while True:
        try:
            with ssh_client(address, confirm) as client:
                connect(client, address, login, password)
                return receive(client, image, sha256, follow)
        except paramiko.BadHostKeyException as error:
            if not confirm_changed(address, key_fingerprint(error.key), key_fingerprint(error.expected_key)):
                raise
            remember_key(address, error.key)
        except paramiko.AuthenticationException:
            raise
        except (OSError, EOFError, paramiko.SSHException):
            lost += 1
            if reached < 0 or lost > 20:
                raise
            note("Czekam na ponowne połączenie z U1…")
            time.sleep(min(2 * lost, 10))


def command_line(client, source, *args):
    stdin, stdout, _stderr = client.exec_command(shlex.join(["python3", "-", *args]), timeout=60)
    stdin.write(source)
    stdin.channel.shutdown_write()
    return stdout.readline().strip()


def start_update(staged, token):
    with ssh_client(staged.address) as client:
        connect(client, staged.address, staged.login, staged.password)
        try:
            line = command_line(client, LAUNCH, staged.sha256, token)
        except (OSError, EOFError, paramiko.SSHException):
            return
    if line.startswith("ERROR "):
        raise RuntimeError(line.removeprefix("ERROR "))


FIRSTBOOT_FAILED = {
    "failed": "Instalacja FluidU1 na U1 nie powiodła się. Został ekran fabryczny.",
    "refused": "U1 odmówiła instalacji FluidU1: obraz startowy nie włącza GPU.",
    "space": "Za mało wolnego miejsca w pamięci U1, aby zainstalować FluidU1. Usuń zbędne pliki i uruchom drukarkę ponownie.",
    "migration": "Nie udało się przenieść ustawień poprzedniego systemu. Uruchom drukarkę ponownie, a FluidU1 spróbuje jeszcze raz.",
    "rolled-back": "GPU nie wystartowało. U1 przywróciła ekran fabryczny i zachowała diagnostykę.",
    "unverified": "FluidU1 działa, ale nie potwierdzono pracy GPU.",
}
FIRSTBOOT_STAGE = {
    "waiting-setup": "Czekam na ukończenie fabrycznego kreatora na ekranie U1",
    "waiting-printer": "Czekam, aż drukarka będzie gotowa",
    "mali": "Przygotowanie sterownika GPU",
    "persistence": "Zachowanie sieci i ustawień",
    "install": "Instalowanie FluidU1 i Sklepu",
    "restart": "Uruchamianie FluidU1",
    "verify": "Sprawdzanie pracy GPU",
}


def update_proven(state, staged):
    return (state["gui_sha256"] == staged.gui_sha256 and state["ready"]
            and state.get("mali_ready") is True and state.get("mali_in_use") is True
            and state.get("panel_sync") is True
            and (state.get("firstboot") or {}).get("result", "verified") == "verified")


def verify_update(staged, token, note, timeout=2400, translate=str, confirm_key=None):
    deadline = time.monotonic() + timeout
    message = "U1 nie dostarczyła potwierdzenia aktualizacji."
    rejected = None
    while time.monotonic() < deadline:
        try:
            with ssh_client(staged.address) as client:
                connect(client, staged.address, staged.login, staged.password)
                rejected = None
                line = command_line(client, READBACK, token)
        except paramiko.BadHostKeyException as error:
            if confirm_key is None or not confirm_key(staged.address, key_fingerprint(error.key),
                                                      key_fingerprint(error.expected_key)):
                return False, "Klucz SSH U1 zmienił się. Sprawdź wynik na ekranie drukarki."
            remember_key(staged.address, error.key)
            continue
        except paramiko.AuthenticationException:
            rejected = rejected or time.monotonic()
            if time.monotonic() - rejected > 120:
                return False, "U1 odrzuciła logowanie po aktualizacji. Sprawdź wynik na ekranie drukarki."
            note("Czekam na ponowne połączenie z U1…")
        except (OSError, EOFError, paramiko.SSHException):
            note("Czekam na ponowne połączenie z U1…")
        else:
            if line.startswith("{"):
                try:
                    state = json.loads(line)
                except json.JSONDecodeError:
                    note("Niepełna odpowiedź diagnostyczna U1, ponawiam odczyt…")
                    time.sleep(4)
                    continue
                if state["exit"] not in (0, None):
                    return False, translate("Fabryczny aktualizator zwrócił błąd ({code}). Sprawdź ekran U1.").format(
                        code=state["exit"])
                if state["boot_id"] != state["before"]["boot_id"]:
                    firstboot = state.get("firstboot") or {}
                    if state["slot"] in ("a", "b") and state["slot"] != state["before"]["slot"]:
                        if update_proven(state, staged):
                            return True, "U1 uruchomiła FluidU1 z Mali, zsynchronizowanym LCD i gotowym Klipperem."
                        if firstboot.get("result") in FIRSTBOOT_FAILED:
                            return False, translate(FIRSTBOOT_FAILED[
                                firstboot["code"] if firstboot.get("code") in ("space", "migration") else firstboot["result"]])
                        message = "Nowy slot uruchomiony, ale nie potwierdzono jeszcze GUI, Klippera, Mali lub synchronizacji LCD."
                    else:
                        message = "U1 uruchomiła się ponownie bez potwierdzonej zmiany slotu."
                    stage = FIRSTBOOT_STAGE.get("persistence" if firstboot.get("reason") == "migration"
                                                else firstboot.get("stage"))
                    note(f"{translate(stage)} ({firstboot['step']}/{firstboot['steps']})" if stage else message)
                else:
                    message = "Fabryczny aktualizator nie zgłosił jeszcze restartu."
                    note(message)
        time.sleep(4)
    return False, f"{translate(message)} {translate('Sprawdź wynik na ekranie drukarki.')}"


class Installer:
    def __init__(self, root, catalog):
        self.root = root
        self.events = queue.Queue()
        self.releases = []
        self.busy = False
        self.catalog = catalog
        self.path = None
        self.discovered = ()
        self.hold = False
        self.track = deque()
        self.sha = tk.StringVar(root)
        self.address = tk.StringVar(root)
        self.selected = tk.StringVar(root)
        self.source = tk.StringVar(root, value="catalog" if catalog else "file")
        initial_language = locale_index(system_locale())
        self.locale = LOCALES[initial_language]
        self.image_name = tk.StringVar(root, value=self.tr("Nie wybrano pliku"))
        root.title(f"FluidU1 — {self.tr('Instalator SSH')}")
        self.theme = InstallerTheme(root)
        self.theme.tr = self.tr
        self.px = self.theme.px
        px = self.px
        track = find_track()
        width = min(px(1112), root.winfo_screenwidth() - px(36))
        height = min(px(682), root.winfo_screenheight() - px(86))
        x = max(0, (root.winfo_screenwidth() - width) // 2)
        y = max(0, (root.winfo_screenheight() - height) // 2 - px(18))
        root.geometry(f"{width}x{height}+{x}+{y}")
        root.minsize(px(802), min(height, px(604)))
        root.protocol("WM_DELETE_WINDOW", self.close)
        root.iconphoto(True, self.theme.icon("fluid", ACCENT, 32))
        root.bind("<Map>", self.map_window, add="+")

        self.rail = FluidRail(root, self.theme)
        self.rail.pack(side="left", fill="y")
        self.language = ttk.Combobox(self.rail, values=[item["name"] for item in LOCALES],
                                     state="readonly", width=23, style="Language.TCombobox")
        self.language.current(initial_language)
        language_window = self.rail.create_window(px(20), 0, anchor="sw", window=self.language)
        self.rail.bind("<Configure>", lambda event: self.rail.coords(language_window, px(20),
                                                                     event.height - px(14)), add="+")
        self.language.bind("<<ComboboxSelected>>", self.change_language)
        self.music = None
        if track:
            self.music = InstallerMusic(self.rail, self.theme, track)
        self.body = ttk.Frame(root, padding=(px(43), px(27), px(43), px(25)))
        self.body.pack(side="left", fill="both", expand=True)
        top = ttk.Frame(self.body)
        top.pack(fill="x")
        ttk.Label(top, image=self.theme.icon("printer", ACCENT, 20)).pack(side="left", padx=(0, px(8)))
        ttk.Label(top, text=self.tr("Snapmaker U1"), style="Header.TLabel").pack(side="left")
        self.step = ttk.Label(top, style="Step.TLabel")
        self.step.pack(side="right")
        ttk.Separator(self.body).pack(fill="x", pady=(px(17), 0))

        footer = ttk.Frame(self.body)
        footer.pack(side="bottom", fill="x")
        ttk.Separator(footer).pack(fill="x", pady=(0, px(13)))
        self.status = ttk.Label(footer, style="Status.TLabel", wraplength=px(540))
        self.activity = ttk.Frame(footer)
        self.activity.pack(fill="x")
        self.bar = ttk.Progressbar(self.activity, maximum=1, takefocus=False)
        self.actions = ttk.Frame(footer)
        self.actions.pack(fill="x", pady=(px(8), 0))

        frame = ttk.Frame(self.body)
        frame.pack(fill="both", expand=True)
        frame.rowconfigure(0, weight=1)
        frame.columnconfigure(0, weight=1)
        self.viewport = tk.Canvas(frame, background=SURFACE, borderwidth=0, highlightthickness=0,
                                  yscrollincrement=px(18), takefocus=False)
        self.viewport.grid(row=0, column=0, sticky="nsew")
        self.scrollbar = ttk.Scrollbar(frame, orient="vertical", command=self.viewport.yview)
        self.viewport.configure(yscrollcommand=self.scrollbar.set)
        self.page = ttk.Frame(self.viewport)
        self.page_window = self.viewport.create_window(0, 0, anchor="nw", window=self.page)
        self.viewport.bind("<Configure>", self.reflow)
        self.page.bind("<Configure>", self.fit_page)
        for sequence in ("<MouseWheel>", "<Button-4>", "<Button-5>"):
            root.bind(sequence, self.scroll_page, add="+")
        root.bind("<FocusIn>", self.reveal_focus, add="+")
        self.wrap_labels = []
        self.panels = []
        self.compact = False
        self.show_release()
        self.root.after(40, self.poll)
        self.load()

    def load(self):
        catalog = self.catalog

        def action():
            releases, failure = [], None
            with ThreadPoolExecutor(max_workers=1) as pool:
                search = pool.submit(discover)
                if catalog:
                    try:
                        releases = get_releases(catalog)
                    except Exception as error:
                        failure = error
                try:
                    printers = search.result()
                except Exception:
                    printers = []
            return releases, failure, printers

        self.work("Pobieranie listy wydań…" if catalog else "Szukam Snapmaker U1…", action, self.loaded)

    def loaded(self, result):
        releases, failure, printers = result
        self.set_releases(releases)
        self.show_results(printers)
        if failure:
            self.error(failure)

    def map_window(self, event):
        if event.widget is self.root:
            dark_titlebar(self.root)

    def tr(self, text):
        return self.locale["strings"].get(text, ENGLISH_STRINGS.get(text, text))

    def change_language(self, _event=None):
        index = self.language.current()
        if self.busy or index < 0:
            return
        self.locale = LOCALES[index]
        self.root.title(f"FluidU1 — {self.tr('Instalator SSH')}")
        if not self.path:
            self.image_name.set(self.tr("Nie wybrano pliku"))
        self.rail.translate_labels()
        if self.music:
            self.music.relabel()
        self.render_page()

    def reflow(self, event):
        width = event.width
        self.viewport.itemconfigure(self.page_window, width=width)
        self.status.configure(wraplength=max(self.px(220), self.body.winfo_width() - self.px(86)))
        compact = self.body.winfo_width() < self.px(585) or self.root.winfo_height() < self.px(630)
        if compact != self.compact:
            self.compact = compact
            self.layout_density()
        for label, margin in self.wrap_labels:
            label.configure(wraplength=max(self.px(150), width - self.px(margin)))
        self.fit_page()

    def layout_density(self):
        px = self.px
        compact = self.compact
        self.title.configure(font=self.theme.font(36 if compact else 43, "bold", display=True))
        self.title.pack_configure(pady=(px(16 if compact else 24), px(5)))
        self.lead.pack_configure(pady=(0, px(15 if compact else 22)))
        self.actions.pack_configure(pady=(px(3 if compact else 8), 0))
        for panel, separated in self.panels:
            panel.configure(padding=px(15 if compact else 20))
            if separated:
                panel.pack_configure(pady=(px(8 if compact else 14), 0))

    def fit_page(self, _event=None):
        width, height = self.viewport.winfo_width(), self.page.winfo_reqheight()
        self.viewport.configure(scrollregion=(0, 0, width, height))
        overflow = height > self.viewport.winfo_height()
        if overflow and not self.scrollbar.winfo_manager():
            self.scrollbar.grid(row=0, column=1, sticky="ns", padx=(self.px(6), 0))
        elif not overflow and self.scrollbar.winfo_manager():
            self.scrollbar.grid_remove()
            self.viewport.yview_moveto(0)

    def scroll_page(self, event):
        if not self.scrollbar.winfo_ismapped() or not (
            event.widget is self.viewport or str(event.widget).startswith(f"{self.viewport}.")
        ):
            return
        if isinstance(event.widget, ttk.Combobox):
            return
        if event.num in (4, 5):
            direction = -1 if event.num == 4 else 1
        elif event.delta:
            direction = -max(1, abs(event.delta) // 120) * (1 if event.delta > 0 else -1)
        else:
            return
        self.viewport.yview_scroll(direction * 2, "units")
        return "break"

    def reveal_focus(self, event):
        widget = event.widget
        if not self.scrollbar.winfo_ismapped() or not str(widget).startswith(f"{self.page}."):
            return
        height = self.viewport.winfo_height()
        position = widget.winfo_rooty() - self.viewport.winfo_rooty()
        if position < 0 or position + widget.winfo_height() > height:
            offset = 0 if position < 0 else height - widget.winfo_height()
            top = self.viewport.canvasy(position - offset)
            self.viewport.yview_moveto(top / self.page.winfo_reqheight())

    def copy_label(self, parent, text, style, margin=0):
        width = self.viewport.winfo_width()
        if width <= 1:
            width = self.px(640)
        rtl = self.locale["direction"] == "rtl"
        label = ttk.Label(parent, text=self.tr(text), style=style, justify="right" if rtl else "left",
                          anchor="e" if rtl else "w", wraplength=max(self.px(150), width - self.px(margin)))
        self.wrap_labels.append((label, margin))
        return label

    def panel(self, parent, *, separated=False):
        panel = ttk.Frame(parent, style="Panel.TFrame", padding=self.px(15 if self.compact else 20))
        if parent.winfo_toplevel() is self.root:
            self.panels.append((panel, separated))
        return panel

    def action(self, text, command, *, primary=False, symbol=None, side="right"):
        style = "Accent.TButton" if primary else "Ghost.TButton"
        options = {}
        if symbol:
            options = {"image": self.theme.icon(symbol, INK if primary else MUTED, 18),
                       "compound": "right" if primary else "left"}
        button = ttk.Button(self.actions, text=self.tr(text), command=command, style=style, **options)
        button.pack(side=side)
        return button

    def reset(self, heading, instruction, step):
        for widget in self.page.winfo_children() + self.actions.winfo_children():
            widget.destroy()
        self.wrap_labels.clear()
        self.panels.clear()
        self.notice()
        self.bar.pack_forget()
        self.viewport.yview_moveto(0)
        self.rail.select(step)
        self.step.configure(text=f"{step + 1} / {len(self.rail.steps)}")
        self.title = self.copy_label(self.page, heading, "Title.TLabel")
        self.title.pack(fill="x")
        self.lead = self.copy_label(self.page, instruction, "Lead.TLabel", 6)
        self.lead.pack(fill="x")
        self.layout_density()
        self.content = ttk.Frame(self.page)
        self.content.pack(fill="both", expand=True)

    def notice(self, text="", style="Status.TLabel"):
        self.status.configure(text=self.tr(text), style=style)
        if text:
            self.status.pack(fill="x", before=self.activity)
        else:
            self.status.pack_forget()

    def close(self):
        if self.busy and self.hold:
            self.theme.confirm(self.root, "Operacja w toku", "Poczekaj na zakończenie bieżącej operacji.",
                               symbol="restart")
        else:
            self.root.destroy()

    def work(self, label, action, done, failed=None, hold=False):
        if self.busy:
            return
        self.busy, self.hold = True, hold
        self.track.clear()
        self.language.state(("disabled",))
        self.notice(label)
        self.bar.configure(mode="indeterminate", maximum=100, value=0)
        self.bar.pack(fill="x", pady=(self.px(8), 0))
        self.bar.start(22)

        def run():
            try:
                value = action()
            except Exception as error:
                self.events.put(("failed", (failed or self.error, error)))
            else:
                self.events.put(("done", (done, value)))

        threading.Thread(target=run, daemon=True).start()

    def error(self, error):
        self.notice(str(error), "Error.TLabel")

    def pace(self, label, size, total):
        now = time.monotonic()
        if self.track and (self.track[-1][0] != label or self.track[-1][2] > size):
            self.track.clear()
        self.track.append((label, now, size))
        while now - self.track[0][1] > 10:
            self.track.popleft()
        _label, since, before = self.track[0]
        if now - since < 2 or size <= before:
            return ""
        speed = (size - before) / (now - since)
        left = round((total - size) / speed)
        return f" · {speed / 1024**2:.1f} MiB/s · {left // 60}:{left % 60:02}"

    def poll(self):
        while True:
            try:
                kind, data = self.events.get_nowait()
            except queue.Empty:
                break
            if kind == "progress":
                label, size, total = data
                if str(self.bar.cget("mode")) == "indeterminate":
                    self.bar.stop()
                    self.bar.configure(mode="determinate", maximum=1)
                self.bar.configure(value=min(1, size / total))
                self.notice(f"{self.tr(label)} · {size / 1024**2:.1f} / {total / 1024**2:.1f} MiB"
                            f"{self.pace(label, size, total)}")
            elif kind == "status":
                self.notice(data)
            elif kind == "ask":
                title, text, button, detail, result = data
                result.put(self.theme.confirm(self.root, title, text, button, symbol="alert", detail=detail))
            elif kind == "confirm":
                host, fingerprint, result = data
                result.put(self.theme.confirm(
                    self.root, "Pierwsze połączenie SSH",
                    f"{host} · {self.tr('Potwierdź odcisk klucza SSH.')}",
                    "Potwierdź klucz", symbol="key", detail=fingerprint))
            else:
                self.busy = False
                self.language.state(("!disabled",))
                self.bar.stop()
                self.bar.pack_forget()
                self.bar.configure(mode="determinate", maximum=1, value=0)
                self.notice()
                callback, value = data
                callback(value)
        self.root.after(40 if self.busy else 100, self.poll)

    def show_release(self):
        self.render_page = self.show_release
        px = self.px
        self.reset("Zainstaluj FluidU1", "Po rozpoczęciu aktualizacji drukarka uruchomi się ponownie.", 0)

        self.catalog_fields = self.panel(self.content)
        ttk.Label(self.catalog_fields, text=self.tr("Wydanie FluidU1"), style="Field.TLabel").pack(anchor="w")
        self.combo = ttk.Combobox(self.catalog_fields, textvariable=self.selected, state="readonly")
        self.combo.pack(fill="x", pady=(px(8), px(10)))
        self.catalog_help = ttk.Label(self.catalog_fields, style="FieldHelp.TLabel",
                                      wraplength=max(px(150), self.viewport.winfo_width() - px(46)))
        self.catalog_help.pack(anchor="w")
        self.wrap_labels.append((self.catalog_help, 46))

        self.local_fields = self.panel(self.content)
        ttk.Label(self.local_fields, text=self.tr("Obraz aktualizacji (.bin)"), style="Field.TLabel").pack(anchor="w")
        file_row = ttk.Frame(self.local_fields, style="PanelInterior.TFrame")
        file_row.pack(fill="x", pady=(px(8), px(16)))
        file_row.columnconfigure(0, weight=1)
        ttk.Entry(file_row, textvariable=self.image_name, state="readonly", width=14,
                  font=self.theme.font(14)).grid(row=0, column=0, sticky="nsew")
        ttk.Button(file_row, text=self.tr("Wybierz plik…"), image=self.theme.icon("folder", TEXT, 17),
                   compound="left", command=self.choose_file).grid(row=0, column=1, sticky="nsew", padx=(px(10), 0))
        ttk.Label(self.local_fields, text=self.tr("SHA-256 obrazu"), style="Field.TLabel").pack(anchor="w")
        ttk.Entry(self.local_fields, textvariable=self.sha, width=16, font=self.theme.font(14, mono=True)).pack(
            fill="x", pady=(px(8), px(9)))
        self.copy_label(self.local_fields, "Jeśli obok obrazu jest plik .sha256, suma uzupełni się automatycznie.",
                        "FieldHelp.TLabel", 42).pack(fill="x")

        self.source_button = ttk.Button(self.content, style="Ghost.TButton", compound="left",
                                        command=self.toggle_source)
        self.source_button.pack(anchor="w", pady=(px(4), 0))

        panel = self.panel(self.content, separated=True)
        panel.pack(fill="x", pady=(px(8 if self.compact else 14), 0))
        ttk.Label(panel, text=self.tr("Adres IPv4 drukarki"), style="Field.TLabel").pack(anchor="w")
        search = ttk.Frame(panel, style="PanelInterior.TFrame")
        search.pack(fill="x", pady=(px(8), px(10)))
        search.columnconfigure(0, weight=1)
        self.devices = ttk.Combobox(search, textvariable=self.address, width=14)
        self.devices.configure(values=self.discovered)
        self.devices.grid(row=0, column=0, sticky="nsew")
        ttk.Button(search, text=self.tr("Szukaj w sieci"), compound="left", image=self.theme.icon("network", TEXT, 18),
                   command=lambda: self.work("Szukam Snapmaker U1…", discover, self.show_results)).grid(
            row=0, column=1, sticky="nsew", padx=(px(10), 0))
        self.copy_label(panel, "Na ekranie U1 otwórz Ustawienia → Konserwacja → Dostęp root. "
                               "Zaakceptuj komunikat i włącz dostęp.", "FieldHelp.TLabel", 42).pack(fill="x")

        self.set_releases(self.releases)
        self.show_release_fields()
        self.action("Zainstaluj", self.start, primary=True, symbol="next")

    def toggle_source(self):
        self.source.set("file" if self.source.get() == "catalog" else "catalog")
        self.show_release_fields()

    def show_release_fields(self):
        if self.source.get() == "catalog":
            self.local_fields.pack_forget()
            self.catalog_fields.pack(fill="x", before=self.source_button)
            text, symbol = "Plik lokalny", "folder"
        else:
            self.catalog_fields.pack_forget()
            self.local_fields.pack(fill="x", before=self.source_button)
            text, symbol = "Katalog wydań", "download"
        self.source_button.configure(text=self.tr(text), image=self.theme.icon(symbol, MUTED, 16))
        if not self.busy:
            self.notice()

    def set_releases(self, releases):
        self.releases = releases
        previous = self.selected.get()
        values = tuple(item.version for item in releases)
        self.combo.configure(values=values, state="readonly" if values else "disabled")
        if values:
            self.combo.current(values.index(previous) if previous in values else 0)
            self.catalog_help.configure(text=self.tr("Drukarka sama pobierze obraz i sprawdzi jego sumę SHA-256."))
        else:
            self.selected.set(self.tr("Brak dostępnych wydań"))
            self.catalog_help.configure(text=self.tr("Możesz wskazać obraz .bin w zakładce Plik lokalny."))

    def choose_file(self):
        value = filedialog.askopenfilename(parent=self.root, title=self.tr("Wybierz plik…"),
                                           filetypes=[("FluidU1 Local Update", "*.bin")])
        if not value:
            return
        self.path = Path(value)
        self.image_name.set(self.path.name)
        sidecar = self.path.with_name(self.path.name + ".sha256")
        try:
            with sidecar.open(encoding="utf-8-sig") as file:
                match = re.search(r"(?<!\w)[a-fA-F0-9]{64}(?!\w)", file.read(1024))
        except OSError:
            match = None
        self.sha.set(match.group() if match else "")
        self.notice()

    def start(self):
        if self.busy:
            return
        choice = self.combo.current()
        online = self.source.get() == "catalog"
        self.release = self.releases[choice] if online and choice >= 0 else None
        if online and not self.release:
            self.error(ValueError("Wybierz wydanie z katalogu lub przejdź do pliku lokalnego."))
            return
        if not online and (not self.path or not SHA256.fullmatch(self.sha.get().strip())):
            self.error(ValueError("Wskaż obraz .bin i wpisz jego sumę SHA-256."))
            return
        try:
            address = str(ipaddress.IPv4Address(self.address.get().strip()))
        except ValueError:
            self.error(ValueError("Wpisz poprawny adres IPv4 drukarki."))
            return
        self.local_sha = self.sha.get().strip().lower()
        if self.release:
            automatic = bool(self.release.install_metadata_url or self.release.gui_sha256)
            name = self.release.version
        else:
            automatic = self.path.with_name(self.path.name + ".install.json").exists()
            name = self.path.name
        if automatic and not self.theme.confirm(
                self.root, "Aktualizacja Snapmaker U1",
                f"{address}\n{name}\n\n{self.tr('@update_warning')}", "Zainstaluj", symbol="restart"):
            return
        password = "" if os.environ.get('FLUID_INSTALLER_IDENTITY_FILE') else "snapmaker"
        self.begin(address, "root", password)

    def begin(self, address, user, password):
        self.work("Sprawdzanie obrazu…", lambda: self.transfer(address, user, password),
                  self.staged, lambda error: self.transfer_error(address, error))

    def info_panel(self, symbol, title, message, *, color=ACCENT, title_style="PanelTitle.TLabel"):
        px = self.px
        panel = self.panel(self.content, separated=True)
        panel.pack(fill="x", pady=(px(8 if self.compact else 14), 0))
        ttk.Label(panel, image=self.theme.icon(symbol, color, 39, badge=True), style="PanelIcon.TLabel").pack(
            side="left", anchor="n", padx=(0, px(13)))
        body = ttk.Frame(panel, style="PanelInterior.TFrame")
        body.pack(side="left", fill="both", expand=True)
        self.copy_label(body, title, title_style, 96).pack(fill="x", pady=(0, px(3)))
        self.copy_label(body, message, "PanelText.TLabel", 96).pack(fill="x")
        return body

    def show_results(self, results):
        self.discovered = results
        self.devices.configure(values=results)
        if len(results) == 1 and not self.address.get().strip():
            self.devices.current(0)
        if results:
            self.notice(f"{self.tr('Znajdź drukarkę')} · {len(results)}", "Success.TLabel")
        else:
            self.notice("Nie znaleziono drukarki. Wpisz adres IPv4 ręcznie.")

    def credentials(self, address, failure=None):
        px = self.px
        dialog, form = self.theme.dialog(self.root, "Dostęp SSH do U1", "key")
        if failure:
            ttk.Label(form, text=self.tr(str(failure)), wraplength=px(430), style="Error.TLabel").pack(
                fill="x", pady=(0, px(10)))
        ttk.Label(form, text=f"Snapmaker U1 · {address}", style="Header.TLabel").pack(anchor="w", pady=(0, px(5)))
        ttk.Label(form, text=self.tr("Na ekranie U1 otwórz Ustawienia → Konserwacja → Dostęp root. "
                                        "Zaakceptuj komunikat i włącz dostęp."), style="Lead.TLabel",
                  wraplength=px(430)).pack(fill="x")
        panel = self.panel(form)
        panel.pack(fill="x", pady=(px(16), 0))
        login = tk.StringVar(dialog, value="root")
        identity = os.environ.get('FLUID_INSTALLER_IDENTITY_FILE')
        rejected = isinstance(failure, paramiko.AuthenticationException)
        password = tk.StringVar(dialog, value="" if identity or rejected else "snapmaker")
        ttk.Label(panel, text=self.tr("Login SSH"), style="Field.TLabel").pack(anchor="w")
        ttk.Entry(panel, textvariable=login, width=20).pack(fill="x", pady=(px(6), px(12)))
        ttk.Label(panel, text=self.tr("Hasło SSH"), style="Field.TLabel").pack(anchor="w")
        entry = ttk.Entry(panel, textvariable=password, show="•", width=20)
        entry.pack(fill="x", pady=(px(6), px(10)))
        ttk.Button(panel, text=self.tr("Wstaw fabryczne hasło"), command=lambda: password.set("snapmaker")).pack(anchor="w")
        if identity:
            ttk.Label(panel, text=f"Klucz SSH: {Path(identity).name}", style="FieldHelp.TLabel").pack(anchor="w", pady=(px(6), 0))
        error = ttk.Label(panel, style="PanelError.TLabel")

        def proceed():
            user, secret = login.get().strip(), password.get()
            if not user or not (secret or identity):
                error.configure(text=self.tr("Wpisz login i hasło drukarki."))
                error.pack(anchor="w", pady=(px(8), 0))
                return
            dialog.destroy()
            self.begin(address, user, secret)

        controls = ttk.Frame(form)
        controls.pack(fill="x", pady=(px(18), 0))
        ttk.Button(controls, text=self.tr("Anuluj"), style="Ghost.TButton", command=dialog.destroy).pack(side="left")
        ttk.Button(controls, text=self.tr("Ponów"), style="Accent.TButton",
                   command=proceed).pack(side="right")
        dialog.bind("<Return>", lambda _event: proceed())
        self.theme.show_dialog(dialog, self.root, entry)

    def transfer_error(self, address, error):
        self.error(error)
        if isinstance(error, paramiko.BadHostKeyException):
            self.error(ValueError("Klucz SSH drukarki się zmienił. Sprawdź adres i tożsamość urządzenia przed kolejną próbą."))
        elif isinstance(error, (paramiko.AuthenticationException, paramiko.ssh_exception.NoValidConnectionsError,
                                TimeoutError, ConnectionRefusedError)):
            self.credentials(address, error)

    def changed_key(self, address, new, old):
        result = queue.Queue(maxsize=1)
        text = self.tr("Po aktualizacji U1 przedstawia inny klucz. Zaakceptuj go tylko, jeśli to Twoja drukarka.")
        self.events.put(("ask", ("Klucz SSH U1 zmienił się", f"{address} · {text}", "Potwierdź klucz",
                                 f"{old} → {new}", result)))
        return result.get()

    def transfer(self, address, user, password):
        release, source = self.release, self.path

        def progress(*data):
            self.events.put(("progress", data))

        def confirm(host, fingerprint):
            result = queue.Queue(maxsize=1)
            self.events.put(("confirm", (host, fingerprint, result)))
            return result.get()

        def note(text):
            self.events.put(("status", text))

        if release:
            sha = release_checksum(release)
            gui_sha256, target_firmware = release_identity(release, sha)
            image = OnlineImage(release.url, release_size(release))
        else:
            sha = self.local_sha
            gui_sha256, target_firmware = local_identity(source, sha)
            image = LocalImage(source, check_image(source, sha))
        filename = deliver(address, user, password, image, sha, confirm, self.changed_key, progress, note)
        return Staged(filename, address, user, password, sha, gui_sha256, target_firmware)

    def staged(self, staging):
        if staging.gui_sha256:
            self.install(staging)
            return
        self.render_page = lambda: self.staged(staging)
        px = self.px
        self.reset("Obraz gotowy na U1",
                   "Odłącz pendrive, jeśli jest podłączony. Na ekranie U1 otwórz Local Update i wybierz ten plik.", 1)
        panel = self.panel(self.content)
        panel.pack(fill="x")
        header = ttk.Frame(panel, style="PanelInterior.TFrame")
        header.pack(fill="x", pady=(0, px(16)))
        ttk.Label(header, image=self.theme.icon("check", SUCCESS, 42, badge=True),
                  style="PanelIcon.TLabel").pack(side="left", padx=(0, px(13)))
        summary = ttk.Frame(header, style="PanelInterior.TFrame")
        summary.pack(side="left", fill="x", expand=True)
        ttk.Label(summary, text=self.tr("Obraz przesłany i sprawdzony"), style="PanelSuccess.TLabel").pack(anchor="w")
        ttk.Label(summary, text=f"Snapmaker U1 · {staging.address}", style="PanelText.TLabel").pack(anchor="w",
                                                                                                 pady=(px(2), 0))
        ttk.Label(panel, text=self.tr("Plik aktualizacji"), style="Field.TLabel").pack(anchor="w")
        self.staged_filename = tk.StringVar(self.root, value=staging.filename)
        ttk.Entry(panel, textvariable=self.staged_filename, state="readonly", width=16,
                  font=self.theme.font(14, mono=True)).pack(fill="x", pady=(px(7), 0))
        if staging.target_firmware:
            self.copy_label(panel, f"{self.tr('@firmware')}: {staging.target_firmware}", "FieldHelp.TLabel", 42).pack(
                fill="x", pady=(px(10), 0))
        self.action("Wstecz", self.show_release, symbol="back", side="left")
        self.action("Zamknij", self.close, primary=True, symbol="check")

    def install(self, staging):
        if self.busy:
            return
        token = uuid.uuid4().hex
        self.reset("Aktualizowanie U1", "Kreator zweryfikuje instalację po ponownym uruchomieniu drukarki.", 1)
        self.info_panel("restart", f"Snapmaker U1 · {staging.address}",
                        "Trwa aktualizacja pełnego obrazu. Pozostaw drukarkę podłączoną do zasilania.")
        self.action("Zamknij", self.close, side="left").state(("disabled",))

        def run():
            start_update(staging, token)
            return verify_update(staging, token, lambda message: self.events.put(("status", message)),
                                 translate=self.tr, confirm_key=self.changed_key)

        self.work("Uruchamianie fabrycznego aktualizatora…", run, self.update_finished,
                  lambda error: self.update_finished((False, str(error))), hold=True)

    def update_finished(self, result):
        self.render_page = lambda: self.update_finished(result)
        verified, message = result
        self.reset("Aktualizacja zakończona" if verified else "Sprawdź stan aktualizacji",
                   "Drukarka uruchomiła się ponownie." if verified else "Sprawdź komunikat poniżej i ekran drukarki.", 1)
        self.info_panel("check" if verified else "alert", "FluidU1 jest gotowy" if verified else "Aktualizacja niepotwierdzona",
                        message, color=SUCCESS if verified else DANGER,
                        title_style="PanelSuccess.TLabel" if verified else "PanelTitle.TLabel")
        self.action("Zamknij", self.close, primary=True, symbol="check")


def main():
    parser = argparse.ArgumentParser(description="FluidU1 SSH Installer")
    parser.add_argument("--catalog", default=os.environ.get("FLUID_INSTALLER_CATALOG", PUBLIC_RELEASES_API))
    args = parser.parse_args()
    root = tk.Tk()
    Installer(root, args.catalog)
    root.mainloop()


if __name__ == "__main__":
    main()
