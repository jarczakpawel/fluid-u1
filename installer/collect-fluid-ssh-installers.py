#!/usr/bin/env python3
import argparse
import hashlib
import re
import shutil
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument('--input', type=Path, required=True)
parser.add_argument('--output', type=Path, required=True)
parser.add_argument('--version', required=True)
parser.add_argument('--sums', type=Path, required=True)
args = parser.parse_args()

version = args.version
if not re.fullmatch(r'[0-9]+\.[0-9]+\.[0-9]+', version):
    parser.error('Invalid version')


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def checksums(path):
    return {parts[1].lstrip('*'): parts[0].lower()
            for line in path.read_text(encoding='ascii').splitlines()
            if len(parts := line.split()) == 2}


setup = f'FluidU1-SSH-Setup-{version}-x64.exe'
deb = f'fluidu1-ssh-installer_{version}_amd64.deb'
image = f'FluidU1-SSH-Installer-{version}-x86_64.AppImage'
files = [
    ('windows', 'FluidU1-SSH-Installer.exe', f'FluidU1-SSH-Installer-v{version}-windows-x86_64.exe',
     'FluidU1-SSH-Installer.exe.sha256'),
    ('windows', setup, setup, setup + '.sha256'),
    ('linux', 'FluidU1-SSH-Installer-linux-x86_64', f'FluidU1-SSH-Installer-v{version}-linux-x86_64',
     'FluidU1-SSH-Installer-linux-x86_64.sha256'),
    ('linux', deb, deb, deb + '.sha256'),
    ('linux', image, image, image + '.sha256'),
    ('android', 'FluidU1-Android.apk', 'FluidU1-Android.apk', 'FluidU1-Android.apk.sha256'),
]
for arch in ('arm64', 'x86_64'):
    if not (args.input / ('ssh-macos-' + arch)).is_dir():
        print(f'No macOS {arch} installer in this build')
        continue
    for kind in ('zip', 'dmg'):
        files.append((f'macos-{arch}', f'FluidU1-SSH-Installer-macos-{arch}.{kind}',
                      f'FluidU1-SSH-Installer-v{version}-macos-{arch}.{kind}',
                      f'FluidU1-SSH-Installer-macos-{arch}.sha256'))

args.output.mkdir(parents=True)
for folder, source_name, name, checksum_name in files:
    directory = args.input / ('ssh-' + folder)
    source = directory / source_name
    if not source.is_file() or source.stat().st_size < 1:
        raise SystemExit(f'Missing installer: {folder}/{source_name}')
    if checksums(directory / checksum_name).get(source_name) != digest(source):
        raise SystemExit(f'Checksum mismatch: {folder}/{source_name}')
    target = args.output / name
    shutil.copyfile(source, target)
    if name.endswith(('.exe', '.deb', '.AppImage', '.zip', '.dmg', '.apk')):
        (args.output / (name + '.sha256')).write_text(f'{digest(target)}  {name}\n', encoding='ascii')

entries = {name: value for name, value in checksums(args.sums).items()
           if not name.startswith(('FluidU1-SSH-', 'fluidu1-ssh-', 'FluidU1-Android'))}
entries.update({path.name: digest(path) for path in args.output.iterdir()})
(args.output / 'SHA256SUMS').write_text(
    ''.join(f'{entries[name]}  {name}\n' for name in sorted(entries)), encoding='ascii')
print(f'Collected {len(files)} installers for {version}')
