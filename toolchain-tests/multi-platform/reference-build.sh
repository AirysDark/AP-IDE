#!/usr/bin/env sh
set -eu

# Generic desktop reference compile for a selected Arduino package/FQBN.
# Usage: reference-build.sh <package> <version> <fqbn> <output-dir> [additional-index-url]
PACKAGE=${1:-}
CORE_VERSION=${2:-}
FQBN=${3:-}
OUT_DIR=${4:-}
INDEX_URL=${5:-}

if [ -z "$PACKAGE" ] || [ -z "$CORE_VERSION" ] || [ -z "$FQBN" ] || [ -z "$OUT_DIR" ]; then
  echo "Usage: $0 <package> <version> <fqbn> <output-dir> [additional-index-url]" >&2
  exit 2
fi
case "$PACKAGE$CORE_VERSION$FQBN" in
  *[!A-Za-z0-9:._+-]*)
    echo "Invalid package, version, or FQBN token." >&2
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
if [ -n "$(find "$OUT_DIR" -mindepth 1 -maxdepth 1 -print -quit)" ]; then
  echo "Output directory must be empty to prevent stale firmware from being reported as a new build." >&2
  exit 2
fi
BUILD_ROOT=$(mktemp -d "${TMPDIR:-/tmp}/ap-ide-multiplatform.XXXXXX")
trap 'rm -rf "$BUILD_ROOT"' EXIT HUP INT TERM
SKETCH_DIR="$BUILD_ROOT/SmokeTest"
mkdir -p "$SKETCH_DIR"
cp "$SCRIPT_DIR/SmokeTest.ino" "$SKETCH_DIR/SmokeTest.ino"

CLI_VERSION=$(arduino-cli version)
if [ -n "$INDEX_URL" ]; then
  arduino-cli core update-index --additional-urls "$INDEX_URL"
  arduino-cli core install "$PACKAGE@$CORE_VERSION" --additional-urls "$INDEX_URL"
else
  arduino-cli core update-index
  arduino-cli core install "$PACKAGE@$CORE_VERSION"
fi
arduino-cli compile --fqbn "$FQBN" --warnings all --output-dir "$OUT_DIR" "$SKETCH_DIR"

if ! find "$OUT_DIR" -type f -size +0c -print | grep -q .; then
  echo "Compile succeeded but produced no non-empty artifacts." >&2
  exit 1
fi

if command -v sha256sum >/dev/null 2>&1; then
  HASH_TOOL=sha256sum
elif command -v shasum >/dev/null 2>&1; then
  HASH_TOOL="shasum -a 256"
else
  echo "Need sha256sum or shasum to record artifact digests." >&2
  exit 127
fi

REPORT="$OUT_DIR/reference-build.txt"
{
  echo "board_fqbn=$FQBN"
  echo "core_package=$PACKAGE"
  echo "core_version=$CORE_VERSION"
  echo "arduino_cli_version=$CLI_VERSION"
  echo "artifacts:"
  find "$OUT_DIR" -maxdepth 1 -type f ! -name reference-build.txt -size +0c -print | sort | while IFS= read -r artifact; do
    case "$HASH_TOOL" in
      sha256sum) digest=$(sha256sum "$artifact" | awk '{print $1}') ;;
      *) digest=$(shasum -a 256 "$artifact" | awk '{print $1}') ;;
    esac
    printf '%s sha256=%s bytes=%s\n' "$(basename "$artifact")" "$digest" "$(wc -c < "$artifact" | tr -d ' ')"
  done
} > "$REPORT"

echo "Reference build succeeded."
cat "$REPORT"
