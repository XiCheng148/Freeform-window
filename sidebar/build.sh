#!/usr/bin/env bash
# Builds the sidebar APK on Linux or macOS. Needs JDK 17, Android SDK Platform 36,
# Build Tools 36.0.0 and NDK 28.2.13676358, the same tools build.ps1 uses on Windows.
#
#   ANDROID_HOME=/path/to/sdk ./build.sh
#
# Set KEYSTORE and KEYSTORE_PASS to sign with your own key (out/test-signing.jks otherwise).
set -euo pipefail

cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[ -n "$SDK" ] || { echo "Set ANDROID_HOME or ANDROID_SDK_ROOT." >&2; exit 1; }
SDK="$(cd "$SDK" && pwd)"
NDK="${NDK:-$SDK/ndk/28.2.13676358}"
TOOLS="$SDK/build-tools/36.0.0"
ANDROID="$SDK/platforms/android-36/android.jar"
case "$(uname -s)" in
    Darwin) HOST=darwin-x86_64 ;;
    *)      HOST=linux-x86_64 ;;
esac
CLANG="$NDK/toolchains/llvm/prebuilt/$HOST/bin/clang++"
[ -f "$ANDROID" ] || { echo "Missing $ANDROID: install SDK Platform 36." >&2; exit 1; }
[ -x "$CLANG" ] || { echo "Missing $CLANG: install NDK 28.2.13676358." >&2; exit 1; }

KEYSTORE="${KEYSTORE:-out/test-signing.jks}"
KEYSTORE_PASS="${KEYSTORE_PASS:-android}"
KEY_ALIAS="${KEY_ALIAS:-androiddebugkey}"

rm -rf out/gen out/classes out/pack out/*.zip out/*.apk
mkdir -p out/gen out/classes out/jars ../dist

# Shizuku's runtime: its classes go into our dex.
for name in api provider aidl shared; do
    aar="out/jars/$name-13.1.5.aar"
    if [ ! -f "$aar" ]; then
        curl -fsSL --retry 6 --retry-delay 10 --retry-all-errors -o "$aar.part" \
            "https://repo.maven.apache.org/maven2/dev/rikka/shizuku/$name/13.1.5/$name-13.1.5.aar"
        mv "$aar.part" "$aar"
    fi
    unzip -q -o "$aar" classes.jar -d "out/jars/$name"
    mv "out/jars/$name/classes.jar" "out/jars/$name.jar"
done

# Native geometry: the same code the Windows build compiles.
build_library() {
    "$CLANG" --target="$2" -std=c++17 -O2 -shared -fPIC -fvisibility=hidden \
        -static-libstdc++ -Wl,-z,max-page-size=16384 \
        native/geometry.cpp native/jni.cpp -o "out/$1-libfreeform_geometry.so"
}
build_library arm64-v8a aarch64-linux-android26
build_library x86_64 x86_64-linux-android26

# Resources and the R class.
"$TOOLS/aapt2" compile --dir res -o out/resources.zip
"$TOOLS/aapt2" link -I "$ANDROID" --manifest AndroidManifest.xml --java out/gen \
    -o out/resources.apk out/resources.zip

# The AIDL interface the app and Shizuku's user service share.
cp -R aidl out/aidl
find out/aidl -name '*.aidl' -exec sed -i 's/\r$//' {} +
"$TOOLS/aidl" -Iout/aidl -oout/gen out/aidl/app/freeformwindow/sidebar/ILauncher.aidl
sed -i '/Using:/d' out/gen/app/freeformwindow/sidebar/ILauncher.java

# Java, then dex.
javac -encoding UTF-8 --release 8 -nowarn \
    -classpath "$ANDROID:$(ls out/jars/*.jar | paste -sd:)" -d out/classes \
    $(find src out/gen -name '*.java' -type f | sort)
(cd out/classes && jar cf ../app.jar .)
"$TOOLS/d8" --lib "$ANDROID" --min-api 26 --output out/dex.zip out/app.jar out/jars/*.jar

# Pack: add the dex, the native libraries and Shizuku's licence to the linked APK
# instead of rebuilding it, so resources.arsc stays stored: Android refuses to
# install a package that deflates its resource table.
mkdir -p out/pack
unzip -q -o out/dex.zip -d out/pack
for abi in arm64-v8a x86_64; do
    mkdir -p "out/pack/lib/$abi"
    cp "out/$abi-libfreeform_geometry.so" "out/pack/lib/$abi/libfreeform_geometry.so"
done
mkdir -p out/pack/assets
cp SHIZUKU-LICENSE.txt out/pack/assets/SHIZUKU-LICENSE.txt
cp out/resources.apk out/unaligned.apk
(cd out/pack && zip -q -X -r ../unaligned.apk .)
"$TOOLS/zipalign" -f 4 out/unaligned.apk out/aligned.apk
if "$TOOLS/zipalign" -c -v 4 out/aligned.apk | grep -q 'resources.arsc (OK - compressed)'; then
    echo "resources.arsc is deflated; Android will not install this package." >&2
    exit 1
fi

# Sign.
if [ ! -f "$KEYSTORE" ]; then
    mkdir -p "$(dirname "$KEYSTORE")"
    keytool -genkeypair -keystore "$KEYSTORE" -storepass "$KEYSTORE_PASS" -keypass "$KEYSTORE_PASS" \
        -alias "$KEY_ALIAS" -dname "CN=Android Debug,O=Android,C=US" -keyalg RSA -keysize 2048 \
        -validity 10000
fi
VERSION="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml | head -n 1)"
FINAL="../dist/Freeform-window-v$VERSION-Sidebar.apk"
"$TOOLS/apksigner" sign --ks "$KEYSTORE" --ks-pass "pass:$KEYSTORE_PASS" --v4-signing-enabled false \
    --out "$FINAL" out/aligned.apk
"$TOOLS/apksigner" verify --verbose "$FINAL"
echo "$(cd "$(dirname "$FINAL")" && pwd)/$(basename "$FINAL")"
