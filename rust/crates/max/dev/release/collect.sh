# gh_out.sh RUN N NAMES... : GitHub's own files of a run into /tmp/outN, and the Android package signed with our key
set -e; run=$1 n=$2; shift 2; o=/tmp/out$n; mkdir -p $o; w=$(mktemp -d); cd $w
for a in "$@"; do
 id=$(gh api "repos/fatechopper/nuviofold/actions/runs/$run/artifacts?per_page=100" --jq ".artifacts[]|select(.name==\"NUVIO MAX for $a\")|.id" | head -1)
 gh api "repos/fatechopper/nuviofold/actions/artifacts/$id/zip" > "$a.zip"; mkdir "$a"; unzip -q "$a.zip" -d "$a"; rm "$a.zip"; find "$a" -type f | while read -r f; do echo "$(stat -c %s "$f") $f"; done
 [ "$a" = "Android TV" ] || find "$a" -type f -name 'NUVIO-MAX*' -exec cp {} $o/ \;
done
if [ -d "Android TV" ]; then
 apk=$(find "Android TV" -name '*.apk' | head -1); cp "$apk" big.apk; cp big.apk $o/../github-$n.apk
 zip -q -d big.apk 'lib/x86_64/*' 'META-INF/*.SF' 'META-INF/*.RSA' 'META-INF/MANIFEST.MF' || true
 unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS; BT=/opt/asdk/build-tools/35.0.0
 $BT/zipalign -z -f 4 big.apk small.apk
 $BT/apksigner sign --ks "$NUVIO_MAX_KEYSTORE" --ks-pass env:NUVIO_MAX_KEYSTORE_PASSWORD --ks-key-alias "$NUVIO_MAX_KEY_ALIAS" --key-pass env:NUVIO_MAX_KEYSTORE_PASSWORD --v1-signing-enabled false --v3-signing-enabled false small.apk
 $BT/apksigner verify --print-certs small.apk | grep SHA-256; $BT/aapt2 dump badging small.apk | head -1 | cut -c1-90
 python3 -I - big.apk small.apk /tmp/github-$n.apk <<'P'
import sys,zipfile,hashlib
z=[zipfile.ZipFile(p) for p in sys.argv[1:]]
h=[{i.filename:hashlib.sha256(a.read(i)).hexdigest() for i in a.infolist()} for a in z]
gone=set(h[2])-set(h[1]); print("same as GitHub's:",all(h[2].get(k)==v for k,v in h[1].items()),len(h[1]),"files; left out:",sorted(gone))
P
 cp small.apk $o/NUVIO-MAX-android-tv.apk
fi
echo "DIR $w"; ls -la $o
