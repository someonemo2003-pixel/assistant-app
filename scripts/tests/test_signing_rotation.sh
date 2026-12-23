#!/usr/bin/env bash
# Positive and negative tests for scripts/sign_rotated.sh and scripts/check_signing_continuity.sh.
# Uses DISPOSABLE keys made in a temporary folder (deleted at the end) and a tiny generated APK. Never real keys.
# Needs ANDROID_HOME (build-tools with apksigner and aapt2, platforms/android-*) and keytool.
#
#   bash scripts/tests/test_signing_rotation.sh
set -uo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
SIGN="$here/sign_rotated.sh"; CONT="$here/check_signing_continuity.sh"
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?set ANDROID_HOME}}
bt=$(ls -d "$sdk"/build-tools/*/ | sort -V | tail -1)
AS="${bt}apksigner"; [ -e "$AS" ] || AS="$AS.bat"   # Windows Git Bash
A2="${bt}aapt2"
jar=$(ls -d "$sdk"/platforms/android-*/android.jar | sort -V | tail -1)
export APKSIGNER="$AS"

T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
cd "$T"
pass=0; fail=0
ok()  { echo "PASS  $1"; pass=$((pass+1)); }
bad() { echo "FAIL  $1"; fail=$((fail+1)); }
expect() {  # name expected-exit command...
  local name=$1 want=$2; shift 2
  "$@" > out.txt 2>&1; local got=$?
  if [ "$got" = "$want" ]; then ok "$name$([ "$want" != 0 ] && echo " -> $(grep -v "Picked up" out.txt | tail -1)")"; else bad "$name (exit $got, wanted $want): $(tail -2 out.txt | tr '\n' ' ')"; fi
}

# --- disposable material ---
export TPASS=disposable-$RANDOM$RANDOM
mk() { keytool -genkeypair -keystore "$1.jks" -alias "$1" -keyalg RSA -keysize 2048 -validity 365 \
         -storepass:env TPASS -keypass:env TPASS -dname "CN=$1 disposable test" >/dev/null 2>&1; }
fp() { keytool -list -v -keystore "$1.jks" -alias "$1" -storepass:env TPASS 2>/dev/null | awk '/SHA256:/{print $2; exit}'; }
mk old; mk new; mk other
rot() { "$AS" rotate --out "$1" --old-signer --ks "$2.jks" --ks-key-alias "$2" --ks-pass env:TPASS ${4:-} \
          --new-signer --ks "$3.jks" --ks-key-alias "$3" --ks-pass env:TPASS >/dev/null 2>&1; }
rot lineage.bin old new
rot reversed.bin new old
rot rollback.bin old new "--set-rollback true"
rot nodata.bin old new "--set-installed-data false"
cat > AndroidManifest.xml <<'X'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="test.rotation" android:versionCode="1">
  <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="35"/><application/></manifest>
X
"$A2" link -o unsigned.apk -I "$jar" --manifest AndroidManifest.xml
"$AS" sign --ks old.jks --ks-key-alias old --ks-pass env:TPASS --out old-only.apk unsigned.apk >/dev/null 2>&1
sed 's/minSdkVersion="26"/minSdkVersion="33"/' AndroidManifest.xml > m33.xml
"$A2" link -o unsigned33.apk -I "$jar" --manifest m33.xml
"$AS" sign --ks old.jks --ks-key-alias old --ks-pass env:TPASS --out old-only33.apk unsigned33.apk >/dev/null 2>&1

export OLD_KEYSTORE=old.jks OLD_KEY_ALIAS=old OLD_STORE_PASSWORD=$TPASS OLD_KEY_PASSWORD=$TPASS
export NEW_KEYSTORE=new.jks NEW_KEY_ALIAS=new NEW_STORE_PASSWORD=$TPASS NEW_KEY_PASSWORD=$TPASS
export SIGNING_LINEAGE=lineage.bin EXPECTED_OLD_CERT_SHA256=$(fp old) EXPECTED_NEW_CERT_SHA256=$(fp new)
unset ROTATION_MIN_SDK

# --- positive ---
expect "default (API 33+) rotation signs and verifies" 0 bash "$SIGN" old-only.apk r33.apk
expect "API 28+ rotation signs and verifies"          0 env ROTATION_MIN_SDK=28 bash "$SIGN" old-only.apk r28.apk
expect "fingerprints accept lowercase without colons" 0 env EXPECTED_OLD_CERT_SHA256="$(fp old | tr -d : | tr A-F a-f)" bash "$SIGN" old-only.apk r33b.apk

expect "an app for Android 13+ only signs and verifies" 0 bash "$SIGN" old-only33.apk m33.apk

# --- negative: inputs ---
expect "a file that isn't an APK"          1 bash "$SIGN" AndroidManifest.xml x.apk
expect "missing variable"                  2 env -u EXPECTED_NEW_CERT_SHA256 bash "$SIGN" old-only.apk x.apk
expect "malformed fingerprint"             2 env EXPECTED_OLD_CERT_SHA256=abc bash "$SIGN" old-only.apk x.apk
expect "same old and new fingerprint"      2 env EXPECTED_NEW_CERT_SHA256="$(fp old)" bash "$SIGN" old-only.apk x.apk
expect "rotation SDK not a number"         2 env ROTATION_MIN_SDK=abc bash "$SIGN" old-only.apk x.apk
expect "rotation SDK untested value (30)"  2 env ROTATION_MIN_SDK=30 bash "$SIGN" old-only.apk x.apk
expect "rotation SDK too low (24)"         2 env ROTATION_MIN_SDK=24 bash "$SIGN" old-only.apk x.apk
# --- negative: identity ---
expect "wrong expected OLD fingerprint"    1 env EXPECTED_OLD_CERT_SHA256="$(fp other)" bash "$SIGN" old-only.apk x.apk
expect "wrong expected NEW fingerprint"    1 env EXPECTED_NEW_CERT_SHA256="$(fp other)" bash "$SIGN" old-only.apk x.apk
expect "new keystore is a different key"   1 env NEW_KEYSTORE=other.jks NEW_KEY_ALIAS=other bash "$SIGN" old-only.apk x.apk
# --- negative: lineage ---
expect "lineage in reverse order"          1 env SIGNING_LINEAGE=reversed.bin bash "$SIGN" old-only.apk x.apk
expect "lineage gives OLD rollback"        1 env SIGNING_LINEAGE=rollback.bin bash "$SIGN" old-only.apk x.apk
expect "lineage drops installed data"      1 env SIGNING_LINEAGE=nodata.bin bash "$SIGN" old-only.apk x.apk
# --- cleanup on failure ---
if ls x.apk* >/dev/null 2>&1; then bad "no output or temp files left after failures ($(ls x.apk*))"; else ok "no output or temp files left after failures"; fi

# --- continuity guard ---
mkdir -p g; printf 'new_cert_sha256=%s\nrotation_min_sdk=33\n' "$(fp new)" > g/marker
printf 'new_cert_sha256=%s\nrotation_min_sdk=28\n' "$(fp new)" > g/marker28
expect "continuity: no marker, old-only APK allowed (before migration)" 0 bash "$CONT" old-only.apk g/none
expect "continuity: marker, rotated APK allowed"                        0 bash "$CONT" r33.apk g/marker
expect "continuity: marker, old-only APK refused"                       1 bash "$CONT" old-only.apk g/marker
expect "continuity: API 28 marker, API 33 rotation refused"             1 bash "$CONT" r33.apk g/marker28
expect "continuity: API 28 marker, API 28 rotation allowed"             0 bash "$CONT" r28.apk g/marker28
expect "continuity: Android 13+ app, rotated APK allowed"              0 bash "$CONT" m33.apk g/marker
expect "continuity: Android 13+ app, old-only APK refused"             1 bash "$CONT" old-only33.apk g/marker
printf 'new_cert_sha256=%s\nrotation_min_sdk=33\n' "$(fp other)" > g/othermarker
expect "continuity: rotated to an unexpected key refused"               1 bash "$CONT" r33.apk g/othermarker

echo "----"; echo "$pass passed, $fail failed"
[ "$fail" = 0 ]
