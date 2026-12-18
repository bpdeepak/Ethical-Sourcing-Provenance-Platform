#!/usr/bin/env bash
# Checks the macOS branch of scripts/tools.sh without a Mac: a fake `uname` reports
# Darwin-arm64, so the real release URLs, checksums and archive layouts for macOS run on
# Linux. The native Linux branch is covered by `make tools` in the k8s workflow.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=tools.versions
source "$ROOT/scripts/tools.versions"
TOOLS=(kind kubectl helm tilt kubeconform)
REAL_CURL="$(command -v curl)"
export REAL_CURL

fail() { echo "FAIL $*" >&2; exit 1; }

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

# tools.sh installs into <root>/.tools/bin, so each run gets a scratch root of its own.
scratch() {
  mkdir -p "$TMP/$1/scripts"
  cp "$ROOT/scripts/tools.sh" "$ROOT/scripts/tools.versions" "$TMP/$1/scripts/"
}

# `uname` picks the platform; report an Apple Silicon Mac.
mkdir -p "$TMP/stub"
cat >"$TMP/stub/uname" <<'STUB'
#!/usr/bin/env bash
case "$1" in
  -m) echo arm64 ;;
  *) echo Darwin ;;
esac
STUB
chmod +x "$TMP/stub/uname"

scratch macos
echo "installing the macOS tools with uname faked, on $(uname -s)-$(uname -m)"
PATH="$TMP/stub:$PATH" "$TMP/macos/scripts/tools.sh"

for tool in "${TOOLS[@]}"; do
  [ -x "$TMP/macos/.tools/bin/$tool" ] || fail "$tool was not installed"
  # cf fa ed fe is the 64-bit little-endian Mach-O magic, so the URL served a macOS binary.
  magic="$(od -An -tx1 -N4 "$TMP/macos/.tools/bin/$tool" | tr -d ' \n')"
  [ "$magic" = cffaedfe ] || fail "$tool is not a Mach-O binary (magic $magic)"
done

# A second run must reuse the stamps instead of downloading everything again.
second="$(PATH="$TMP/stub:$PATH" "$TMP/macos/scripts/tools.sh")"
for tool in "${TOOLS[@]}"; do
  grep -qx "$tool .* up to date" <<<"$second" || fail "$tool was installed twice"
done

# A corrupted download must abort instead of installing an unverified binary.
scratch corrupt
mkdir -p "$TMP/badcurl"
cat >"$TMP/badcurl/curl" <<'STUB'
#!/usr/bin/env bash
# Return a corrupted body for the kind binary; hand every other URL to the real curl.
out= url=
while [ $# -gt 0 ]; do
  case "$1" in
    -o) out="$2"; shift 2 ;;
    -*) shift ;;
    *) url="$1"; shift ;;
  esac
done
if [[ "$url" == */kind-darwin-arm64 ]]; then printf 'not a binary\n' >"$out"
else exec "$REAL_CURL" -fsSL -o "$out" "$url"; fi
STUB
chmod +x "$TMP/badcurl/curl"
if out="$(PATH="$TMP/badcurl:$TMP/stub:$PATH" "$TMP/corrupt/scripts/tools.sh" 2>&1)"; then
  fail "a corrupted kind download was installed"
fi
grep -q 'checksum mismatch for' <<<"$out" || fail "a corrupted download failed without a checksum error: $out"

echo "tools check passed"
