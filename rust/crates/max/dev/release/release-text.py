# reltext.py PREV N ORDINAL_OLD ORDINAL_NEW "heading body..." from stdin
import sys,re
prev,n,old,new=sys.argv[1:5]; body=sys.stdin.read().strip()
s=open(f'/tmp/out{prev}/release-text.md',encoding='utf8').read()
assert s.count(old+' test version')==1; s=s.replace(old+' test version',new+' test version')
a=f'0.3.0 to 1.0.0-beta.{int(prev)-1}'; assert s.count(a)==1; s=s.replace(a,f'0.3.0 to 1.0.0-beta.{prev}')
m=re.search(rf'(?m)^((?:#+ )?)New in 1\.0\.0-beta\.{prev}.*$',s); assert m,'heading'
h=m.group(1); s=s[:m.start()]+f'{h}New in 1.0.0-beta.{n}:\n\n{body}\n\n'+f'{h}New in 1.0.0-beta.{prev}, which this version includes:'+s[m.end():]
s=re.sub(rf'(?m)^((?:#+ )?New in 1\.0\.0-beta\.{int(prev)-1}), which this version includes:$',r'\1:',s)
import subprocess
c=subprocess.check_output(['git','-C','/home/user/nuviofold','rev-parse',sys.argv[5]],text=True).strip()
s,k=re.subn(r'beta\.\d+-source\.zip, from commit \w+ of \[NuvioFold\]\(([^)]*commit/)\w+\)',lambda m:f'beta.{n}-source.zip, from commit {c[:7]} of [NuvioFold]({m.group(1)}{c})',s); assert k==1
open(f'/tmp/out{n}/release-text.md','w',encoding='utf8').write(s)
