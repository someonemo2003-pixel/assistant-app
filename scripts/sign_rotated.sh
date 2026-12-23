#!/usr/bin/env bash
# Re-signs a release APK with Nova's current (old) key AND a new key, joined by a signing lineage
# (APK Signature Scheme v3/v3.1 key rotation). Phones that have the old-key Nova installed accept the
# rotated APK as a normal update and keep all their data.
#
# Used by .github/workflows/build.yml only when the repository variable NOVA_KEY_ROTATION is "on",
# and by hand for emulator tests (docs/KEY-ROTATION.md). It never creates keys and never prints secrets:
# passwords are read by apksigner/keytool straight from the environment variables named below.
#
# FAIL-CLOSED: it exits non-zero, and leaves no output APK, unless ALL of these hold:
#   1. both keystores hold exactly the certificates named by EXPECTED_OLD_CERT_SHA256 / EXPECTED_NEW_CERT_SHA256;
#   2. the lineage file ends with OLD -> NEW, in that order, and the OLD entry keeps the installed-data capability
#      and does NOT have the rollback capability;
#   3. ROTATION_MIN_SDK is unset (= 33) or one of the tested values 28 / 33;
#   4. the signed APK verifies, embeds the same lineage, and for every Android API level from its own minSdk to 37 the
#      signer Android would pick is OLD below ROTATION_MIN_SDK and NEW from it on.
#
# Usage: scripts/sign_rotated.sh <in.apk> <out.apk>
#
# Environment (all required):
#   OLD_KEYSTORE   OLD_KEY_ALIAS  OLD_STORE_PASSWORD  OLD_KEY_PASSWORD    current key (the one phones have now)
#   NEW_KEYSTORE   NEW_KEY_ALIAS  NEW_STORE_PASSWORD  NEW_KEY_PASSWORD    the key to rotate to
#   SIGNING_LINEAGE                                                       lineage file from `apksigner rotate`
#   EXPECTED_OLD_CERT_SHA256  EXPECTED_NEW_CERT_SHA256                    certificate SHA-256 fingerprints (public;
#                                                                         hex, colons and case ignored)
# Optional:
#   ROTATION_MIN_SDK   28 or 33 (default 33 = Android 13). From this API level on, Android uses the new key.
#   APKSIGNER, AAPT2, KEYTOOL paths (default: newest build-tools under ANDROID_HOME / ANDROID_SDK_ROOT, apksigner or, on
#   Windows Git Bash, apksigner.bat; aapt2 beside it; keytool on PATH)
set -euo pipefail

MAX_API=37   # newest API this was checked against (compileSdk)

die() { echo "sign_rotated: $*" >&2; exit 1; }
usage() { echo "sign_rotated: $*" >&2; exit 2; }

in=${1:-}; out=${2:-}
[ -n "$in" ] && [ -n "$out" ] || usage "usage: sign_rotated.sh <in.apk> <out.apk>"

for v in OLD_KEYSTORE OLD_KEY_ALIAS OLD_STORE_PASSWORD OLD_KEY_PASSWORD \
         NEW_KEYSTORE NEW_KEY_ALIAS NEW_STORE_PASSWORD NEW_KEY_PASSWORD SIGNING_LINEAGE \
         EXPECTED_OLD_CERT_SHA256 EXPECTED_NEW_CERT_SHA256; do
  [ -n "${!v:-}" ] || usage "$v is not set"
done
for f in "$in" "$OLD_KEYSTORE" "$NEW_KEYSTORE" "$SIGNING_LINEAGE"; do
  [ -f "$f" ] || usage "missing file $f"
done

norm() { printf '%s' "$1" | tr -d ': \n' | tr 'A-F' 'a-f'; }
OLD_FP=$(norm "$EXPECTED_OLD_CERT_SHA256"); NEW_FP=$(norm "$EXPECTED_NEW_CERT_SHA256")
[[ "$OLD_FP" =~ ^[0-9a-f]{64}$ ]] || usage "EXPECTED_OLD_CERT_SHA256 is not a SHA-256 fingerprint"
[[ "$NEW_FP" =~ ^[0-9a-f]{64}$ ]] || usage "EXPECTED_NEW_CERT_SHA256 is not a SHA-256 fingerprint"
[ "$OLD_FP" != "$NEW_FP" ] || usage "old and new fingerprints are the same"

ROT=${ROTATION_MIN_SDK:-33}
case "$ROT" in 28|33) ;; *) usage "ROTATION_MIN_SDK must be 28 or 33 (got '$ROT')" ;; esac

if [ -z "${APKSIGNER:-}" ]; then
  sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
  bt=$(ls -d "$sdk"/build-tools/*/ 2>/dev/null | sort -V | tail -1)
  APKSIGNER="${bt}apksigner"
  # Windows (Git Bash): build-tools ship apksigner.bat, not an executable named apksigner.
  [ -e "$APKSIGNER" ] || [ ! -f "$APKSIGNER.bat" ] || APKSIGNER="$APKSIGNER.bat"
fi
# A .bat is runnable from Git Bash even when test -x says no.
[ -x "$APKSIGNER" ] || { [[ "$APKSIGNER" == *.bat ]] && [ -f "$APKSIGNER" ]; } || usage "apksigner not found ($APKSIGNER)"
KEYTOOL=${KEYTOOL:-keytool}
command -v "$KEYTOOL" >/dev/null || usage "keytool not found"
AAPT2=${AAPT2:-$(dirname "$APKSIGNER")/aapt2}
command -v "$AAPT2" >/dev/null || usage "aapt2 not found ($AAPT2)"

# The lowest Android this APK installs on. Below it apksigner writes no signature, so there is nothing to check.
MIN_API=$("$AAPT2" dump badging "$in" 2>/dev/null | sed -nE "s/^(minSdkVersion|sdkVersion):'([0-9]+)'.*/\2/p" | head -1) || true
[[ "$MIN_API" =~ ^[0-9]+$ ]] && [ "$MIN_API" -le "$MAX_API" ] || die "can't read the APK's minSdk (got '${MIN_API:-nothing}')"

# Temporary files are removed on every exit, success or failure. $out is only written by the final mv.
tmp="$out.tmp.$$"
cleanup() { rm -f "$tmp" "$tmp.idsig"; }
trap cleanup EXIT

# --- 1. the keystores hold the expected certificates -------------------------------------------------------------
ks_fp() {  # keystore alias passwordVar
  "$KEYTOOL" -list -v -keystore "$1" -alias "$2" -storepass:env "$3" 2>/dev/null \
    | awk '/SHA256:/ { sub(/.*SHA256:[ \t]*/, ""); print; exit }' | tr -d ': ' | tr 'A-F' 'a-f'
}
got=$(ks_fp "$OLD_KEYSTORE" "$OLD_KEY_ALIAS" OLD_STORE_PASSWORD)
[ "$got" = "$OLD_FP" ] || die "old keystore certificate is not the expected one (got ${got:-nothing})"
got=$(ks_fp "$NEW_KEYSTORE" "$NEW_KEY_ALIAS" NEW_STORE_PASSWORD)
[ "$got" = "$NEW_FP" ] || die "new keystore certificate is not the expected one (got ${got:-nothing})"

# --- 2. lineage identity, order and capabilities ------------------------------------------------------------------
# Prints one line per signer: "<sha256> <installed-data true|false> <rollback true|false>"
lineage_table() {
  "$APKSIGNER" lineage --in "$1" --print-certs 2>/dev/null | awk '
    /^Signer #[0-9]+ in lineage certificate SHA-256 digest:/ { if (d != "") print d, inst, rb; d = $NF; inst = "?"; rb = "?" }
    /^Has installed data capability/ { inst = $NF }
    /^Has rollback capability/ { rb = $NF }
    END { if (d != "") print d, inst, rb }'
}
check_lineage() {  # source label
  local t n last prev
  t=$(lineage_table "$1")
  n=$(printf '%s\n' "$t" | grep -c . || true)
  [ "$n" -ge 2 ] || die "$2: lineage has $n signer(s), expected at least 2"
  last=$(printf '%s\n' "$t" | tail -1); prev=$(printf '%s\n' "$t" | tail -2 | head -1)
  [ "${last%% *}" = "$NEW_FP" ] || die "$2: last signer in the lineage is not the expected NEW certificate"
  [ "${prev%% *}" = "$OLD_FP" ] || die "$2: signer before NEW in the lineage is not the expected OLD certificate"
  [ "$(echo "$prev" | awk '{print $2}')" = "true" ] || die "$2: OLD signer lacks the installed-data capability (updates would lose data)"
  [ "$(echo "$prev" | awk '{print $3}')" = "false" ] || die "$2: OLD signer has the rollback capability (old-key-only updates would be accepted)"
  printf '%s\n' "$t"
}
lineage_in=$(check_lineage "$SIGNING_LINEAGE" "lineage file")

# --- sign ----------------------------------------------------------------------------------------------------------
min=(); [ "$ROT" = 33 ] || min=(--rotation-min-sdk-version "$ROT")
"$APKSIGNER" sign \
  --ks "$OLD_KEYSTORE" --ks-key-alias "$OLD_KEY_ALIAS" --ks-pass env:OLD_STORE_PASSWORD --key-pass env:OLD_KEY_PASSWORD \
  --next-signer \
  --ks "$NEW_KEYSTORE" --ks-key-alias "$NEW_KEY_ALIAS" --ks-pass env:NEW_STORE_PASSWORD --key-pass env:NEW_KEY_PASSWORD \
  --lineage "$SIGNING_LINEAGE" \
  "${min[@]}" \
  --out "$tmp" "$in" || die "apksigner sign failed"

# --- 4. verify the result ------------------------------------------------------------------------------------------
"$APKSIGNER" verify "$tmp" >/dev/null 2>&1 || die "signed APK does not verify"
lineage_apk=$(check_lineage "$tmp" "signed APK")
[ "$lineage_apk" = "$lineage_in" ] || die "lineage inside the APK differs from the lineage file"

# The signer Android picks on one API level: a V3.1 block whose range covers it, else V3.0, else V2.
signer_for_api() {  # apk api
  local o line lo hi scheme
  o=$("$APKSIGNER" verify --print-certs --min-sdk-version "$2" --max-sdk-version "$2" "$1" 2>/dev/null) || return 1
  for scheme in "V3.1 Signer" "V3.0 Signer" "V2 Signer"; do
    while IFS= read -r line; do
      if [[ "$line" =~ minSdkVersion=([0-9]+),\ maxSdkVersion=([0-9]+) ]]; then
        lo=${BASH_REMATCH[1]}; hi=${BASH_REMATCH[2]}
        { [ "$2" -ge "$lo" ] && [ "$2" -le "$hi" ]; } || continue
      fi
      echo "${line##* }"; return 0
    done < <(printf '%s\n' "$o" | grep "^$scheme.*certificate SHA-256 digest:" || true)
  done
  return 1
}
for api in $(seq "$MIN_API" "$MAX_API"); do
  want=$OLD_FP; [ "$api" -ge "$ROT" ] && want=$NEW_FP
  got=$(signer_for_api "$tmp" "$api") || die "API $api: no signer found"
  [ "$got" = "$want" ] || die "API $api: Android would use the wrong certificate ($([ "$got" = "$OLD_FP" ] && echo OLD || echo "${got:0:12}…"))"
done

mv "$tmp" "$out"
echo "sign_rotated: $out OK (lineage OLD->NEW, rollback off; minSdk $MIN_API, new key from API $ROT to $MAX_API)."
