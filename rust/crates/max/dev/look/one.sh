#!/bin/bash
# one.sh DISP NAME SIZE SETTINGS-JSON "keys" [args] : own display and home, one picture per @ in keys
d=$1 n=$2 sz=$3 js=$4 keys=$5; shift 5
h=/tmp/one/$n; mkdir -p $h; python3 $(dirname "$0")/fresh.py $h "$js"

export PATH=/tmp/fakebin:$PATH DISPLAY=:$d LIBGL_ALWAYS_SOFTWARE=1 NUVIO_MAX_HOME=$h NO_PROXY='*' no_proxy='*'
Xvfb :$d -screen 0 ${sz}x24 +extension GLX >/dev/null 2>&1 & X=$!
sleep .7; xdotool mousemove 5 5
${BIN:-/home/user/nuviofold/rust/target/debug/nuvio-max} "$@" >/tmp/one/$n.log 2>&1 & A=$!
sleep 2; w=$(xdotool search --name "NUVIO MAX" | tail -1); xdotool windowmove $w 0 0 windowsize $w ${sz%x*} ${sz#*x}; sleep ${W:-7}; xdotool windowfocus $w
sed "s/DISPLAY=:9/DISPLAY=:$d/; s/-i :9/-i :$d/" $(dirname "$0")/keys.sh > /tmp/one/k$d.sh; chmod +x /tmp/one/k$d.sh
SZ=$sz /tmp/one/k$d.sh $keys
kill $A $X 2>/dev/null; wait $A $X 2>/dev/null
