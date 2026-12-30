import json,hashlib,os,sys
n=sys.argv[1]; o=f'/tmp/out{n}/'; v=f'1.0.0-beta.{n}'
def f(n):
    if not os.path.exists(o+n): return None
    b=open(o+n,'rb').read(); assert len(b)<104857600
    return {"file":f"downloads/tv-pc-{v}/{n}","size":len(b),"sha256":hashlib.sha256(b).hexdigest()}
notes=sys.argv[2]
assert len(notes)<=160
d={"schema":1,"version":"1.0.0","name":v,"notes":notes,"files":{"android-tv":f("NUVIO-MAX-android-tv.apk"),"windows":f("NUVIO-MAX-windows-setup.exe"),"linux":f("NUVIO-MAX-x86_64.AppImage"),"macos":f("NUVIO-MAX-macos.dmg")}}
d['files']={k:x for k,x in d['files'].items() if x}
print(list(d['files']))
json.dump(d,open(o+'apps.json','w'),indent=2)
