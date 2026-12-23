#!/bin/sh
set -eu

if [ "$(uname -s)" != Linux ] || [ "$(uname -m)" != x86_64 ]; then
    printf '%s\n' 'Build this package on Linux x86_64.' >&2
    exit 1
fi

release_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
output_dir="$release_dir/../build/fluid-ssh-installer"
work_dir="$release_dir/../build/fluid-ssh-linux-work"
name=FluidU1-SSH-Installer-linux-x86_64
music="$release_dir/../build/fluid-ssh-installer-media/installer-music.wav"

set -- --add-data "$release_dir/fluid-installer-art.webp:." --add-data "$release_dir/fluid-installer-locales.json:."
if [ -f "$music" ]; then
    set -- "$@" --add-data "$music:."
fi
"${FLUID_BUILD_PYTHON:-python3}" -m PyInstaller --noconfirm --onefile --noupx \
    --name "$name" --distpath "$output_dir" --workpath "$work_dir" --specpath "$work_dir" \
    --hidden-import PIL._imagingtk --hidden-import PIL._tkinter_finder \
    "$@" "$release_dir/fluid-install-ssh.py"

cd "$output_dir"
sha256sum "$name" > "$name.sha256"
