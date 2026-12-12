#!/usr/bin/env bash
# Downloads pinned CLI tools into .tools/bin, verifying checksums. Idempotent.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BIN="$ROOT/.tools/bin"
STAMPS="$ROOT/.tools/stamps"
# shellcheck source=tools.versions
source "$ROOT/scripts/tools.versions"
mkdir -p "$BIN" "$STAMPS"

case "$(uname -s)-$(uname -m)" in
  Linux-x86_64)  OS=linux;  ARCH=amd64; TILT_PLAT=linux.x86_64 ;;
  Darwin-arm64)  OS=darwin; ARCH=arm64; TILT_PLAT=mac.arm64 ;;
  *) echo "unsupported platform: $(uname -s)-$(uname -m)" >&2; exit 1 ;;
esac

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

fetch() { curl -fsSL --retry 3 -o "$2" "$1"; }

# verify <file> <expected-sha256>
verify() {
  local actual
  actual="$(sha256sum "$1" 2>/dev/null || shasum -a 256 "$1")"
  [[ "${actual%% *}" == "$2" ]] || { echo "checksum mismatch for $1" >&2; exit 1; }
}

# first field of a checksum file; $2 selects the line by filename when it lists several
sum_of() { grep -F "$2" "$1" | head -1 | awk '{print $1}'; }

# needs <tool> <version>: true when the pinned version is not installed yet
needs() { [[ ! -x "$BIN/$1" || ! -f "$STAMPS/$1-$2" ]]; }
done_() { rm -f "$STAMPS/$1"-*; touch "$STAMPS/$1-$2"; echo "installed $1 $2"; }

install_kind() {
  needs kind "$KIND_VERSION" || { echo "kind $KIND_VERSION up to date"; return; }
  local base="https://github.com/kubernetes-sigs/kind/releases/download/v$KIND_VERSION"
  fetch "$base/kind-$OS-$ARCH" "$TMP/kind"
  fetch "$base/kind-$OS-$ARCH.sha256sum" "$TMP/kind.sum"
  verify "$TMP/kind" "$(awk '{print $1}' "$TMP/kind.sum")"
  install -m 0755 "$TMP/kind" "$BIN/kind"; done_ kind "$KIND_VERSION"
}

install_kubectl() {
  needs kubectl "$KUBECTL_VERSION" || { echo "kubectl $KUBECTL_VERSION up to date"; return; }
  local base="https://dl.k8s.io/release/v$KUBECTL_VERSION/bin/$OS/$ARCH/kubectl"
  fetch "$base" "$TMP/kubectl"
  fetch "$base.sha256" "$TMP/kubectl.sum"
  verify "$TMP/kubectl" "$(awk '{print $1}' "$TMP/kubectl.sum")"
  install -m 0755 "$TMP/kubectl" "$BIN/kubectl"; done_ kubectl "$KUBECTL_VERSION"
}

install_helm() {
  needs helm "$HELM_VERSION" || { echo "helm $HELM_VERSION up to date"; return; }
  local f="helm-v$HELM_VERSION-$OS-$ARCH.tar.gz"
  fetch "https://get.helm.sh/$f" "$TMP/$f"
  fetch "https://get.helm.sh/$f.sha256sum" "$TMP/helm.sum"
  verify "$TMP/$f" "$(awk '{print $1}' "$TMP/helm.sum")"
  tar -xzf "$TMP/$f" -C "$TMP" "$OS-$ARCH/helm"
  install -m 0755 "$TMP/$OS-$ARCH/helm" "$BIN/helm"; done_ helm "$HELM_VERSION"
}

install_tilt() {
  needs tilt "$TILT_VERSION" || { echo "tilt $TILT_VERSION up to date"; return; }
  local base="https://github.com/tilt-dev/tilt/releases/download/v$TILT_VERSION"
  local f="tilt.$TILT_VERSION.$TILT_PLAT.tar.gz"
  fetch "$base/$f" "$TMP/$f"
  fetch "$base/checksums.txt" "$TMP/tilt.sum"
  verify "$TMP/$f" "$(sum_of "$TMP/tilt.sum" "$f")"
  tar -xzf "$TMP/$f" -C "$TMP" tilt
  install -m 0755 "$TMP/tilt" "$BIN/tilt"; done_ tilt "$TILT_VERSION"
}

install_kubeconform() {
  needs kubeconform "$KUBECONFORM_VERSION" || { echo "kubeconform $KUBECONFORM_VERSION up to date"; return; }
  local base="https://github.com/yannh/kubeconform/releases/download/v$KUBECONFORM_VERSION"
  local f="kubeconform-$OS-$ARCH.tar.gz"
  fetch "$base/$f" "$TMP/$f"
  fetch "$base/CHECKSUMS" "$TMP/kc.sum"
  verify "$TMP/$f" "$(sum_of "$TMP/kc.sum" "$f")"
  tar -xzf "$TMP/$f" -C "$TMP" kubeconform
  install -m 0755 "$TMP/kubeconform" "$BIN/kubeconform"; done_ kubeconform "$KUBECONFORM_VERSION"
}

install_kind
install_kubectl
install_helm
install_tilt
install_kubeconform
