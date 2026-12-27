#!/usr/bin/env sh
set -eu

# Build the UNO R3 acceptance fixture with a pinned desktop Arduino AVR core.
# Usage: ./reference-build.sh 1.8.6 [output-directory]
CORE_VERSION=${1:-}
OUT_DIR=${2:-"$(pwd)/reference-output"}

if [ -z "$CORE_VERSION" ]; then
  echo "Usage: $0 <pinned-arduino-avr-core-version> [output-directory]" >&2
  exit 2
fi
case "$CORE_VERSION" in
  *[!A-Za-z0-9.+_-]*)
    echo "Invalid core version token." >&2
    exit 2
    ;;
esac

if ! command -v arduino-cli >/dev/null 2>&1; then
  echo "arduino-cli is required; install it before running this reference build." >&2
  exit 127
fi

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
mkdir -p "$OUT_DIR"
OUT_DIR=$(CDPATH= cd -- "$OUT_DIR" && pwd)

# Arduino CLI expects the primary .ino basename to match its sketch directory.
# Stage the fixture as SmokeTest/SmokeTest.ino in a temporary directory.
BUILD_ROOT=$(mktemp -d "${TMPDIR:-/tmp}/ap-ide-uno-r3.XXXXXX")
trap 'rm -rf "$BUILD_ROOT"' EXIT HUP INT TERM
SKETCH_DIR="$BUILD_ROOT/SmokeTest"
mkdir -p "$SKETCH_DIR"
cp "$SCRIPT_DIR/SmokeTest.ino" "$SKETCH_DIR/SmokeTest.ino"

CLI_VERSION=$(arduino-cli version)
arduino-cli core update-index
arduino-cli core install "arduino:avr@$CORE_VERSION"
arduino-cli compile --fqbn arduino:avr:uno --warnings all --output-dir "$OUT_DIR" "$SKETCH_DIR"

HEX_FILE="$OUT_DIR/SmokeTest.ino.hex"
if [ ! -s "$HEX_FILE" ]; then
  echo "Expected non-empty firmware output not found: $HEX_FILE" >&2
  exit 1
fi

if command -v sha256sum >/dev/null 2>&1; then
  HEX_SHA256=$(sha256sum "$HEX_FILE" | awk '{print $1}')
elif command -v shasum >/dev/null 2>&1; then
  HEX_SHA256=$(shasum -a 256 "$HEX_FILE" | awk '{print $1}')
else
  echo "Need sha256sum or shasum to record the output digest." >&2
  exit 127
fi

cat > "$OUT_DIR/reference-build.txt" <<EOF
board_fqbn=arduino:avr:uno
core_package=arduino:avr
core_version=$CORE_VERSION
arduino_cli_version=$CLI_VERSION
firmware_file=SmokeTest.ino.hex
firmware_sha256=$HEX_SHA256
EOF

echo "Reference build succeeded."
echo "Report: $OUT_DIR/reference-build.txt"
cat "$OUT_DIR/reference-build.txt"
