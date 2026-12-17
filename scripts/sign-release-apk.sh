#!/usr/bin/env bash
set -euo pipefail

tag=${1:?Release tag required}
out=${2:?Output directory required}
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Android SDK root not configured}}
tools="$sdk/build-tools/35.0.0"
source_apk=app/build/outputs/apk/release/app-release-unsigned.apk
: "${WRISTSPAN_RELEASE_KEYSTORE:?Release keystore is not configured}"
: "${WRISTSPAN_RELEASE_PASSWORD:?Release password is not configured}"
: "${WRISTSPAN_RELEASE_CERT_SHA256:?Pinned certificate fingerprint is not configured}"

umask 077
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
printf '%s' "$WRISTSPAN_RELEASE_KEYSTORE" | openssl base64 -A -d > "$tmp/signing.p12"
unset WRISTSPAN_RELEASE_KEYSTORE

package="$("$tools/aapt" dump badging "$source_apk" | sed -n '/^package: /p')"
if [[ "$package" != *"name='dev.watchvoice.wristspan.release'"* || "$package" != *"versionName='${tag#v}'"* ]]; then
  echo 'APK ID or versionName does not match the public release configuration and tag.' >&2
  exit 1
fi

mkdir -p "$out"
"$tools/zipalign" -P 16 -f 4 "$source_apk" "$tmp/aligned.apk"
"$tools/apksigner" sign --ks "$tmp/signing.p12" --ks-type PKCS12 \
  --ks-key-alias wristspan-release --ks-pass env:WRISTSPAN_RELEASE_PASSWORD \
  --key-pass env:WRISTSPAN_RELEASE_PASSWORD --out "$tmp/WristSpan.apk" "$tmp/aligned.apk"
"$tools/zipalign" -c -P 16 4 "$tmp/WristSpan.apk"
certificate="$("$tools/apksigner" verify --print-certs "$tmp/WristSpan.apk" |
  sed -n 's/^Signer #1 certificate SHA-256 digest: //p')"
if [[ "$certificate" != "$WRISTSPAN_RELEASE_CERT_SHA256" ]]; then
  echo 'APK signing certificate does not match the pinned public release key.' >&2
  exit 1
fi
cp "$tmp/WristSpan.apk" "$out/WristSpan.apk"
(cd "$out" && shasum -a 256 WristSpan.apk > WristSpan.apk.sha256)
