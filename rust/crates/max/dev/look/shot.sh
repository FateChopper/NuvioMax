# shot.sh THEME TAG "tv keys" "pc keys" [pcsize]
export BIN=/tmp/nm-api W=9 DATA="$(cat ${PROG:-$(dirname "$0")/started-ten.json})" ; J="{\"theme\":\"$1\"${EXTRA:-}}"
(bash $(dirname "$0")/one.sh 31 $2p$RANDOM ${5:-1440x900} "$J" "=4 @$2a $4 =4 @$2b" &
bash $(dirname "$0")/one.sh 32 $2t$RANDOM 1920x1080 "$J" "=4 @$2c $3 =4 @$2d" --tv & wait) >/dev/null 2>&1
python3 - $2 <<'P'
import sys
from PIL import Image
c=Image.new('RGB',(2000,1250)); t=sys.argv[1]
for k,a in enumerate((t+'c',t+'d',t+'a',t+'b')):
    i=Image.open(f'/tmp/s-{a}.png').convert('RGB'); i.thumbnail((990,620)); c.paste(i,((k%2)*1000,(k//2)*575))
c.save('/tmp/cmp.png')
P
