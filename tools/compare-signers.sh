#!/usr/bin/env bash
# Compare certificates, never package bytes.
set -euo pipefail
fingerprint() {
  "$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --print-certs "$1" |
    awk '/^Signer #[0-9]+ certificate SHA-256 digest:/ {print $NF}' | sort
}
a=$(fingerprint "$1")
b=$(fingerprint "$2")
[[ -n "$a" && "$a" == "$b" ]] || { echo "APK certificates differ" >&2; exit 1; }
printf 'Same signer %s\n' "$a"
