#!/usr/bin/env bash
# Re-signs a release APK with Nova's current (old) key AND a new key, joined by a signing lineage
# (APK Signature Scheme v3/v3.1 key rotation). Phones that have the old-key Nova installed accept the
# rotated APK as a normal update and keep all their data.
#
# Used by .github/workflows/build.yml only when the repository variable NOVA_KEY_ROTATION is "on",
# and by hand for emulator tests (docs/KEY-ROTATION.md). It never creates keys and never prints secrets:
# passwords are read by apksigner straight from the environment variables named below.
#
# Usage: scripts/sign_rotated.sh <in.apk> <out.apk>
#
# Environment (all required):
#   OLD_KEYSTORE   OLD_KEY_ALIAS  OLD_STORE_PASSWORD  OLD_KEY_PASSWORD    current key (the one phones have now)
#   NEW_KEYSTORE   NEW_KEY_ALIAS  NEW_STORE_PASSWORD  NEW_KEY_PASSWORD    the key to rotate to
#   SIGNING_LINEAGE                                                       lineage file from `apksigner rotate`
# Optional:
#   ROTATION_MIN_SDK   lowest Android API that uses the new key (default: apksigner's default, 33 = Android 13).
#                      Older Android versions keep verifying with the old key, which is still valid for them.
#   APKSIGNER          path to apksigner (default: newest build-tools under ANDROID_HOME / ANDROID_SDK_ROOT)
set -euo pipefail

in=${1:?usage: sign_rotated.sh <in.apk> <out.apk>}
out=${2:?usage: sign_rotated.sh <in.apk> <out.apk>}

for v in OLD_KEYSTORE OLD_KEY_ALIAS OLD_STORE_PASSWORD OLD_KEY_PASSWORD \
         NEW_KEYSTORE NEW_KEY_ALIAS NEW_STORE_PASSWORD NEW_KEY_PASSWORD SIGNING_LINEAGE; do
  if [ -z "${!v:-}" ]; then echo "sign_rotated: $v is not set" >&2; exit 2; fi
done
for f in "$in" "$OLD_KEYSTORE" "$NEW_KEYSTORE" "$SIGNING_LINEAGE"; do
  if [ ! -f "$f" ]; then echo "sign_rotated: missing file $f" >&2; exit 2; fi
done

if [ -z "${APKSIGNER:-}" ]; then
  sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
  bt=$(ls -d "$sdk"/build-tools/*/ 2>/dev/null | sort -V | tail -1)
  APKSIGNER="${bt}apksigner"
fi
if [ ! -x "$APKSIGNER" ]; then echo "sign_rotated: apksigner not found ($APKSIGNER)" >&2; exit 2; fi

min=()
if [ -n "${ROTATION_MIN_SDK:-}" ]; then min=(--rotation-min-sdk-version "$ROTATION_MIN_SDK"); fi

tmp="$out.tmp"
"$APKSIGNER" sign \
  --ks "$OLD_KEYSTORE" --ks-key-alias "$OLD_KEY_ALIAS" --ks-pass env:OLD_STORE_PASSWORD --key-pass env:OLD_KEY_PASSWORD \
  --next-signer \
  --ks "$NEW_KEYSTORE" --ks-key-alias "$NEW_KEY_ALIAS" --ks-pass env:NEW_STORE_PASSWORD --key-pass env:NEW_KEY_PASSWORD \
  --lineage "$SIGNING_LINEAGE" \
  "${min[@]}" \
  --out "$tmp" "$in"

# Refuse to hand over an APK that doesn't verify or whose lineage doesn't hold both keys.
"$APKSIGNER" verify --verbose "$tmp" > "$out.verify.txt"
grep -q "Verified using v3 scheme (APK Signature Scheme v3): true" "$out.verify.txt" \
  || { echo "sign_rotated: v3 signature missing" >&2; cat "$out.verify.txt" >&2; exit 1; }
signers=$("$APKSIGNER" lineage --in "$tmp" --print-certs | grep -c "SHA-256 digest" || true)
if [ "$signers" -lt 2 ]; then echo "sign_rotated: lineage in the APK has $signers signer(s), expected 2 or more" >&2; exit 1; fi

mv "$tmp" "$out"
rm -f "$tmp.idsig" "$out.verify.txt"
echo "sign_rotated: $out signed with the rotated key ($signers signers in the lineage)."
