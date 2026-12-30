import json,urllib.request,os,sys,shutil
h=sys.argv[1]; settings=json.loads(sys.argv[2]) if len(sys.argv)>2 else {}
os.makedirs(h,exist_ok=True)
m=urllib.request.build_opener(urllib.request.ProxyHandler({})).open("http://127.0.0.1:"+os.environ.get("AP","7011")+"/manifest.json").read().decode()
extra=[]
if os.environ.get("AP2"):
 u="http://127.0.0.1:"+os.environ["AP2"]+"/manifest.json"
 extra=[{"url":u,"manifest":urllib.request.build_opener(urllib.request.ProxyHandler({})).open(u).read().decode(),"enabled":True}]
json.dump({**json.loads(os.environ.get("DATA","{}")),"addons":[{"url":"http://127.0.0.1:"+os.environ.get("AP","7011")+"/manifest.json","manifest":m,"enabled":True}]+extra,"settings":settings,"playlists":([{"link":os.environ["PL"],"name":"tv","enabled":True}] if os.environ.get("PL") else [])},open(h+"/nuvio-max.json","w"))
