#!/usr/bin/env bash
# Refuses an APK that phones which already have the rotated Nova would reject (or that would quietly go back to the
# old key alone). Runs in build.yml before publishing.
#
# The check is armed by a committed file, .github/signing/rotation-required, added by the owner AFTER the first
# rotated release is out (docs/KEY-ROTATION.md). Before that file exists this script does nothing (exit 0), so
# releases before the migration are unchanged. A file in git, unlike a repository variable, can't be switched off
# without a reviewed commit.
#
# File format (no secrets: certificate fingerprints are public):
#   new_cert_sha256=<64 hex>
#   rotation_min_sdk=33            # 28 or 33, the value the rotated releases use
#
# Usage: scripts/check_signing_continuity.sh <apk> [marker-file]
set -euo pipefail
apk=${1:?usage: check_signing_continuity.sh <apk> [marker-file]}
marker=${2:-.github/signing/rotation-required}
MAX_API=37

if [ ! -f "$marker" ]; then
  echo "signing continuity: $marker not present (before migration): nothing to check."
  exit 0
fi
val() { awk -F= -v k="$1" '$1 == k { print $2 }' "$marker" | tr -d ': \r' | tr 'A-F' 'a-f'; }
NEW_FP=$(val new_cert_sha256); ROT=$(val rotation_min_sdk)
[[ "$NEW_FP" =~ ^[0-9a-f]{64}$ ]] || { echo "signing continuity: bad new_cert_sha256 in $marker" >&2; exit 2; }
case "$ROT" in 28|33) ;; *) echo "signing continuity: rotation_min_sdk in $marker must be 28 or 33" >&2; exit 2 ;; esac

if [ -z "${APKSIGNER:-}" ]; then
  sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
  APKSIGNER="$(ls -d "$sdk"/build-tools/*/ 2>/dev/null | sort -V | tail -1)apksigner"
  [ -e "$APKSIGNER" ] || [ ! -f "$APKSIGNER.bat" ] || APKSIGNER="$APKSIGNER.bat"   # Windows Git Bash
fi
[ -x "$APKSIGNER" ] || { [[ "$APKSIGNER" == *.bat ]] && [ -f "$APKSIGNER" ]; } || { echo "signing continuity: apksigner not found" >&2; exit 2; }

"$APKSIGNER" verify "$apk" >/dev/null 2>&1 || { echo "signing continuity: $apk does not verify" >&2; exit 1; }
for api in $(seq "$ROT" "$MAX_API"); do
  o=$("$APKSIGNER" verify --print-certs --min-sdk-version "$api" --max-sdk-version "$api" "$apk" 2>/dev/null)
  got=""
  for scheme in "V3.1 Signer" "V3.0 Signer" "V2 Signer"; do
    while IFS= read -r line; do
      if [[ "$line" =~ minSdkVersion=([0-9]+),\ maxSdkVersion=([0-9]+) ]]; then
        { [ "$api" -ge "${BASH_REMATCH[1]}" ] && [ "$api" -le "${BASH_REMATCH[2]}" ]; } || continue
      fi
      got=${line##* }; break 2
    done < <(printf '%s\n' "$o" | grep "^$scheme.*certificate SHA-256 digest:" || true)
  done
  if [ "$got" != "$NEW_FP" ]; then
    echo "signing continuity: API $api would see ${got:0:12}…, not the rotated key. Rotated phones would refuse this update." >&2
    echo "Is NOVA_KEY_ROTATION still 'on' with the same key and lineage?" >&2
    exit 1
  fi
done
echo "signing continuity: OK (API $ROT-$MAX_API signed with the rotated key)."
