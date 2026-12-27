#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"

if [ ! -d "$SDK/build-tools" ] || [ ! -d "$SDK/platforms" ]; then
  echo "Errore: Android SDK non trovato in $SDK"
  echo "Imposta ANDROID_HOME=/percorso/Android/Sdk"
  exit 1
fi

BT="$(ls -1d "$SDK/build-tools/"* | sort -V | tail -n 1)"
AJ="$(ls -1 "$SDK/platforms/"*/android.jar | sort -V | tail -n 1)"
OUT="$ROOT/build"
DIST="$ROOT/dist"
LIBS="$ROOT/libs/jars"
AARS="$ROOT/libs/aar"

echo "Build-tools: $BT"
echo "Platform:    $AJ"

# 1. Scarica librerie ExoPlayer 2.19.1 se mancanti
if [ ! -f "$LIBS/exoplayer-core.jar" ]; then
  echo "Scarico librerie minime ExoPlayer 2.19.1..."
  mkdir -p "$AARS" "$LIBS"
  python3 - "$AARS" "$LIBS" <<'PY'
import urllib.request, zipfile, os, sys
out_aar, out_jar = sys.argv[1], sys.argv[2]
ver = "2.19.1"
gbase = "https://dl.google.com/dl/android/maven2"
mbase = "https://repo1.maven.org/maven2"
deps = [
    ("exoplayer-core", f"{gbase}/com/google/android/exoplayer/exoplayer-core/{ver}/exoplayer-core-{ver}.aar"),
    ("exoplayer-common", f"{gbase}/com/google/android/exoplayer/exoplayer-common/{ver}/exoplayer-common-{ver}.aar"),
    ("exoplayer-datasource", f"{gbase}/com/google/android/exoplayer/exoplayer-datasource/{ver}/exoplayer-datasource-{ver}.aar"),
    ("exoplayer-extractor", f"{gbase}/com/google/android/exoplayer/exoplayer-extractor/{ver}/exoplayer-extractor-{ver}.aar"),
    ("exoplayer-decoder", f"{gbase}/com/google/android/exoplayer/exoplayer-decoder/{ver}/exoplayer-decoder-{ver}.aar"),
    ("exoplayer-database", f"{gbase}/com/google/android/exoplayer/exoplayer-database/{ver}/exoplayer-database-{ver}.aar"),
    ("exoplayer-container", f"{gbase}/com/google/android/exoplayer/exoplayer-container/{ver}/exoplayer-container-{ver}.aar"),
    ("exoplayer-hls", f"{gbase}/com/google/android/exoplayer/exoplayer-hls/{ver}/exoplayer-hls-{ver}.aar"),
    ("exoplayer-dash", f"{gbase}/com/google/android/exoplayer/exoplayer-dash/{ver}/exoplayer-dash-{ver}.aar"),
    ("androidx-collection", f"{gbase}/androidx/collection/collection/1.2.0/collection-1.2.0.jar"),
    ("androidx-annotation", f"{gbase}/androidx/annotation/annotation/1.6.0/annotation-1.6.0.jar"),
    ("guava-core", f"{mbase}/com/google/guava/guava/31.1-android/guava-31.1-android.jar"),
    ("listenablefuture", f"{mbase}/com/google/guava/listenablefuture/9999.0-empty-to-avoid-conflict-with-guava/listenablefuture-9999.0-empty-to-avoid-conflict-with-guava.jar"),
    ("failureaccess", f"{mbase}/com/google/guava/failureaccess/1.0.1/failureaccess-1.0.1.jar"),
]
for name, url in deps:
    print(f"  - {name}")
    if url.endswith(".jar"):
        urllib.request.urlretrieve(url, os.path.join(out_jar, f"{name}.jar"))
    else:
        dest = os.path.join(out_aar, f"{name}.aar")
        urllib.request.urlretrieve(url, dest)
        with zipfile.ZipFile(dest) as z:
            if "classes.jar" in z.namelist():
                with open(os.path.join(out_jar, f"{name}.jar"), "wb") as f:
                    f.write(z.read("classes.jar"))
PY
fi

# 2. Prepara cartelle
rm -rf "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/unaligned.apk" "$OUT/aligned.apk" "$OUT/classes.jar" "$OUT/aapt_rules.pro"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$DIST"

CP="$AJ"
for j in "$LIBS"/*.jar; do
  CP="$CP:$j"
done

# 3. Compila risorse
"$BT/aapt2" compile --dir "$ROOT/res" -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$AJ" \
  --manifest "$ROOT/AndroidManifest.xml" \
  --java "$OUT/gen" \
  --proguard "$OUT/aapt_rules.pro" \
  "$OUT/res.zip" \
  --auto-add-overlay

# 4. Compila Java
javac --release 8 -cp "$CP" -d "$OUT/classes" \
  "$OUT/gen/com/igor/firelauncher/R.java" \
  "$ROOT/src/com/igor/firelauncher/MainActivity.java" \
  "$ROOT/src/com/igor/firelauncher/TvActivity.java" \
  "$ROOT/src/com/igor/firelauncher/BootReceiver.java" \
  "$ROOT/src/com/igor/firelauncher/HomeInterceptorService.java"

# 5. R8 shrinking & optimization (falls back to d8 if R8 is unavailable)
jar cf "$OUT/classes.jar" -C "$OUT/classes" .
if [ -f "$BT/lib/d8.jar" ] && [ -f "$ROOT/proguard-rules.pro" ]; then
  echo "Ottimizzazione bytecode con R8..."
  java -cp "$BT/lib/d8.jar" com.android.tools.r8.R8 \
    --release \
    --min-api 22 \
    --lib "$AJ" \
    --pg-conf "$ROOT/proguard-rules.pro" \
    --pg-conf "$OUT/aapt_rules.pro" \
    --output "$OUT/dex" \
    "$OUT/classes.jar" "$LIBS"/*.jar
else
  "$BT/d8" --lib "$AJ" --min-api 22 --output "$OUT/dex" "$OUT/classes.jar" "$LIBS"/*.jar
fi

# 6. Pacchettizza APK
python3 - "$OUT/base.apk" "$OUT/unaligned.apk" "$OUT/dex" <<'PY'
import shutil, zipfile, glob, os, sys
base, unaligned, dex_dir = sys.argv[1], sys.argv[2], sys.argv[3]
shutil.copy(base, unaligned)
with zipfile.ZipFile(unaligned, 'a', zipfile.ZIP_DEFLATED) as z:
    for d in sorted(glob.glob(os.path.join(dex_dir, 'classes*.dex'))):
        z.write(d, os.path.basename(d))
PY

# 7. Zipalign e firma
"$BT/zipalign" -f -p 4 "$OUT/unaligned.apk" "$OUT/aligned.apk"
KEYSTORE="${KEYSTORE_PATH:-$OUT/debug.keystore}"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -v -keystore "$KEYSTORE" -storepass android -alias androiddebugkey \
    -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=LumaTV,O=Local,C=IT" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
  --out "$DIST/luma-tv.apk" "$OUT/aligned.apk"

echo ""
echo "OK! APK generato in: $DIST/luma-tv.apk"
ls -lh "$DIST/luma-tv.apk"
