#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANDROID_DIR="$ROOT_DIR/android"
MAIN_DIR="$ANDROID_DIR/app/src/main"
BUILD_DIR="$ANDROID_DIR/build"
OUT_DIR="$ROOT_DIR/downloads"
OUT_APK="$OUT_DIR/amigo-secreto.apk"

SDK_ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/android-sdk}}"
if [[ ! -d "$SDK_ROOT" ]]; then
  echo "ERROR: Android SDK not found at $SDK_ROOT" >&2
  exit 1
fi

pick_highest_platform() {
  local p
  for v in 36 35 34; do
    p="$SDK_ROOT/platforms/android-$v/android.jar"
    if [[ -f "$p" ]]; then
      echo "$p"
      return 0
    fi
  done
  local latest
  latest=$(find "$SDK_ROOT/platforms" -maxdepth 2 -name "android.jar" 2>/dev/null | sort -V | tail -n 1 || true)
  if [[ -n "$latest" ]]; then
    echo "$latest"
    return 0
  fi
  return 1
}

pick_highest_build_tools() {
  local bt
  bt=$(find "$SDK_ROOT/build-tools" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | sort -V | tail -n 1 || true)
  if [[ -n "$bt" && -x "$bt/aapt2" && -x "$bt/d8" && -x "$bt/zipalign" && -x "$bt/apksigner" ]]; then
    echo "$bt"
    return 0
  fi
  return 1
}

ANDROID_JAR="$(pick_highest_platform)"
BUILD_TOOLS="$(pick_highest_build_tools)"

echo "==> Usando ANDROID_JAR: $ANDROID_JAR"
echo "==> Usando BUILD_TOOLS: $BUILD_TOOLS"

# 1. Ejecutar pruebas unitarias puras de Java
echo "==> Ejecutando pruebas unitarias Java..."
rm -rf "$BUILD_DIR"
mkdir -p "$BUILD_DIR/test-classes" "$BUILD_DIR/res" "$BUILD_DIR/gen" "$BUILD_DIR/classes" "$BUILD_DIR/dex" "$OUT_DIR"

javac -source 1.8 -target 1.8 -encoding UTF-8 -Xlint:-options \
  -d "$BUILD_DIR/test-classes" \
  "$MAIN_DIR/java/bo/lienzos/amigosecreto/core/"*.java \
  "$ANDROID_DIR/tests/AmigoSecretoTests.java"

java -cp "$BUILD_DIR/test-classes" bo.lienzos.amigosecreto.tests.AmigoSecretoTests

# 2. Compilar recursos con aapt2
echo "==> Compilando recursos con aapt2..."
"$BUILD_TOOLS/aapt2" compile --dir "$MAIN_DIR/res" -o "$BUILD_DIR/res/compiled.zip"

"$BUILD_TOOLS/aapt2" link \
  -I "$ANDROID_JAR" \
  --manifest "$MAIN_DIR/AndroidManifest.xml" \
  --min-sdk-version 26 \
  --target-sdk-version 34 \
  --version-code 3 \
  --version-name "1.0.2" \
  --java "$BUILD_DIR/gen" \
  -o "$BUILD_DIR/unaligned.apk" \
  "$BUILD_DIR/res/compiled.zip"

# 3. Compilar fuentes Java (Java 8)
echo "==> Compilando código Android..."
find "$MAIN_DIR/java" "$BUILD_DIR/gen" -name "*.java" > "$BUILD_DIR/sources.txt"
javac -Xlint:-options -source 1.8 -target 1.8 -encoding UTF-8 \
  -bootclasspath "$ANDROID_JAR" \
  -d "$BUILD_DIR/classes" \
  @"$BUILD_DIR/sources.txt"

# 4. Convertir bytecode a DEX con d8
echo "==> Empaquetando DEX con d8..."
find "$BUILD_DIR/classes" -name "*.class" > "$BUILD_DIR/classes.txt"
"$BUILD_TOOLS/d8" --min-api 26 --lib "$ANDROID_JAR" --output "$BUILD_DIR/dex" @"$BUILD_DIR/classes.txt"

# 5. Inyectar classes.dex en el APK, alinear y firmar
(cd "$BUILD_DIR/dex" && zip -q "$BUILD_DIR/unaligned.apk" classes*.dex)

"$BUILD_TOOLS/zipalign" -f -p 4 "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/aligned.apk"

KEYSTORE_PATH="${AMIGO_KEYSTORE_PATH:-$ANDROID_DIR/sideload-debug.keystore}"
KEYSTORE_PASS="${AMIGO_KEYSTORE_PASS:-android}"
KEY_ALIAS="${AMIGO_KEY_ALIAS:-androiddebugkey}"
KEY_PASS="${AMIGO_KEY_PASS:-android}"

if [[ ! -f "$KEYSTORE_PATH" ]]; then
  echo "ERROR: Keystore not found at $KEYSTORE_PATH" >&2
  exit 1
fi

echo "==> Firmando APK con apksigner..."
"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE_PATH" \
  --ks-pass "pass:$KEYSTORE_PASS" \
  --ks-key-alias "$KEY_ALIAS" \
  --key-pass "pass:$KEY_PASS" \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --v4-signing-enabled false \
  --out "$OUT_APK" \
  "$BUILD_DIR/aligned.apk"
rm -f "$OUT_APK.idsig"

echo "==> Verificando firma APK..."
"$BUILD_TOOLS/apksigner" verify --verbose "$OUT_APK"

echo "==> Verificando badging y permisos..."
BADGING_OUT="$("$BUILD_TOOLS/aapt2" dump badging "$OUT_APK")"
printf '%s\n' "$BADGING_OUT" | head -n 10
PERMS_OUT="$("$BUILD_TOOLS/aapt2" dump permissions "$OUT_APK")"
printf '%s\n' "$PERMS_OUT"
if printf '%s\n' "$PERMS_OUT" | grep -q "android.permission.INTERNET"; then
  echo "ERROR: android.permission.INTERNET no debe estar presente" >&2
  exit 1
fi

(cd "$OUT_DIR" && sha256sum "amigo-secreto.apk" > "amigo-secreto.apk.sha256")
echo "==> APK generado en: $OUT_APK"
ls -lh "$OUT_APK" "$OUT_APK.sha256"
