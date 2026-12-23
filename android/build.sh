#!/bin/sh
set -eu

root="$(cd "$(dirname "$0")" && pwd)"
version="${1:-1.0.2}"
output="${2:-$root/build/FluidU1-Android.apk}"
code="${ANDROID_VERSION_CODE:-$(printf '%s' "$version" | awk -F. '{print $1 * 10000 + $2 * 100 + $3}')}"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
platform="${ANDROID_JAR:-$(ls -d "$sdk"/platforms/android-*/android.jar | sort -V | tail -n 1)}"
tools="${ANDROID_BUILD_TOOLS:-$(ls -d "$sdk"/build-tools/* | sort -V | tail -n 1)}"
work="$root/build/work"

rm -rf "$work"
mkdir -p "$work/gen" "$work/classes" "$work/dex" "$(dirname "$output")"
"$tools/aapt2" compile --dir "$root/res" -o "$work/res.zip"
"$tools/aapt2" link -I "$platform" --manifest "$root/AndroidManifest.xml" --java "$work/gen" \
    --min-sdk-version 12 --target-sdk-version 29 --version-code "$code" --version-name "$version" \
    -o "$work/app.apk" "$work/res.zip"
find "$root/src" "$work/gen" -name '*.java' > "$work/sources"
javac -nowarn -Xlint:-options -encoding UTF-8 -source 8 -target 8 -bootclasspath "$platform" \
    -d "$work/classes" @"$work/sources"
find "$work/classes" -name '*.class' > "$work/compiled"
java -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 12 --lib "$platform" \
    --output "$work/dex" @"$work/compiled"
TZ=UTC touch -t 198001010000 "$work/dex/classes.dex"
(cd "$work/dex" && TZ=UTC jar uf "$work/app.apk" classes.dex)
"$tools/zipalign" -f -p 4 "$work/app.apk" "$work/aligned.apk"
if [ -n "${ANDROID_KEYSTORE:-}" ]; then
    "$tools/apksigner" sign --ks "$ANDROID_KEYSTORE" --ks-pass env:ANDROID_KEYSTORE_PASSWORD \
        --min-sdk-version 12 --out "$output" "$work/aligned.apk"
    rm -f "$output.idsig"
    "$tools/apksigner" verify --min-sdk-version 12 "$output"
else
    cp "$work/aligned.apk" "$output"
fi
sha256sum "$output"
