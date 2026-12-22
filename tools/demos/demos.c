// Three small original scenes for Portable Den's tests and store pictures (GPL-3.0-or-later,
// Quill and Cell LLC). Freestanding C: talks to the console's own system calls and GPU directly,
// so it needs only clang and lld (see build.py). SCENE picks which one to build.
typedef unsigned int u32; typedef unsigned short u16; typedef unsigned char u8;
#ifndef SCENE
#define SCENE 1
#endif
int sceDisplaySetMode(int,int,int); int sceDisplaySetFrameBuf(void*,int,int,int); int sceDisplayWaitVblankStart(void);
int sceGeListEnQueue(const void*,const void*,int,void*); int sceGeDrawSync(int);
typedef struct { u32 t, buttons; u8 lx, ly, r[6]; } Pad; int sceCtrlReadBufferPositive(Pad*,int); int sceCtrlSetSamplingMode(int);

typedef struct { float x,y,z; } V; typedef struct { u32 c; float x,y,z; } P;
static float sq(float x){ return __builtin_sqrtf(x); }
static float sn(float x){ const float pi=3.14159265f; int k=(int)(x/(2*pi)); x-=k*2*pi; if(x>pi)x-=2*pi; if(x<-pi)x+=2*pi; float s=1; if(x<0){x=-x;s=-1;} if(x>pi/2)x=pi-x; float q=x*x; return s*x*(1-q/6*(1-q/20*(1-q/42))); }
static float cs(float x){ return sn(x+1.5707963f); }
static V v(float x,float y,float z){ V r={x,y,z}; return r; } static V sub(V a,V b){ return v(a.x-b.x,a.y-b.y,a.z-b.z); } static V add(V a,V b){ return v(a.x+b.x,a.y+b.y,a.z+b.z); }
static V mulv(V a,float k){ return v(a.x*k,a.y*k,a.z*k); } static float dot(V a,V b){ return a.x*b.x+a.y*b.y+a.z*b.z; }
static V cross(V a,V b){ return v(a.y*b.z-a.z*b.y,a.z*b.x-a.x*b.z,a.x*b.y-a.y*b.x); } static V norm(V a){ float l=dot(a,a); return l>0?mulv(a,1/sq(l)):a; }
static u32 seed=12345; static float rnd(void){ seed=seed*1103515245+12345; return ((seed>>16)&0x7fff)/32768.0f; }
static float hash(int x,int y){ u32 h=x*374761393u+y*668265263u; h=(h^(h>>13))*1274126177u; return ((h^(h>>16))&0xffff)/65536.0f; }
static float noise(float x,float y){ int ix=(int)(x+1000)-1000,iy=(int)(y+1000)-1000; float fx=x-ix,fy=y-iy; fx=fx*fx*(3-2*fx); fy=fy*fy*(3-2*fy);
 float a=hash(ix,iy),b=hash(ix+1,iy),c=hash(ix,iy+1),d=hash(ix+1,iy+1); return (a+(b-a)*fx)*(1-fy)+(c+(d-c)*fx)*fy; }

#define MAXV 90000
static P mesh[MAXV] __attribute__((aligned(16))); static int nv=0; static int stat;
static u32 list[2][4096] __attribute__((aligned(16))); static u32 *g;
static V sun; static float amb=0.45f; static V glow; static float glowR=0; static V glowC;
// The second palette of each scene.
#ifndef VAR
#define VAR 0
#endif
static V tint(V c){
#if VAR==1
 V k=v(c.z,c.y,c.x); if(c.y>c.x*1.15f&&c.y>c.z*1.15f){ float l=0.45f+0.7f*c.y; k=v(l*0.9f,l*0.96f,l*1.02f); } return k;
#elif VAR==2
 return v(c.y,c.x,c.z);
#elif VAR==3
 return v(c.y*0.75f,c.x,c.y);
#endif
 return c; }
static u32 shade(V c,V n,V p){ c=tint(c); float l=dot(n,sun); if(l<0)l=-l*0.55f; l=amb+(1-amb)*l; V k=mulv(c,l);
 if(glowR>0){ V d=sub(glow,p); float r=sq(dot(d,d)); float f=1-r/glowR; if(f>0){ float q=dot(n,norm(d)); if(q<0)q=0; f=f*f*(0.35f+0.65f*q); V G=tint(glowC); k=add(k,v(c.x*G.x*f,c.y*G.y*f,c.z*G.z*f)); } }
 int r=(int)(k.x*255),gg=(int)(k.y*255),b=(int)(k.z*255); if(r>255)r=255; if(gg>255)gg=255; if(b>255)b=255; return 0xff000000u|(b<<16)|(gg<<8)|r; }
static void put(V p,u32 c){ if(nv<MAXV){ P*q=&mesh[nv++]; q->c=c;q->x=p.x;q->y=p.y;q->z=p.z; } }
static int flipn=0;
static void tri(V a,V b,V c,V col){ V n=norm(cross(sub(b,a),sub(c,a))); if(flipn)n=mulv(n,-1); put(a,shade(col,n,a)); put(b,shade(col,n,b)); put(c,shade(col,n,c)); }
static void triUp(V a,V b,V c,V col){ V n=cross(sub(b,a),sub(c,a)); if(n.y<0){ V t=b;b=c;c=t; } tri(a,b,c,col); }
static void raw(V a,V b,V c,u32 col){ put(a,col);put(b,col);put(c,col); }
static void quad(V a,V b,V c,V d,V col){ tri(a,b,c,col); tri(a,c,d,col); }
static void rquad(V a,V b,V c,V d,u32 col){ raw(a,b,c,col); raw(a,c,d,col); }
// a box turned by yaw around its own centre
static void box(V c,V h,float yaw,V col){ float s=sn(yaw),k=cs(yaw); V p[8]; for(int i=0;i<8;i++){ float x=(i&1?h.x:-h.x),y=(i&2?h.y:-h.y),z=(i&4?h.z:-h.z); p[i]=v(c.x+x*k+z*s,c.y+y,c.z-x*s+z*k); }
 quad(p[1],p[3],p[7],p[5],col); quad(p[4],p[6],p[2],p[0],col); quad(p[2],p[6],p[7],p[3],col); quad(p[0],p[1],p[5],p[4],col); quad(p[5],p[7],p[6],p[4],col); quad(p[0],p[2],p[3],p[1],col); }
static void cone(V b,float r,float h,int n,float rot,V col){ for(int i=0;i<n;i++){ float a=rot+i*6.2831853f/n,c=rot+(i+1)*6.2831853f/n; tri(v(b.x+r*cs(a),b.y,b.z+r*sn(a)),v(b.x,b.y+h,b.z),v(b.x+r*cs(c),b.y,b.z+r*sn(c)),col); } }
static void tube(V b,float r0,float r1,float h,int n,V col){ for(int i=0;i<n;i++){ float a=i*6.2831853f/n,c=(i+1)*6.2831853f/n; quad(v(b.x+r0*cs(a),b.y,b.z+r0*sn(a)),v(b.x+r1*cs(a),b.y+h,b.z+r1*sn(a)),v(b.x+r1*cs(c),b.y+h,b.z+r1*sn(c)),v(b.x+r0*cs(c),b.y,b.z+r0*sn(c)),col); tri(v(b.x+r1*cs(a),b.y+h,b.z+r1*sn(a)),v(b.x,b.y+h,b.z),v(b.x+r1*cs(c),b.y+h,b.z+r1*sn(c)),col);} }
static void ball(V c,float r,float sy,V col){ const int A=10,B=6; for(int j=0;j<B;j++)for(int i=0;i<A;i++){ float t0=3.14159f*j/B,t1=3.14159f*(j+1)/B,a0=6.28318f*i/A,a1=6.28318f*(i+1)/A;
 #define S(t,a) v(c.x+r*sn(t)*cs(a),c.y+r*sy*cs(t),c.z+r*sn(t)*sn(a))
 quad(S(t0,a0),S(t0,a1),S(t1,a1),S(t1,a0),col); } }

// ---- GPU
static u32 f24(float f){ union{float f;u32 u;}x; x.f=f; return x.u>>8; }
static void ge(int c,u32 a){ *g++=((u32)c<<24)|(a&0xffffff); } static void gf(int c,float f){ ge(c,f24(f)); }
static void addr(int c,const void*p){ u32 a=(u32)p&0x0fffffff; ge(0x10,(a>>8)&0x0f0000); ge(c,a); }
static void prim(int t,int n,u32 vt,const P*p){ ge(0x12,vt); while(n>0){ int k=n>65532?65532:n; addr(1,p); ge(4,(t<<16)|k); p+=k; n-=k; } }
#define VT ((7<<2)|(3<<7))
static P hud[2][6000] __attribute__((aligned(16))); static P*hp; static int hn;
static void rect(float x,float y,float w,float h,u32 c){ if(hn>5990)return; hp[hn++]=(P){c,x,y,0}; hp[hn++]=(P){c,x+w,y+h,0}; }
static const u8 font[][5]={ // 5x7, columns, bit 0 at the top: 0-9 A-Z : / . -
{62,81,73,69,62},{0,66,127,64,0},{66,97,81,73,70},{33,65,69,75,49},{24,20,18,127,16},{39,69,69,69,57},{60,74,73,73,48},{1,113,9,5,3},{54,73,73,73,54},{6,73,73,41,30},
{126,17,17,17,126},{127,73,73,73,54},{62,65,65,65,34},{127,65,65,34,28},{127,73,73,73,65},{127,9,9,9,1},{62,65,73,73,122},{127,8,8,8,127},{0,65,127,65,0},{32,64,65,63,1},{127,8,20,34,65},{127,64,64,64,64},{127,2,12,2,127},{127,4,8,16,127},{62,65,65,65,62},{127,9,9,9,6},{62,65,81,33,94},{127,9,25,41,70},{70,73,73,73,49},{1,1,127,1,1},{63,64,64,64,63},{31,32,64,32,31},{63,64,56,64,63},{99,20,8,20,99},{7,8,112,8,7},{97,81,73,69,67},{0,54,54,0,0},{32,16,8,4,2},{0,96,96,0,0},{8,8,8,8,8}};
static void text(float x,float y,float s,u32 c,const char*t){ for(;*t;t++,x+=6*s){ int k=*t>='0'&&*t<='9'?*t-'0':*t>='A'&&*t<='Z'?*t-'A'+10:*t==':'?36:*t=='/'?37:*t=='.'?38:*t=='-'?39:-1; if(k<0)continue;
 for(int i=0;i<5;i++)for(int j=0;j<7;j++)if(font[k][i]>>j&1){ int e=j; while(e<6&&(font[k][i]>>(e+1)&1))e++; rect(x+i*s,y+j*s,s,(e-j+1)*s,c); j=e; } } }
static void textS(float x,float y,float s,u32 c,const char*t){ text(x+s,y+s,s,0xc0000000,t); text(x,y,s,c,t); }
static char nb[8][16]; static int ni; static const char*num(int n,int w){ char*b=nb[ni=(ni+1)&7]+15; *b=0; if(n<0)n=0; do{ *--b='0'+n%10; n/=10; w--; }while(n||w>0); return b; }
static void mat(int c,const float*m,int n){ ge(c,0); for(int i=0;i<n;i++)gf(c+1,m[i]); }
static V eye,at; static float fov=1.05f; static u32 skyT,skyB,fogC; static float fogN=40,fogF=160; static float roll=0;
static void camera(void){ V f=norm(sub(at,eye)),r=norm(cross(f,v(0,1,0))),u=cross(r,f); if(roll!=0){ float s=sn(roll),k=cs(roll); V r2=add(mulv(r,k),mulv(u,s)); u=sub(mulv(u,k),mulv(r,s)); r=r2; }
 float w[12]={1,0,0,0,1,0,0,0,1,0,0,0}; mat(0x3a,w,12);
 float m[12]={r.x,u.x,-f.x,r.y,u.y,-f.y,r.z,u.z,-f.z,-dot(r,eye),-dot(u,eye),dot(f,eye)}; mat(0x3c,m,12);
 float n=0.5f,z=400,t=cs(fov/2)/sn(fov/2); float p[16]={t*272/480,0,0,0,0,t,0,0,0,0,-(z+n)/(z-n),-1,0,0,-2*z*n/(z-n),0}; mat(0x3e,p,16); }
static u32 col(float r,float gg,float b){ V k=tint(v(r,gg,b)); r=k.x; gg=k.y; b=k.z; if(r>1)r=1; if(gg>1)gg=1; if(b>1)b=1; return 0xff000000u|((u32)(b*255)<<16)|((u32)(gg*255)<<8)|(u32)(r*255); }
static P sky[6] __attribute__((aligned(16)));

static Pad pad; static int frame=0; static float T=0; static int score=0;
#include "scenes.h"

int main(void){
 sceDisplaySetMode(0,480,272); sceCtrlSetSamplingMode(1);
 for(int i=0;i<2;i++)for(int j=0;j<4096;j++)list[i][j]=0;
 build(); stat=nv;
 for(;;frame++){
  T=frame/60.0f; int b=frame&1; sceCtrlReadBufferPositive(&pad,1);
  nv=stat+(b?(MAXV-stat)/2:0); int first=nv; hp=hud[b]; hn=0; update();
  g=list[b]; u32 fb=b?0x88000:0;
  ge(0x9c,fb); ge(0x9d,0x040000|512); ge(0x9e,0x110000); ge(0x9f,0x040000|512); ge(0xd2,3);
  gf(0x42,240); gf(0x43,-136); gf(0x44,-32767); gf(0x45,2048); gf(0x46,2048); gf(0x47,32767); ge(0x4c,(2048-240)<<4); ge(0x4d,(2048-136)<<4);
  ge(0x15,0); ge(0x16,(271<<10)|479); ge(0xd4,0); ge(0xd5,(271<<10)|479); ge(0xd6,0); ge(0xd7,65535);
  for(int c=0x17;c<=0x28;c++)ge(c,0); ge(0xe7,0); ge(0xe8,0); ge(0xe9,0); ge(0x50,1); ge(0x1c,1);
  ge(0xd3,(7<<8)|1); sky[0]=(P){skyB,0,0,0}; sky[1]=(P){skyB,480,272,0}; prim(6,2,VT|(1<<23),sky); ge(0xd3,0);
  sky[2]=(P){skyT,0,0,0}; sky[3]=(P){skyT,480,0,0}; sky[4]=(P){skyB,0,skyLine,0}; sky[5]=(P){skyB,480,skyLine,0}; prim(4,4,VT|(1<<23),sky+2);
  camera(); ge(0x23,1); ge(0xde,7); ge(0x1f,1); ge(0xcf,fogC&0xffffff); gf(0xcd,fogF); gf(0xce,1/(fogF-fogN));
  prim(3,stat,VT,mesh); prim(3,nv-first,VT,mesh+first);
  ge(0x1f,0); ge(0x23,0); ge(0x21,1); ge(0xdf,(3<<4)|2); prim(6,hn,VT|(1<<23),hp); ge(0x0f,0); ge(0x0c,0);
  sceGeListEnQueue(list[b],0,-1,0); sceGeDrawSync(0); sceDisplayWaitVblankStart();
  sceDisplaySetFrameBuf((void*)(0x44000000+fb),512,3,1);
 }
}
