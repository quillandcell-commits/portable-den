#if SCENE==1 // ------------------------------------------------ SKY COURIER: a paper plane over floating islands
#if VAR
#define NAME "FROST COURIER"
#else
#define NAME "SKY COURIER"
#endif
static const float skyLine=150; static V isl[14]; static float ir[14]; static V ring[10]; static float px=0,py=0,hdg=0; static V pos;
static float top(float x,float z,int k){ return 2.2f*noise(x*0.25f+k*7,z*0.25f)+0.6f*noise(x*0.8f,z*0.8f+k*3); }
static V onTop(int k,float a,float r){ V c=isl[k]; float x=c.x+r*cs(a),z=c.z+r*sn(a),e=r/ir[k]; return v(x,c.y+top(x,z,k)*(1-e*e*0.7f),z); }
static void tree(V p,float s,int k){ tube(v(p.x,p.y-0.3f,p.z),0.18f*s,0.13f*s,1.3f*s,5,v(0.45f,0.28f,0.2f)); V c=k%3==0?v(0.98f,0.62f,0.38f):k%3==1?v(0.35f,0.72f,0.45f):v(0.22f,0.6f,0.5f); for(int i=0;i<3;i++)cone(v(p.x,p.y+(0.8f+i*0.8f)*s,p.z),(1.15f-i*0.28f)*s,1.35f*s,7,k+i*0.4f,c); }
static void house(V p,float yaw,V w,V r){ box(v(p.x,p.y+0.9f,p.z),v(1.3f,1.1f,1.0f),yaw,w); float s=sn(yaw),k=cs(yaw);
 #define H(X,Y,Z) v(p.x+(X)*k+(Z)*s,p.y+(Y),p.z-(X)*s+(Z)*k)
 quad(H(-1.6f,1.9f,1.3f),H(1.6f,1.9f,1.3f),H(1.6f,3.1f,0),H(-1.6f,3.1f,0),r); quad(H(-1.6f,1.9f,-1.3f),H(-1.6f,3.1f,0),H(1.6f,3.1f,0),H(1.6f,1.9f,-1.3f),r); tri(H(1.3f,1.9f,1.f),H(1.3f,1.9f,-1.f),H(1.3f,2.95f,0),w); tri(H(-1.3f,1.9f,1.f),H(-1.3f,2.95f,0),H(-1.3f,1.9f,-1.f),w);
 u32 gl=col(1,0.86f,0.45f); rquad(H(-0.8f,0.9f,1.02f),H(-0.3f,0.9f,1.02f),H(-0.3f,1.5f,1.02f),H(-0.8f,1.5f,1.02f),gl); rquad(H(0.4f,0,1.02f),H(0.9f,0,1.02f),H(0.9f,1.2f,1.02f),H(0.4f,1.2f,1.02f),col(0.4f,0.22f,0.2f)); rquad(H(1.32f,0.9f,0.3f),H(1.32f,0.9f,-0.3f),H(1.32f,1.5f,-0.3f),H(1.32f,1.5f,0.3f),gl); box(H(-0.8f,2.9f,-0.5f),v(0.2f,0.6f,0.2f),yaw,v(0.6f,0.4f,0.4f)); }
static void build(void){ sun=norm(v(0.75f,0.75f,-0.25f)); amb=0.62f; skyT=col(0.29f,0.42f,0.78f); skyB=col(1,0.78f,0.62f); fogC=skyB; fogN=45; fogF=210;
 float A[8][4]={{0,0,0,11},{26,3,-16,8},{-24,5,-26,9},{8,9,-44,10},{-10,-6,-62,13},{40,8,-58,11},{-46,10,-66,12},{16,16,-92,14}};
 for(int k=0;k<8;k++){ isl[k]=v(A[k][0],A[k][1],A[k][2]); ir[k]=A[k][3]; const int N=18,R=5; float rr=ir[k];
  for(int i=0;i<N;i++)for(int j=0;j<R;j++){ float a=i*6.28318f/N,b=(i+1)*6.28318f/N,r0=rr*j/R,r1=rr*(j+1)/R; float w0=1+0.14f*noise(i*1.7f+k*9,3),w1=1+0.14f*noise(((i+1)%N)*1.7f+k*9,3);
   V p0=onTop(k,a,r0*(j?w0:1)),p1=onTop(k,a,r1*w0),p2=onTop(k,b,r1*w1),p3=onTop(k,b,r0*(j?w1:1)); float h=hash(i+k*31,j); V gr=j==R-1?v(0.72f,0.78f,0.38f):v(0.42f+0.1f*h,0.72f+0.06f*h,0.36f); if(j)triUp(p0,p2,p3,gr); triUp(p0,p1,p2,gr);
   if(j==R-1){ float d=rr*(0.55f+0.5f*noise(i*0.9f,k)); V q1=v(isl[k].x+(p1.x-isl[k].x)*0.72f,isl[k].y-d*0.45f,isl[k].z+(p1.z-isl[k].z)*0.72f),q2=v(isl[k].x+(p2.x-isl[k].x)*0.72f,isl[k].y-d*0.45f,isl[k].z+(p2.z-isl[k].z)*0.72f),t=v(isl[k].x,isl[k].y-rr*1.25f,isl[k].z); V ro=v(0.62f,0.45f,0.4f),rd=v(0.5f,0.36f,0.42f); quad(p1,q1,q2,p2,ro); tri(q1,t,q2,rd); } }
  int trees=5+(int)(rr*0.6f); for(int i=0;i<trees;i++){ float a=hash(i,k)*6.28f,r=rr*(0.35f+0.5f*hash(k,i+50)); tree(onTop(k,a,r),0.8f+0.6f*hash(i,k+9),i+k); }
  if(k==0||k==1||k==3||k==5){ house(onTop(k,1.2f+k,rr*0.15f),0.5f+k,v(0.98f,0.93f,0.84f),k==1?v(0.35f,0.55f,0.8f):v(0.92f,0.42f,0.35f)); house(onTop(k,3.6f+k,rr*0.48f),2.2f+k,v(0.95f,0.88f,0.78f),v(0.96f,0.66f,0.3f)); }
  if(k==2||k==7){ V p=onTop(k,0,0); tube(p,1.5f,1.0f,5.5f,9,v(0.97f,0.95f,0.92f)); cone(v(p.x,p.y+5.5f,p.z),1.4f,1.6f,9,0,v(0.9f,0.4f,0.35f)); }
 }
 for(int i=0;i<26;i++){ V c=v((hash(i,1)-0.5f)*190,-22+hash(i,2)*52,-120*hash(i,3)-8); if(i<8)c.y=-26; float s=2+3*hash(i,4); amb=0.9f; for(int j=0;j<4;j++)ball(v(c.x+(j-1.5f)*s*0.9f,c.y+0.4f*s*hash(i,j),c.z+s*0.5f*hash(j,i)),s*(0.65f+0.5f*hash(i+j,7)),0.6f,v(1,0.96f,0.95f)); amb=0.62f; }
 for(int i=0;i<10;i++)ring[i]=v(16*sn(i*0.9f+0.5f),9+4*sn(i*1.3f),6-i*11.0f);
}
static void update(void){ float t=T; int lx=pad.lx,ly=pad.ly; if(lx<90||lx>166)px+=(lx-128)*0.0012f; if(ly<90||ly>166)py-=(ly-128)*0.0009f; if(pad.buttons&0x20)px+=0.12f; if(pad.buttons&0x80)px-=0.12f; if(pad.buttons&0x10)py+=0.09f; if(pad.buttons&0x40)py-=0.09f; if(px>14)px=14; if(px<-14)px=-14; if(py>7)py=7; if(py<-6)py=-6;
 float z=16-(t*7-(int)(t*7/88)*88.0f); float b=sn(t*0.7f)*0.35f; pos=v(px+5*sn(t*0.35f),9.5f+py+1.3f*sn(t*0.8f),z); eye=v(pos.x*0.86f+1.0f,pos.y+2.6f,z+9.5f); at=v(pos.x*0.95f,pos.y+0.2f,z-6); roll=-b*0.25f;
 float s=sn(b),k=cs(b);
 #define W(X,Y,Z) v(pos.x+(X)*k-(Y)*s,pos.y+(X)*s+(Y)*k,pos.z+(Z))
 V wh=v(1,0.99f,0.96f),gd=v(0.96f,0.7f,0.3f),tl=v(0.32f,0.72f,0.68f); amb=0.62f;
 tri(W(0,0.1f,-2.1f),W(-2.1f,0.45f,1.5f),W(-0.25f,0.1f,1.3f),wh); tri(W(0,0.1f,-2.1f),W(0.25f,0.1f,1.3f),W(2.1f,0.45f,1.5f),wh); tri(W(0,0.1f,-2.1f),W(-0.25f,0.1f,1.3f),W(0,-0.75f,1.2f),gd); tri(W(0,0.1f,-2.1f),W(0,-0.75f,1.2f),W(0.25f,0.1f,1.3f),gd); tri(W(-1.35f,0.33f,0.55f),W(-2.1f,0.46f,1.5f),W(-1.45f,0.34f,1.45f),tl); tri(W(1.35f,0.33f,0.55f),W(1.45f,0.34f,1.45f),W(2.1f,0.46f,1.5f),tl); box(W(0,0.42f,0.55f),v(0.36f,0.28f,0.36f),0,v(0.8f,0.55f,0.35f)); box(W(0,0.44f,0.55f),v(0.38f,0.29f,0.09f),0,v(0.92f,0.4f,0.36f));
 for(int i=1;i<9;i++){ float q=i*0.55f; V p=W(-2.0f,0.45f,1.6f+q),r=W(2.0f,0.45f,1.6f+q); float w=0.06f*(1-i/9.0f); box(p,v(w,w,0.2f),0,v(1,1,1)); box(r,v(w,w,0.2f),0,v(1,1,1)); }
 int left=0; for(int i=0;i<10;i++){ V c=ring[i]; if(c.z>z+1.5f)continue; left++; V co=i%2?tl:gd; amb=0.75f; for(int j=0;j<14;j++){ float a=j*0.4488f+t,d=a+0.4488f; V o=v(c.x,c.y,c.z); float R=2.5f,r=2.05f; quad(v(o.x+R*cs(a),o.y+R*sn(a),o.z),v(o.x+r*cs(a),o.y+r*sn(a),o.z+0.35f),v(o.x+r*cs(d),o.y+r*sn(d),o.z+0.35f),v(o.x+R*cs(d),o.y+R*sn(d),o.z),co); quad(v(o.x+R*cs(a),o.y+R*sn(a),o.z),v(o.x+R*cs(d),o.y+R*sn(d),o.z),v(o.x+r*cs(d),o.y+r*sn(d),o.z-0.35f),v(o.x+r*cs(a),o.y+r*sn(a),o.z-0.35f),co); } }
 score=10-left; rect(10,10,104,22,0x90301c18); textS(18,14,2,0xff5ac0ff,num(score,2)); textS(42,14,2,0xffffffff,"/10"); box(v(0,-999,0),v(0,0,0),0,wh); rect(366,10,104,22,0x90301c18); textS(376,14,2,0xffffffff,num((int)t/60,1)); textS(388,14,2,0xffffffff,":"); textS(400,14,2,0xffffffff,num((int)t%60,2)); rect(434,16,28,10,0xff5ac0ff); rect(84,14,14,14,0xff5a8ccc); rect(84,19,14,3,0xff5a66ea);
 if(t<4)textS(240-(int)(sizeof(NAME)-1)*9,60,3,0xffffffff,NAME);
}
#elif SCENE==2 // ---------------------------------------------- NEON DRIFT: a night drive
#if VAR
#define NAME "JADE CIRCUIT"
#else
#define NAME "NEON DRIFT"
#endif
static const float skyLine=140; static float cx=0;
static float road(float z){ return 14*sn(z*0.018f)+7*sn(z*0.041f+1); }
static float hill(float z){ return 3.5f*sn(z*0.023f+0.5f); }
static V R(float x,float y,float z){ return v(road(z)+x,hill(z)+y,z); }
static void build(void){ sun=norm(v(-0.4f,0.8f,0.5f)); amb=0.55f; skyT=col(0.05f,0.04f,0.16f); skyB=col(0.72f,0.24f,0.56f); fogC=col(0.36f,0.14f,0.42f); fogN=35; fogF=190;
 for(int i=0;i<90;i++){ float z=10-i*4.0f,q=z-4.02f; u32 a=i&1?col(0.15f,0.14f,0.25f):col(0.13f,0.12f,0.22f); rquad(R(-6,0,z),R(6,0,z),R(6,0,q),R(-6,0,q),a); u32 c1=col(0.2f,0.95f,0.95f),c2=col(1,0.3f,0.7f); for(int s=-1;s<2;s+=2){ u32 c=s<0?c1:c2; rquad(R(s*6.0f,0.02f,z),R(s*6.35f,0.02f,z),R(s*6.35f,0.02f,q),R(s*6.0f,0.02f,q),c); rquad(R(s*6.35f,0.02f,z),R(s*6.35f,0.8f,z),R(s*6.35f,0.8f,q),R(s*6.35f,0.02f,q),i%4<2?col(0.22f,0.2f,0.36f):col(0.3f,0.24f,0.46f)); rquad(R(s*6.35f,0.8f,z),R(s*6.35f,0.98f,z),R(s*6.35f,0.98f,q),R(s*6.35f,0.8f,q),c); rquad(R(s*6.35f,-0.3f,z),R(s*60.0f,-3,z),R(s*60.0f,-3,q),R(s*6.35f,-0.3f,q),col(0.13f,0.08f,0.24f)); }
  if(i%3==0)rquad(R(-0.12f,0.03f,z),R(0.12f,0.03f,z),R(0.12f,0.03f,z-3.2f),R(-0.12f,0.03f,z-3.2f),col(0.95f,0.85f,0.5f));
  if(i%6==0)for(int s=-1;s<2;s+=2){ V b=R(s*7.2f,0,z); box(v(b.x,b.y+3,b.z),v(0.1f,3.2f,0.1f),0,v(0.3f,0.3f,0.45f)); box(v(b.x-s*0.9f,b.y+6.1f,b.z),v(1.0f,0.08f,0.14f),0,v(0.3f,0.3f,0.45f)); V l=v(b.x-s*1.7f,b.y+6,b.z); amb=1.6f; box(l,v(0.35f,0.08f,0.2f),0,v(1,0.86f,0.6f)); amb=0.55f; }
  if(i%2==0)for(int s=-1;s<2;s+=2){ float h=7+26*hash(i,s+5)*hash(i,s+9),w=3.4f+hash(i,s+2)*2,o=13+hash(i,s+3)*18; V b=R(s*o,0,z); V c=v(0.2f+0.08f*hash(i,s),0.14f,0.36f); box(v(b.x,b.y+h/2-3,b.z),v(w,h/2+3,3.2f),0,c); for(int yy=0;yy<(int)(h/2)-1;yy++)for(int xx=0;xx<4;xx++){ float r=hash(i*7+xx,yy*3+s); if(r<0.45f)continue; u32 wc=r>0.93f?col(0.3f,1,0.95f):r>0.86f?col(1,0.45f,0.8f):col(1,0.84f,0.52f); float X=b.x-w+0.6f+xx*(2*w-1.2f)/4,Y=b.y+1.2f+yy*2; rquad(v(X,Y,b.z+3.25f),v(X+0.75f,Y,b.z+3.25f),v(X+0.75f,Y+1,b.z+3.25f),v(X,Y+1,b.z+3.25f),wc); float Z=b.z-2.6f+xx*1.4f,Q=b.x-s*(w+0.05f); rquad(v(Q,Y,Z),v(Q,Y,Z+0.75f),v(Q,Y+1,Z+0.75f),v(Q,Y+1,Z),wc);} if(hash(i,s+77)>0.55f){ u32 nc=hash(i,3)>0.5f?col(0.25f,1,0.9f):col(1,0.35f,0.75f); rquad(v(b.x-w,b.y+h,b.z+3.3f),v(b.x+w,b.y+h,b.z+3.3f),v(b.x+w,b.y+h-0.35f,b.z+3.3f),v(b.x-w,b.y+h-0.35f,b.z+3.3f),nc);} }
  if(i%22==11){ V l=R(-7,0,z),r=R(7,0,z); box(v(l.x,l.y+4,z),v(0.35f,4.5f,0.35f),0,v(0.35f,0.3f,0.6f)); box(v(r.x,r.y+4,z),v(0.35f,4.5f,0.35f),0,v(0.35f,0.3f,0.6f)); box(v((l.x+r.x)/2,l.y+8.6f,z),v(7.4f,0.9f,0.35f),0,v(0.3f,0.25f,0.55f)); for(int j=0;j<7;j++){ float X=l.x+2+j*1.7f; raw(v(X,l.y+8,z+0.4f),v(X+0.9f,l.y+8.6f,z+0.4f),v(X,l.y+9.2f,z+0.4f),j&1?col(1,0.75f,0.25f):col(0.25f,1,0.9f)); } }
 }
}
static float wrap(float a){ return a-(int)(a/280)*280.0f; }
static void car(float x,float z,float yaw,V c){ V p=R(x,0,z); float h=(road(z-1)-road(z+1))/2; yaw-=h; float s=sn(yaw),k=cs(yaw);
 #define C(X,Y,Z) v(p.x+(X)*k+(Z)*s,p.y+(Y),p.z-(X)*s+(Z)*k)
 amb=0.8f; box(C(0,0.55f,0),v(1.0f,0.27f,2.1f),yaw,c); V d=mulv(c,0.82f); quad(C(-0.95f,0.8f,-0.9f),C(0.95f,0.8f,-0.9f),C(0.72f,1.3f,-0.1f),C(-0.72f,1.3f,-0.1f),v(0.16f,0.2f,0.36f)); quad(C(-0.72f,1.3f,-0.1f),C(0.72f,1.3f,-0.1f),C(0.72f,1.3f,0.85f),C(-0.72f,1.3f,0.85f),c); quad(C(-0.72f,1.3f,0.85f),C(0.72f,1.3f,0.85f),C(0.95f,0.82f,1.6f),C(-0.95f,0.82f,1.6f),v(0.2f,0.24f,0.42f)); quad(C(-0.95f,0.8f,-0.9f),C(-0.72f,1.3f,-0.1f),C(-0.72f,1.3f,0.85f),C(-0.95f,0.82f,1.6f),d); quad(C(0.95f,0.8f,-0.9f),C(0.72f,1.3f,-0.1f),C(0.72f,1.3f,0.85f),C(0.95f,0.82f,1.6f),d);
 box(C(0,1.18f,2.0f),v(1.0f,0.05f,0.2f),yaw,d); box(C(-0.7f,0.98f,2.0f),v(0.05f,0.18f,0.12f),yaw,d); box(C(0.7f,0.98f,2.0f),v(0.05f,0.18f,0.12f),yaw,d); u32 rd=col(1,0.2f,0.3f); rquad(C(-0.95f,0.55f,2.12f),C(-0.4f,0.55f,2.12f),C(-0.4f,0.74f,2.12f),C(-0.95f,0.74f,2.12f),rd); rquad(C(0.4f,0.55f,2.12f),C(0.95f,0.55f,2.12f),C(0.95f,0.74f,2.12f),C(0.4f,0.74f,2.12f),rd); rquad(C(-0.3f,0.42f,2.12f),C(0.3f,0.42f,2.12f),C(0.3f,0.6f,2.12f),C(-0.3f,0.6f,2.12f),col(0.95f,0.95f,0.85f));
 for(int i=0;i<4;i++)box(C(i&1?0.95f:-0.95f,0.34f,i&2?1.3f:-1.3f),v(0.14f,0.34f,0.36f),yaw,v(0.1f,0.1f,0.14f)); u32 gl=col(0.2f,0.62f,0.72f); rquad(C(-1.1f,0.05f,2.2f),C(1.1f,0.05f,2.2f),C(1.1f,0.05f,-2.2f),C(-1.1f,0.05f,-2.2f),gl); }
static void update(void){ float t=T; float z=-wrap(t*24)-2; if(pad.lx<90||pad.lx>166)cx+=(pad.lx-128)*0.0011f; if(pad.buttons&0x20)cx+=0.11f; if(pad.buttons&0x80)cx-=0.11f; if(cx>3)cx=3; if(cx<-3)cx=-3; float x=cx+1.5f*sn(t*0.7f); car(x,z,0.24f*cs(t*0.7f)+0.1f,v(0.98f,0.72f,0.24f)); car(-3.2f,z-15-4*sn(t*0.4f),0,v(0.3f,0.78f,0.74f)); car(3,z-30-5*sn(t*0.3f+1),0,v(0.92f,0.36f,0.62f));
 V p=R(x*0.7f,0,z); eye=v(R(x*0.55f,0,z+7.6f).x,p.y+3.3f,z+7.6f); at=v((R(x*0.6f,0,z-9).x+p.x)/2,R(0,0,z-9).y+0.9f,z-9); roll=0.03f*sn(t*0.7f);
 int kmh=182+(int)(9*sn(t*0.9f)); rect(10,10,96,34,0xa0301028); text(18,15,1.5f,0xffb0a0ff,"LAP 2/3"); textS(18,28,1.5f,0xffffffff,"POS 1/8"); rect(360,232,110,30,0xa0301028); textS(368,237,3,0xff40c8ff,num(kmh,3)); textS(428,245,1.5f,0xffffffff,"KM/H"); rect(368,256,94*(kmh-150)/50.0f,3,0xffc0ff40); textS(368,14,2,0xffffffff,num((int)t/60,1)); textS(380,14,2,0xffffffff,":"); textS(392,14,2,0xffffffff,num((int)t%60,2)); textS(420,14,2,0xffffffff,"."); textS(432,14,2,0xffffffff,num(frame%60*100/60,2)); score=kmh;
 if(t<4)textS(240-(int)(sizeof(NAME)-1)*9,70,3,0xffffa0ff,NAME); }
#else // -------------------------------------------------------- LANTERN KEEP: exploring by lamplight
#if VAR
#define NAME "EMERALD CRYPT"
#else
#define NAME "LANTERN KEEP"
#endif
static const float skyLine=272; static float hx=0,hz=3; static V lamp;
static const char*map[]={"####################","#......#...........#","#..o...#..o....o...#","#......#...........#","#...........##.##..#","#..o...#....#...#..#","#......#....#.c.#..#","####.###....#...#..#","#..........o##.##..#","#...##.............#","#...##....o....o...#","#..................#","####################"};
static void tile(int x,int y){ char c=map[y][x]; float X=(x-9.5f)*2,Z=(y-6)*2; float h=hash(x,y);
 if(c=='#'){ float H=2.2f+0.5f*h; box(v(X,H/2,Z),v(1,H/2,1),0,v(0.44f+0.06f*h,0.42f,0.55f)); box(v(X,H,Z),v(1.06f,0.14f,1.06f),0,v(0.5f,0.48f,0.62f)); if(h>0.75f)box(v(X,H+0.45f,Z),v(0.45f,0.4f,0.45f),0,v(0.48f,0.46f,0.6f)); }
 else { for(int a=0;a<2;a++)for(int b=0;b<2;b++){ float q=hash(x*2+a,y*2+b); V k=v(0.4f+0.1f*q,0.36f+0.08f*q,0.46f+0.08f*q); float x0=X-0.97f+a,z0=Z-0.97f+b,yy=0.05f*q; quad(v(x0,yy,z0),v(x0,yy,z0+0.94f),v(x0+0.94f,yy,z0+0.94f),v(x0+0.94f,yy,z0),k); } quad(v(X-1,-0.03f,Z-1),v(X-1,-0.03f,Z+1),v(X+1,-0.03f,Z+1),v(X+1,-0.03f,Z-1),v(0.2f,0.18f,0.28f)); }
 if(c=='o'){ tube(v(X,0,Z),0.62f,0.5f,0.35f,8,v(0.5f,0.46f,0.6f)); tube(v(X,0.35f,Z),0.36f,0.32f,2.6f,8,v(0.56f,0.52f,0.66f)); tube(v(X,2.95f,Z),0.5f,0.62f,0.3f,8,v(0.5f,0.46f,0.6f)); }
 if(c=='c'){ box(v(X,0.4f,Z),v(0.7f,0.4f,0.45f),0,v(0.62f,0.36f,0.22f)); box(v(X,0.9f,Z),v(0.74f,0.16f,0.49f),0,v(0.7f,0.42f,0.24f)); box(v(X,0.65f,Z+0.46f),v(0.12f,0.16f,0.05f),0,v(1,0.82f,0.3f)); } }
static void build(void){ sun=norm(v(0.3f,0.9f,0.45f)); amb=0.2f; skyT=skyB=col(0.03f,0.03f,0.08f); fogC=skyB; fogN=60; fogF=140; }
static int solid(float x,float z){ int i=(int)(x/2+10),j=(int)(z/2+6.5f); return i<0||j<0||i>19||j>12||map[j][i]=='#'||map[j][i]=='o'; }
static void update(void){ float t=T,dx=0,dz=0; if(pad.lx<90||pad.lx>166)dx=(pad.lx-128)/128.0f; if(pad.ly<90||pad.ly>166)dz=(pad.ly-128)/128.0f; if(pad.buttons&0x20)dx=1; if(pad.buttons&0x80)dx=-1; if(pad.buttons&0x10)dz=-1; if(pad.buttons&0x40)dz=1; if(!solid(hx+dx*0.5f,hz))hx+=dx*0.07f; if(!solid(hx,hz+dz*0.5f))hz+=dz*0.07f;
 float bob=0.06f*sn(t*5); lamp=v(hx+0.55f,1.15f+bob,hz+0.35f); glow=v(lamp.x,1.7f,lamp.z); glowR=14+0.5f*sn(t*9); glowC=v(2.3f,1.6f,0.85f); sun=norm(v(0.3f,0.9f,0.45f)); amb=0.3f; V s0=sun; sun=mulv(s0,0.22f);
 for(int y=0;y<13;y++)for(int x=0;x<20;x++){ float X=(x-9.5f)*2-hx,Z=(y-6)*2-hz; if(X*X+Z*Z<330)tile(x,y); }
 V cl=v(0.3f,0.66f,0.64f); cone(v(hx,0.05f,hz),0.55f,1.35f,9,0,cl); ball(v(hx,1.32f+bob,hz),0.36f,1,cl); ball(v(hx,1.3f+bob,hz+0.12f),0.29f,0.95f,v(0.98f,0.82f,0.68f)); amb=1; box(v(hx-0.1f,1.32f+bob,hz+0.4f),v(0.035f,0.06f,0.02f),0,v(0.1f,0.1f,0.2f)); box(v(hx+0.1f,1.32f+bob,hz+0.4f),v(0.035f,0.06f,0.02f),0,v(0.1f,0.1f,0.2f)); amb=0.5f; box(v(hx+0.42f,0.95f+bob,hz+0.2f),v(0.16f,0.05f,0.05f),0,cl); float gr=glowR; glowR=0; amb=1.5f; box(lamp,v(0.13f,0.17f,0.13f),0.6f,v(1,0.8f,0.4f)); amb=0.8f; box(v(lamp.x,lamp.y+0.22f,lamp.z),v(0.17f,0.04f,0.17f),0.6f,v(0.5f,0.36f,0.24f)); box(v(lamp.x,lamp.y-0.2f,lamp.z),v(0.17f,0.04f,0.17f),0.6f,v(0.5f,0.36f,0.24f)); glowR=gr;
 for(int i=0;i<3;i++){ float a=t*0.6f+i*2.1f; V w=v(hx+5*cs(a),1.2f+0.3f*sn(t*2+i),hz-1+3.4f*sn(a)); amb=1.1f; glowR=0; ball(w,0.24f,1.1f,v(0.62f,0.75f,1)); amb=1; box(v(w.x-0.08f,w.y+0.03f,w.z+0.22f),v(0.03f,0.05f,0.02f),0,v(0.1f,0.1f,0.25f)); box(v(w.x+0.08f,w.y+0.03f,w.z+0.22f),v(0.03f,0.05f,0.02f),0,v(0.1f,0.1f,0.25f)); }
 sun=s0; fov=0.8f; eye=v(hx+4.2f,10.5f,hz+11.5f); at=v(hx+0.2f,0.6f,hz-0.6f);
 for(int i=0;i<4;i++){ u32 c=i<3?0xff5a5af0:0xff604050; float x=14+i*20; rect(x,12,6,8,c); rect(x+8,12,6,8,c); rect(x,15,14,6,c); rect(x+2,21,10,3,c); rect(x+5,24,4,3,c); } rect(388,10,82,22,0x90000000); rect(396,15,10,12,0xff40c0ff); textS(412,14,2,0xffffffff,num(47+score,3)); if((frame&255)==255)score++;
 if(t<4)textS(240-(int)(sizeof(NAME)-1)*9,50,3,0xff70d0ff,NAME); }
#endif
