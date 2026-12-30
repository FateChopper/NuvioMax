#!/bin/bash
# "=N" sleeps; "@name" picture; m: move c: click r: right click w: wheel down n, W: wheel up n; t: type
export DISPLAY=:9
xy(){ xdotool mousemove ${1/,/ }; sleep .15; }
for k in "$@"; do case $k in =*) sleep ${k#=};; @*) ffmpeg -y -loglevel error -f x11grab -draw_mouse 0 -video_size ${SZ:-1440x810} -i :9 -frames:v 1 /tmp/s-${k#@}.png;; t:*) xdotool type --delay 40 "${k#t:}";;
v:*) (ffmpeg -y -loglevel error -f x11grab -draw_mouse 0 -framerate 30 -video_size ${SZ:-1440x810} -i :9 -t ${VT:-1.6} -c:v libx264 -preset ultrafast -crf 14 /tmp/v-${k#v:}.mp4 &) ; sleep .35;;
y:*) curl -s --noproxy "*" "http://127.0.0.1:7021/do?what=${k#y:}" >/dev/null;; x:*) curl -s --noproxy "*" "http://127.0.0.1:7020/sam?do=${k#x:}" >/dev/null;; m:*) xy ${k#m:};; z:*) xy ${k#z:}; xdotool click --repeat 2 --delay 90 1; sleep .1;; d:*) IFS=, read a b c e <<< ${k#d:}; xdotool mousemove $a $b mousedown 1; for i in 1 2 3 4 5 6 7 8 9 10 11 12; do xdotool mousemove $((a+(c-a)*i/12)) $((b+(e-b)*i/12)); sleep .012; done; xdotool mouseup 1;; h:*) xy ${k#h:}; xdotool mousedown 1; sleep .7; xdotool mouseup 1; sleep .2;; c:*) xy ${k#c:}; xdotool click 1; sleep .2;; r:*) xy ${k#r:}; xdotool click 3; sleep .3;; w:*) xdotool click --repeat ${k#w:} --delay 60 5;; W:*) xdotool click --repeat ${k#W:} --delay 60 4;;
*) xdotool key $k; sleep .12;; esac; done
