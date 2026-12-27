#!/usr/bin/env bash
# The build never needs a password. Run only on a trusted host, after Gradle exits.
set -euo pipefail
umask 077
: "${RELAY_KEYSTORE_B64:?Missing signing file}"
: "${RELAY_KEYSTORE_PASSWORD:?Missing store password}"
signer="$ANDROID_HOME/build-tools/35.0.0/apksigner"
work=$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/relay-sign.XXXXXXXX")
trap 'rm -f "$work/key.p12" "$work/signed.apk" "$work/signed.apk.idsig"; rmdir "$work"' EXIT
printf '%s' "$RELAY_KEYSTORE_B64" | base64 --decode > "$work/key.p12"
unset RELAY_KEYSTORE_B64
export RELAY_KEY_PASSWORD="${RELAY_KEY_PASSWORD:-$RELAY_KEYSTORE_PASSWORD}"
"$signer" sign --ks "$work/key.p12" --ks-key-alias "${RELAY_KEY_ALIAS:-relay}" \
    --ks-pass env:RELAY_KEYSTORE_PASSWORD --key-pass env:RELAY_KEY_PASSWORD \
    --v4-signing-enabled false --out "$work/signed.apk" "$1"
unset RELAY_KEYSTORE_PASSWORD RELAY_KEY_PASSWORD
cert=$("$signer" verify --print-certs "$work/signed.apk" | awk '/^Signer #1 certificate SHA-256 digest:/ {print $NF}')
[[ "$cert" =~ ^[a-f0-9]{64}$ ]]
if [[ -n "${RELAY_CERT_SHA256:-}" && "$cert" != "$RELAY_CERT_SHA256" ]]; then
    echo "Unexpected signing certificate" >&2
    exit 1
fi
printf 'Signing certificate SHA-256 %s\n' "$cert"
mv "$work/signed.apk" "$2"
