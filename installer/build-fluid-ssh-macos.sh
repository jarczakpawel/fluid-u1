#!/bin/sh
set -eu

if [ "$(uname -s)" != Darwin ]; then
    printf '%s\n' 'Build on macOS.' >&2
    exit 1
fi

release_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
output_dir="$release_dir/../build/fluid-ssh-installer"
work_dir="$release_dir/../build/fluid-ssh-macos-work"
python=${FLUID_BUILD_PYTHON:-python3}
arch=$(uname -m)
case "$arch" in
    arm64|x86_64) ;;
    *) printf '%s\n' 'Unsupported macOS architecture.' >&2; exit 1 ;;
esac
mkdir -p "$output_dir" "$work_dir"
iconset="$work_dir/Fluid.iconset"
mkdir -p "$iconset"
"$python" - "$release_dir/fluid-installer.ico" "$iconset" <<'PY'
from pathlib import Path
from PIL import Image
import sys
source = Image.open(sys.argv[1]).convert('RGBA')
folder = Path(sys.argv[2])
for size in (16, 32, 128, 256, 512):
    source.resize((size, size), Image.Resampling.LANCZOS).save(folder / f'icon_{size}x{size}.png')
    source.resize((size * 2, size * 2), Image.Resampling.LANCZOS).save(folder / f'icon_{size}x{size}@2x.png')
PY
iconutil -c icns "$iconset" -o "$work_dir/Fluid.icns"
set -- --add-data "$release_dir/fluid-installer-art.webp:." --add-data "$release_dir/fluid-installer-locales.json:."
music="$release_dir/../build/fluid-ssh-installer-media/installer-music.wav"
if [ -f "$music" ]; then
    set -- "$@" --add-data "$music:." --hidden-import miniaudio
fi
"$python" -m PyInstaller --noconfirm --onedir --windowed --noupx \
    --name FluidU1-SSH-Installer --osx-bundle-identifier org.fluidu1.ssh-installer \
    --target-arch "$arch" --icon "$work_dir/Fluid.icns" \
    --distpath "$output_dir" --workpath "$work_dir/pyinstaller" --specpath "$work_dir" \
    --hidden-import PIL._imagingtk --hidden-import PIL._tkinter_finder \
    "$@" "$release_dir/fluid-install-ssh.py"
app="$output_dir/FluidU1-SSH-Installer.app"
test -f "$app/Contents/Info.plist"
case ${GITHUB_REF_NAME:-} in
    installer-v*) version=${GITHUB_REF_NAME#installer-v} ;;
    *) version=${FLUID_INSTALLER_VERSION:-$(tr -d '[:space:]' < "$release_dir/fluid-version.txt")} ;;
esac
printf '%s' "$version" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$' || { echo 'Invalid SSH installer version' >&2; exit 1; }
plutil -replace CFBundleShortVersionString -string "$version" "$app/Contents/Info.plist"
plutil -replace CFBundleVersion -string "$version" "$app/Contents/Info.plist"
codesign --force --deep --sign - "$app"
codesign --verify --deep --strict --verbose=2 "$app"
zip="$output_dir/FluidU1-SSH-Installer-macos-$arch.zip"
dmg="$output_dir/FluidU1-SSH-Installer-macos-$arch.dmg"
ditto -c -k --sequesterRsrc --keepParent "$app" "$zip"
staging=$(mktemp -d)
trap 'rm -rf -- "$staging"' EXIT
cp -R "$app" "$staging/FluidU1-SSH-Installer.app"
ln -s /Applications "$staging/Applications"
hdiutil create -ov -fs HFS+ -format UDZO -volname 'FluidU1 SSH Installer' -srcfolder "$staging" "$dmg" >/dev/null
cd "$output_dir"
shasum -a 256 "${zip##*/}" "${dmg##*/}" > "FluidU1-SSH-Installer-macos-$arch.sha256"
