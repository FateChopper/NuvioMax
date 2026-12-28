#!/usr/bin/env bash
# Check the signed APK that will actually be sent to a phone.
set -euo pipefail

fail() { printf '%s\n' "$1" >&2; exit 1; }
[[ $# == 2 && -f $2 ]] || fail 'Usage: bash tools/check-phone-apk.sh preview|release path/to/app.apk'
case $1 in
    preview) package=com.nuviomax.mobile.debug ;;
    release) package=com.nuviomax.mobile ;;
    *) fail 'Select preview or release.' ;;
esac
apk=$2
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [[ -n $sdk ]]; then
    PATH="$sdk/build-tools/36.0.0:$PATH"
fi
for tool in aapt2 apksigner zipalign; do
    command -v "$tool" >/dev/null || fail "Missing $tool. Set ANDROID_HOME or add SDK Build Tools to PATH."
done

manifest=$(aapt2 dump xmltree "$apk" --file AndroidManifest.xml)
# The Gradle plugin can set testOnly during packaging, even when no source manifest sets it.
if grep -E 'android:testOnly(\(|=)' <<<"$manifest" | grep -qvE '=false[[:space:]]*$'; then
    fail 'This APK is testOnly. Rebuild without IDE-injected options before sharing.'
fi
badging=$(aapt2 dump badging "$apk")
[[ $badging == "package: name='$package' "* ]] || fail "Expected package $package."
grep -q '^launchable-activity:' <<<"$badging" || fail 'No launcher activity.'
grep -q "^native-code: .*'arm64-v8a'" <<<"$badging" || fail 'Missing ARM64 native libraries.'
apksigner verify "$apk"
zipalign -c -P 16 4 "$apk"
printf 'Passed package, launcher, testOnly, ARM64, signature and alignment checks for %s\n' "$apk"
