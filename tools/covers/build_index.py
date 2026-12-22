# Builds app/src/main/assets/covers.tsv: "picture file name <tab> disc IDs", the list Portable Den uses to
# pair a game with its box art. Text only, no pictures.
# Inputs: a no-checkout clone of github.com/libretro-thumbnails/Sony_-_PlayStation_Portable, and the Redump
# list from github.com/libretro/libretro-database (metadat/redump/Sony - PlayStation Portable.dat).
# Usage: python3 build_index.py <clone> <dat> <out.tsv>
import re,subprocess,sys,collections
clone,dat,out=sys.argv[1:]
git=lambda *a:subprocess.run(["git","-C",clone,*a],capture_output=True,check=True,text=True).stdout
real=set();links={}
for e in git("ls-tree","-r","-z","HEAD").split("\0"):
    if not e: continue
    meta,path=e.split("\t",1); mode,_,sha=meta.split()
    if not path.startswith("Named_Boxarts/") or not path.endswith(".png"): continue
    n=path[14:-4]
    if mode=="120000": links[n]=sha
    else: real.add(n)
for n,sha in list(links.items()):
    t=git("cat-file","blob",sha).strip().split("/")[-1]
    links[n]=t[:-4] if t.endswith(".png") else t
def resolve(n):
    for _ in range(5):
        if n in real: return n
        n=links.get(n)
        if n is None: return None
clean=lambda n:re.sub(r'[&*/:`<>?\\|"]',"_",n)
loose=lambda n:re.sub(r"[^\w]","",re.sub(r"\([^)]*\)|\[[^\]]*\]","",n).lower())
region=lambda n:(re.search(r"\((USA|Europe|Japan|Korea|Asia|World|Germany|France|Italy|Spain|UK|Australia|Russia|China|Hong Kong)",n) or [None,""])[1]
by=collections.defaultdict(list)
for n in sorted(real|set(links)):
    r=resolve(n)
    if r: by[loose(n)].append((region(n),r,n))
ids=collections.defaultdict(set);tot=hit=0
for g in re.findall(r'^game \((.*?)^\)',open(dat,encoding="utf-8").read(),re.S|re.M):
    name=re.search(r'name "(.*?)"\n',g)[1]; s=set(re.findall(r'serial "([^"]+)"',g))
    n=clean(name); r=resolve(n); tot+=1
    if not r:
        c=by.get(loose(n),[]); same=[x for x in c if x[0]==region(n)]
        r=(same or [(0,None)])[0][1]
    if r:
        hit+=1
        for x in s:
            for y in re.split(r"[,;/ ]+",x):
                y=re.sub(r"[^A-Z0-9]","",y.upper())
                if re.fullmatch(r"[A-Z]{4}\d{5}",y): ids[r].add(y)
used={}
for f,v in ids.items():
    for y in v: used.setdefault(y,[]).append(f)
with open(out,"w",encoding="utf-8",newline="\n") as o:
    for n in sorted(real): o.write(n+"\t"+",".join(sorted(ids.get(n,())))+"\n")
print("pictures",len(real),"links",len(links),"games",tot,"matched",hit,"ids",len(used),"ids on 2+ pictures",sum(len(v)>1 for v in used.values()))
