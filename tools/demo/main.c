/* Original homebrew demo for Quill and Cell's emulator tests and store art. Public domain (CC0).
   Drives VDP1 (polygons), VDP2 (bitmap background), SCSP (tones), SMPC (pads), BIOS backup RAM. */
typedef unsigned char u8; typedef unsigned short u16; typedef unsigned int u32; typedef short s16; typedef int s32;
#ifndef SCENE
#define SCENE 0
#endif
#ifndef TITLE
#define TITLE "TEST DISC"
#endif
#ifndef DISCNO
#define DISCNO 0
#endif
#define V2(o) (*(volatile u16*)(0x25F80000+(o)))
#define V1(o) (*(volatile u16*)(0x25D00000+(o)))
#define VRAM2 ((volatile u16*)0x25E00000)
#define VRAM1 ((volatile u16*)0x25C00000)
#define SMPC(o) (*(volatile u8*)(0x20100000+(o)))
#define SND16(o) (*(volatile u16*)(0x25A00000+(o)))
#define RGB(r,g,b) (0x8000|((b)<<10)|((g)<<5)|(r))
#include "font.h"
static s16 sn[256];
static void mksin(void){ s32 i; for(i=0;i<256;i++){ s32 x=i&127; s32 p=x*(128-x); /* parabola */ s32 v=(p*256)/4096; sn[i]=(i&128)?-v:v; } }
#define SIN(a) sn[(a)&255]
#define COS(a) sn[((a)+64)&255]
static u32 rs=0x1234567; static u32 rnd(void){ rs^=rs<<13; rs^=rs>>17; rs^=rs<<5; return rs; }
static u32 pad(void){ /* INTBACK direct */
  static u32 last=0xFFFF; s32 t;
  SMPC(0x7D)=0; SMPC(0x7F)=0;
  while(SMPC(0x63)&1); SMPC(0x63)=1; SMPC(0x01)=0; SMPC(0x03)=8; SMPC(0x05)=0xF0; SMPC(0x1F)=0x10;
  for(t=0;t<60000 && (SMPC(0x63)&1);t++);
  if((SMPC(0x21)&0xF0)==0xF0 && (SMPC(0x23)&0x0F)>=2) last=(SMPC(0x25)<<8)|SMPC(0x27);
  SMPC(0x01)=0x40;
  return (~last)&0xFFFF; }
static void vb(void){ while(V2(4)&8); while(!(V2(4)&8)); }
static void px(s32 x,s32 y,u16 c){ if((u32)x<320&&(u32)y<224) VRAM2[y*512+x]=c; }
static void rect(s32 x,s32 y,s32 w,s32 h,u16 c){ s32 i,j; for(j=0;j<h;j++) for(i=0;i<w;i++) px(x+i,y+j,c); }
static void text(s32 x,s32 y,const char*s,u16 c,s32 z){ s32 i,j,k,l; for(;*s;s++,x+=6*z){ const u8*g=font[(*s)-32]; for(i=0;i<5;i++) for(j=0;j<7;j++) if(g[i]>>j&1) for(k=0;k<z;k++)for(l=0;l<z;l++) px(x+i*z+k,y+j*z+l,c);} }
static s32 slen(const char*s){ s32 n=0; while(*s++) n++; return n; }
static s32 lerp(s32 a,s32 b,s32 t,s32 m){ return a+(b-a)*t/m; }
static void sky(s32 r0,s32 g0,s32 b0,s32 r1,s32 g1,s32 b1,s32 h){ s32 x,y; for(y=0;y<h;y++) for(x=0;x<320;x++){ s32 d=((x^y)&1)*4+((y&1)*2); s32 r=lerp(r0*8,r1*8,y,h)+d,g=lerp(g0*8,g1*8,y,h)+d,b=lerp(b0*8,b1*8,y,h)+d; r>>=3;g>>=3;b>>=3; if(r>31)r=31;if(g>31)g=31;if(b>31)b=31; px(x,y,RGB(r,g,b)); } }
static void disc(s32 cx,s32 cy,s32 r,u16 c){ s32 x,y; for(y=-r;y<=r;y++)for(x=-r;x<=r;x++) if(x*x+y*y<=r*r) px(cx+x,cy+y,c); }
/* VDP1 list */
static s32 n1; static volatile u16* c1;
static void v1begin(void){ n1=0; c1=VRAM1; c1[0]=9; c1[10]=319; c1[11]=223; c1+=16; c1[0]=8; c1[6]=0;c1[7]=0;c1[10]=319;c1[11]=223; c1+=16; c1[0]=10; c1[6]=0; c1[7]=0; c1+=16; }
static void quad(s32 ax,s32 ay,s32 bx,s32 by,s32 cx,s32 cy,s32 dx,s32 dy,u16 col){ if(n1>420) return; n1++; c1[0]=4; c1[1]=0; c1[2]=0xC0; c1[3]=col; c1[6]=ax;c1[7]=ay;c1[8]=bx;c1[9]=by;c1[10]=cx;c1[11]=cy;c1[12]=dx;c1[13]=dy; c1+=16; }
static void v1end(void){ c1[0]=0x8000; }
static u16 shade(s32 r,s32 g,s32 b,s32 l){ r=r*l>>8;g=g*l>>8;b=b*l>>8; if(r>31)r=31;if(g>31)g=31;if(b>31)b=31;if(r<0)r=0;if(g<0)g=0;if(b<0)b=0; return RGB(r,g,b); }
/* boxes with painter sort */
typedef struct { s32 x,y,z,sx,sy,sz; s32 ry,rx; u8 r,g,b; } Box;
typedef struct { s16 v[8]; u16 c; s32 z; } Face;
static Face faces[430]; static s32 nf; static s32 camx,camy,camz,camp;
static const u8 fi[6][4]={{0,1,3,2},{5,4,6,7},{4,0,2,6},{1,5,7,3},{4,5,1,0},{2,3,7,6}};
static const s16 fl[6]={215,150,175,200,256,95};
static s32 proj(s32 x,s32 y,s32 z,s16*o,s32*oz){ s32 yy,zz; x-=camx;y-=camy;z-=camz; yy=(y*COS(camp)-z*SIN(camp))>>8; zz=(z*COS(camp)+y*SIN(camp))>>8; if(zz<40) return 0; o[0]=160+x*220/zz; o[1]=112-yy*220/zz; *oz=zz; return 1; }
static void box(const Box*b){ s16 p[8][2]; s32 z[8],i,ok=1; for(i=0;i<8;i++){ s32 x=(i&1)?b->sx:-b->sx,y=(i&2)?-b->sy:b->sy,w=(i&4)?b->sz:-b->sz,t; t=(y*COS(b->rx)-w*SIN(b->rx))>>8; w=(w*COS(b->rx)+y*SIN(b->rx))>>8; y=t; t=(x*COS(b->ry)+w*SIN(b->ry))>>8; w=(w*COS(b->ry)-x*SIN(b->ry))>>8; x=t; ok&=proj(b->x+x,b->y+y,b->z+w,p[i],&z[i]); }
 if(!ok) return; for(i=0;i<6;i++){ const u8*f=fi[i]; s32 a=(p[f[1]][0]-p[f[0]][0])*(p[f[2]][1]-p[f[0]][1])-(p[f[1]][1]-p[f[0]][1])*(p[f[2]][0]-p[f[0]][0]); s32 k; if(a<=0||nf>=430) continue; { s32 bad=0; for(k=0;k<4;k++) if(p[f[k]][0]<-900||p[f[k]][0]>1200||p[f[k]][1]<-900||p[f[k]][1]>1100) bad=1; if(bad) continue; } { Face*q=&faces[nf++]; q->z=0; for(k=0;k<4;k++){ q->v[k*2]=p[f[k]][0]; q->v[k*2+1]=p[f[k]][1]; q->z+=z[f[k]]; } q->c=shade(b->r,b->g,b->b,fl[i]); } } }
static void bx(s32 x,s32 y,s32 z,s32 sx,s32 sy,s32 sz,s32 ry,s32 rx,s32 r,s32 g,s32 b){ Box q; q.x=x;q.y=y;q.z=z;q.sx=sx;q.sy=sy;q.sz=sz;q.ry=ry;q.rx=rx;q.r=r;q.g=g;q.b=b; box(&q); }
static void flush(void){ static u16 idx[430]; s32 g,i,j; for(i=0;i<nf;i++) idx[i]=i; for(g=nf/2;g>0;g/=2) for(i=g;i<nf;i++){ u16 t=idx[i]; for(j=i;j>=g&&faces[idx[j-g]].z<faces[t].z;j-=g) idx[j]=idx[j-g]; idx[j]=t; } for(i=0;i<nf;i++){ Face*f=&faces[idx[i]]; quad(f->v[0],f->v[1],f->v[2],f->v[3],f->v[4],f->v[5],f->v[6],f->v[7],f->c); } nf=0; }
/* SCSP: slot 0..3, 16-sample square/triangle waves in sound RAM */
static void snd(void){ s32 i; SMPC(0x1F)=0x07; /* sound off */ for(i=0;i<100000;i++) __asm__("nop"); SND16(0x100400)=0x020F; for(i=0;i<32;i++){ s32 v=(i<16)?(i*3000-24000):((31-i)*3000-24000); SND16(0x1000+i*2)=v; } }
static void note(s32 slot,s32 oct,s32 fns,s32 vol){ u32 b=0x100000+slot*0x20; SND16(b)=0x1000; SND16(b+2)=0x1000; SND16(b+4)=0; SND16(b+6)=32; SND16(b+8)=0x001F|(8<<6); SND16(b+10)=0x0010|(6<<0); SND16(b+12)=vol; SND16(b+16)=((oct&15)<<11)|fns; SND16(b+22)=0xE000|0; SND16(b)=0x1820; }
static const u16 fnt[8]={0,125,266,342,512,696,0,125}; 
/* Backup memory through the standard BIOS calls: counts how often this disc was started */
typedef struct { char name[12]; char comment[11]; u8 lang; u32 date; u32 size; u16 blocks; } BupDir;
#define BUPV (*(volatile u32*)0x06000354)
#define BUPF(n) (*(volatile u32*)(BUPV+(n)*4))
static u32 bupwork[2048], buplib[4096]; static u16 bupconf[6];
static s32 boots(void){ static u32 data[8]; static BupDir d; s32 i; const char*n="ORBITDEMO_1",*c="BOOT COUNT"; u32 v=0;
 ((void(*)(u32*,u32*,u16*))(*(volatile u32*)0x06000358))(buplib,bupwork,bupconf);
 if(((s32(*)(u32,const char*,u32*))BUPF(5))(0,n,data)==0) v=data[0]; v++; data[0]=v; data[1]=0x4F524249;
 for(i=0;i<11;i++) d.name[i]=n[i]; d.name[11]=0; for(i=0;i<10;i++) d.comment[i]=c[i]; d.comment[10]=0; d.lang=1; d.date=0x1A00000; d.size=32; d.blocks=0;
 i=((s32(*)(u32,BupDir*,u32*,u32))BUPF(4))(0,&d,data,0); return i?-i:(s32)v; }
static void hud(void){ s32 w=slen(TITLE)*12; rect(0,0,320,20,RGB(3,2,6)); text(8,3,TITLE,RGB(31,29,22),2); (void)w; }
static void bg(void);
static void scene(s32 t,u32 k);
int main(void){ s32 t=0; u32 k; mksin();
  V2(0)=0; V2(0x0E)=0x1000; /* RGB555 CRAM mode1 */ V2(0x10)=0x4444; V2(0x12)=0x4444; V2(0x14)=0x4444; V2(0x16)=0x4444; V2(0x18)=0x4444;V2(0x1A)=0x4444;V2(0x1C)=0x4444;V2(0x1E)=0x4444;
  V2(0x20)=0x0101; V2(0x28)=0x0032; /* NBG0 bitmap, 32K, 512x256 */ V2(0x2C)=0; V2(0x3C)=0; V2(0x70)=0;V2(0x72)=0;V2(0x74)=0;V2(0x76)=0; V2(0x78)=1;V2(0x7A)=0;V2(0x7C)=1;V2(0x7E)=0; V2(0xAC)=0;V2(0xAE)=0; V2(0xE0)=0x0020; V2(0xF0)=0x0606;V2(0xF2)=0x0606;V2(0xF4)=0x0606;V2(0xF6)=0x0606; V2(0xF8)=0x0002; V2(0xEC)=0;
  { s32 i; for(i=0;i<512*256;i++) VRAM2[i]=RGB(0,0,0); }
  bg(); hud(); snd();
#if SCENE==0
  { static char m[12]="SAVES  00"; s32 n=boots(); if(n<0){ m[6]='-'; n=-n; } m[7]='0'+n/10%10; m[8]='0'+n%10; text(200,3,m,RGB(18,31,20),2); }
#endif
  V1(0)=0; V1(2)=0; V1(4)=2; V1(6)=0; V1(8)=0; V1(10)=(319>>3)<<9|223; v1begin(); v1end();
  V2(0)=0x8000;
  { s32 score=0; (void)score; }
  for(;;){ vb(); k=pad(); v1begin(); scene(t,k); flush(); v1end(); if((t&15)==0){ static const u8 tune[16]={0,2,4,2,5,4,2,0,1,3,5,3,4,2,1,0}; s32 q=tune[(t>>4)&15]; note(0,-1,fnt[q],0x28); if((t&63)==0) note(1,-3,fnt[tune[(t>>6)&15]],0x20); } if((k>>8&0x70)) note(2,1,fnt[4],0x30); t++; } }
#include "scenes.h"
