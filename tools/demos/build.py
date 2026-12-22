# Builds the six demo games in every file type Portable Den opens (needs clang, lld, 7z, lz4): python build.py <output folder>
import hashlib,os,shutil,struct,subprocess,sys,zipfile,zlib
from io import BytesIO
here=os.path.dirname(os.path.abspath(__file__)); out=sys.argv[1]; os.makedirs(out,exist_ok=True)
GAMES=[(1,0,'QCPD00001','Sky Courier'),(2,0,'QCPD00002','Neon Drift'),(3,0,'QCPD00003','Lantern Keep'),
       (1,1,'QCPD00004','Frost Courier'),(2,2,'QCPD00005','Jade Circuit'),(3,3,'QCPD00006','Emerald Crypt')]
T=['--target=mipsel-none-elf','-march=mips2','-mabi=32','-msingle-float','-mno-abicalls','-fno-pic','-G0']
def sfo(kv):
    keys=b'';data=b'';idx=b''
    for k,x in sorted(kv.items()):
        if isinstance(x,int): b=struct.pack('<I',x);f=0x404;m=4
        else: b=x.encode()+b'\0';f=0x204;m=(len(b)+3)//4*4
        idx+=struct.pack('<HHIII',len(keys),f,len(b),m,len(data)); keys+=k.encode()+b'\0'; data+=b.ljust(m,b'\0')
    keys=keys.ljust((len(keys)+3)//4*4,b'\0'); a=20+len(idx)
    return struct.pack('<IIIII',0x46535000,0x101,a,a+len(keys),len(kv))+idx+keys+data
def iso(tree,label):
    S=2048; both=lambda n:struct.pack('<I',n)+struct.pack('>I',n); b2=lambda n:struct.pack('<H',n)+struct.pack('>H',n)
    dirs=[];files=[]
    def walk(p,d,parent):
        me=dict(path=p,parent=parent,kids=[]);dirs.append(me)
        for n,x in sorted(d.items()):
            if isinstance(x,dict): me['kids'].append((n,walk(p+'/'+n,x,me)))
            else: f=dict(data=x);files.append(f);me['kids'].append((n,f))
        return me
    root=walk('',tree,None); lba=22
    for d in dirs: d['lba']=lba; d['size']=S; lba+=1
    for f in files: f['lba']=lba; f['size']=len(f['data']); lba+=(len(f['data'])+S-1)//S
    def rec(name,e,isdir):
        r=struct.pack('<BB',0,0)+both(e['lba'])+both(e['size'])+bytes([126,12,21,0,0,0,0,2 if isdir else 0,0,0])+b2(1)+bytes([len(name)])+name
        if len(r)%2:r+=b'\0'
        return bytes([len(r)])+r[1:]
    img=bytearray(lba*S)
    for d in dirs:
        b=rec(b'\0',d,True)+rec(b'\1',d['parent'] or d,True)
        for n,e in d['kids']: b+=rec(n.encode(),e,'kids' in e)
        img[d['lba']*S:d['lba']*S+len(b)]=b
    for f in files: img[f['lba']*S:f['lba']*S+len(f['data'])]=f['data']
    num={id(d):i+1 for i,d in enumerate(dirs)}
    def pt(e):
        o=b''
        for d in dirs:
            n=d['path'].split('/')[-1].encode() or b'\0'; o+=bytes([len(n),0])+struct.pack(e+'IH',d['lba'],num[id(d['parent'] or d)])+n+(b'\0' if len(n)%2 else b'')
        return o
    l=pt('<');m=pt('>'); img[18*S:18*S+len(l)]=l; img[20*S:20*S+len(m)]=m
    p=b'\1CD001\1\0'+b'PSP GAME'.ljust(32)+label.encode().ljust(32)+b'\0'*8+both(lba)+b'\0'*32+b2(1)+b2(1)+b2(S)+both(len(l))+struct.pack('<II',18,0)+struct.pack('>II',20,0)+rec(b'\0',root,True)
    p=p.ljust(813,b' ')+(b'0'*16+b'\0')*4+b'\1\0'; img[16*S:16*S+len(p)]=p; img[17*S:17*S+7]=b'\xffCD001\1'
    return bytes(img)
def prx(b):
    """Turns a program linked at 0 with --emit-relocs into the console's own relocatable format."""
    b=bytearray(b); struct.pack_into('<H',b,16,0xFFA0); sh=struct.unpack_from('<I',b,32)[0]; n,stri=struct.unpack_from('<HH',b,48)
    S=[list(struct.unpack_from('<10I',b,sh+40*i)) for i in range(n)]
    name=lambda i:bytes(b[S[stri][4]+S[i][0]:]).split(b'\0')[0]
    for i,x in enumerate(S):
        if x[1]==9:
            struct.pack_into('<I',b,sh+40*i+4,0x700000A0)
            for o in range(x[4],x[4]+x[5],8): struct.pack_into('<I',b,o+4,struct.unpack_from('<I',b,o+4)[0]&0xFF)
        if name(i)==b'.rodata.sceModuleInfo': struct.pack_into('<I',b,struct.unpack_from('<I',b,28)[0]+12,x[4])
    return bytes(b)
def pbp(sfo_,icon,prog):
    parts=[sfo_,icon,b'',b'',b'',b'',prog,b'']; off=[];p=40
    for x in parts: off.append(p); p+=len(x)
    return b'\0PBP'+struct.pack('<I8I',0x10000,*off)+b''.join(parts)
def cso(d,magic=b'CISO'):
    d+=b'\0'*(-len(d)%2048); n=len(d)//2048; base=24+4*(n+1); idx=[];blob=b''
    for i in range(n):
        x=d[i*2048:i*2048+2048]
        if magic==b'ZISO': import lz4.block; z=lz4.block.compress(x,store_size=False)
        else: c=zlib.compressobj(9,8,-15); z=c.compress(x)+c.flush()
        raw=len(z)>=2048; idx.append((base+len(blob))|(raw<<31)); blob+=x if raw else z
    idx.append(base+len(blob))
    return magic+struct.pack('<IQIBBH',24,len(d),2048,1,0,0)+struct.pack(f'<{n+1}I',*idx)+blob
def chd(d):  # version 5, uncompressed hunks
    d+=b'\0'*(-len(d)%4096); n=len(d)//4096; first=(124+4*n+4095)//4096; sha=hashlib.sha1(d).digest()
    h=b'MComprHD'+struct.pack('>II4IQQQII',124,5,0,0,0,0,len(d),124,0,4096,2048)+sha+sha+b'\0'*20
    return h+b''.join(struct.pack('>I',first+i) for i in range(n))+b'\0'*(first*4096-124-4*n)+d
def packed(path,name,data):
    if path.endswith('.zip'):
        with zipfile.ZipFile(path,'w',zipfile.ZIP_DEFLATED) as z: z.writestr(name,data)
    else:
        t=out+'/_7z/'+name; os.makedirs(os.path.dirname(t),exist_ok=True); open(t,'wb').write(data)
        if os.path.exists(path): os.remove(path)
        subprocess.check_call(['7z','a','-bso0',os.path.abspath(path),name.split('/')[0]],cwd=out+'/_7z'); shutil.rmtree(out+'/_7z')
SAVE=lambda name,data: open(f'{out}/{name}','wb').write(data)
for n,var,code,title in GAMES:
    o=f'{out}/{code}'
    subprocess.check_call(['clang',*T,'-O2','-ffast-math','-ffreestanding','-fno-builtin','-mno-check-zero-division',f'-DSCENE={n}',f'-DVAR={var}','-c',here+'/demos.c','-o',o+'.o'])
    subprocess.check_call(['clang',*T,'-c',here+'/start.S','-o',o+'.s.o'])
    subprocess.check_call(['ld.lld','-T',here+'/link.ld',o+'.s.o',o+'.o','-o',o+'.elf'])
    subprocess.check_call(['ld.lld','--defsym=prx=1','--emit-relocs','-T',here+'/link.ld',o+'.s.o',o+'.o','-o',o+'.prx'])
    rel=prx(open(o+'.prx','rb').read()); os.remove(o+'.prx')
    elf=open(o+'.elf','rb').read(); [os.remove(o+e) for e in ('.o','.s.o')]
    p=sfo(dict(CATEGORY='UG',DISC_ID=code,DISC_VERSION='1.00',TITLE=title,PARENTAL_LEVEL=1,PSP_SYSTEM_VER='6.60',BOOTABLE=1,REGION=32768,DISC_NUMBER=1,DISC_TOTAL=1))
    t={'PSP_GAME':{'PARAM.SFO':p,'SYSDIR':{'EBOOT.BIN':elf}},'UMD_DATA.BIN':(code[:4]+'-'+code[4:]+'|0000000000000001|0001|G').encode()}
    icon=f'{here}/icon{int(code[-1])}.png'
    if os.path.exists(icon): t['PSP_GAME']['ICON0.PNG']=open(icon,'rb').read()
    disc=iso(t,code); art=t['PSP_GAME'].get('ICON0.PNG',b''); 'KEEP' in os.environ or os.remove(o+'.elf')
    if 'ALL' in os.environ: SAVE(title+'.iso',disc); continue
    # One game per kind of file the app opens; Sky Courier comes in every disc format too.
    home=lambda prog: pbp(sfo(dict(CATEGORY='MG',DISC_ID='UCJS10041',DISC_VERSION='1.00',TITLE=title,PARENTAL_LEVEL=1,PSP_SYSTEM_VER='6.60',BOOTABLE=1,REGION=32768)),art,prog)
    if n==1 and not var:
        SAVE(title+'.iso',disc); os.makedirs(out+'/formats',exist_ok=True)
        for x,b in (('cso',cso(disc)),('zso',cso(disc,b'ZISO')),('chd',chd(disc)),('pbp',home(rel)),('elf',elf),('prx',rel)): SAVE(f'formats/Test {x.upper()}.{x}',b)
        packed(out+'/formats/Test ZIP.zip',title+'.iso',disc); packed(out+'/formats/Test 7Z.7z',title+'.iso',disc); packed(out+'/formats/Test homebrew.zip',title+'/EBOOT.PBP',home(rel))
    elif code[-1]=='2': SAVE(title+'.chd',chd(disc))
    elif code[-1]=='3': SAVE(title+'.zso',cso(disc,b'ZISO'))
    elif code[-1]=='4': SAVE(title+'.pbp',home(rel))
    elif code[-1]=='5': SAVE(title+'.cso',cso(disc))
    else: packed(f'{out}/{title}.7z',title+'.iso',disc)
    print(title,len(elf))
