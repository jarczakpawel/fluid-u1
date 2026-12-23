#!/bin/sh
set -eu

release_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
output_dir="$release_dir/../build/fluid-ssh-installer"
payload="$output_dir/FluidU1-SSH-Installer-linux-x86_64"
python=${FLUID_BUILD_PYTHON:-python3}
version=${1:?Pass the desktop installer version, for example 0.1.0.}
appimagetool=${FLUID_APPIMAGETOOL:-appimagetool}

if [ "$(uname -s):$(uname -m)" != Linux:x86_64 ]; then
    printf '%s\n' 'Package the installer on Linux x86_64.' >&2
    exit 1
fi
dpkg --validate-version "$version"
if [ ! -x "$payload" ]; then
    printf '%s\n' 'Run build-fluid-ssh-linux.sh first.' >&2
    exit 1
fi

staging=$(mktemp -d)
trap 'rm -rf -- "$staging"' EXIT
app="$staging/FluidU1.AppDir"
deb="$staging/deb"
id=fluidu1-ssh-installer
desktop="$id.desktop"
icon="usr/share/icons/hicolor/256x256/apps/$id.png"
deb_name="${id}_${version}_amd64.deb"
image_name="FluidU1-SSH-Installer-${version}-x86_64.AppImage"

mkdir -p "$app/usr/share/applications" "$app/$(dirname -- "$icon")" "$app/usr/bin"
install -m 755 "$payload" "$app/usr/bin/$id"
"$python" -c 'from PIL import Image; import sys; Image.open(sys.argv[1]).convert("RGBA").resize((256, 256), Image.Resampling.LANCZOS).save(sys.argv[2])' \
    "$release_dir/fluid-installer.ico" "$app/$icon"
cat > "$app/usr/share/applications/$desktop" <<'EOF'
[Desktop Entry]
Type=Application
Name=FluidU1 SSH Installer
Comment=Install FluidU1 on a Snapmaker U1
Exec=fluidu1-ssh-installer
Icon=fluidu1-ssh-installer
Terminal=false
Categories=Utility;
EOF

mkdir -p "$deb/DEBIAN"
cp -a "$app/usr" "$deb/"
cat > "$deb/DEBIAN/control" <<EOF
Package: $id
Version: $version
Section: utils
Priority: optional
Architecture: amd64
Maintainer: FluidU1 GUI Team
Depends: libc6 (>= 2.36), libx11-6, libxext6, libxft2, libxrender1, libxss1, libfontconfig1, ca-certificates
Recommends: libasound2 | libasound2t64, libpulse0
Conflicts: fluid-ssh-installer
Replaces: fluid-ssh-installer
Provides: fluid-ssh-installer
Description: FluidU1 SSH installer for Snapmaker U1
 Desktop wizard for downloading or selecting a FluidU1 image and installing it
 through the printer's Local Update mechanism.
EOF
dpkg-deb -Zgzip -z1 --root-owner-group --build "$deb" "$staging/$deb_name"

ln -s "usr/share/applications/$desktop" "$app/$desktop"
ln -s "$icon" "$app/$id.png"
ln -s "$icon" "$app/.DirIcon"
cat > "$app/AppRun" <<'EOF'
#!/bin/sh
set -eu
root=${APPDIR:-$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)}
exec "$root/usr/bin/fluidu1-ssh-installer" "$@"
EOF
chmod 755 "$app/AppRun"
set -- --no-appstream
if [ -n "${FLUID_APPIMAGE_RUNTIME:-}" ]; then
    set -- "$@" --runtime-file "$FLUID_APPIMAGE_RUNTIME"
fi
ARCH=x86_64 APPIMAGE_EXTRACT_AND_RUN=1 "$appimagetool" "$@" "$app" "$staging/$image_name"

mv "$staging/$deb_name" "$staging/$image_name" "$output_dir/"
cd "$output_dir"
sha256sum "$deb_name" > "$deb_name.sha256"
sha256sum "$image_name" > "$image_name.sha256"
