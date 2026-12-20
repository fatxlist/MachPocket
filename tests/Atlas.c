// SPDX-License-Identifier: MIT
typedef struct {double x,y,w,h;} Rect;
extern int large(void);
extern void *CFStringCreateWithCString(void *,const char *,unsigned);
extern long CFStringGetLength(void *);
extern unsigned char CFStringGetCString(void *,char *,long,unsigned);
extern void CFRelease(void *);
extern void *CGColorSpaceCreateDeviceRGB(void);
extern void CGColorSpaceRelease(void *);
extern void *CGBitmapContextCreate(void *,unsigned long,unsigned long,unsigned long,unsigned long,void *,unsigned);
extern unsigned char *CGBitmapContextGetData(void *);
extern void CGContextSetRGBFillColor(void *,double,double,double,double);
extern void CGContextFillRect(void *,Rect);
extern void CGContextClearRect(void *,Rect);
extern void CGContextRelease(void *);
extern int puts(const char *);
int main(void){
    void *s=CFStringCreateWithCString(0,"Atlas 🌍",0x08000100);
    char out[32];
    if(!s || CFStringGetLength(s)!=8 || !CFStringGetCString(s,out,sizeof out,0x08000100)) return 1;
    puts(out);
    CFRelease(s);
    void *space=CGColorSpaceCreateDeviceRGB();
    void *c=CGBitmapContextCreate(0,4,4,8,16,space,1);
    CGColorSpaceRelease(space);
    if(!c) return 2;
    CGContextSetRGBFillColor(c,1,0,0,1);
    CGContextFillRect(c,(Rect){-1,0,3,2});
    CGContextSetRGBFillColor(c,0,0,1,0.5);
    CGContextFillRect(c,(Rect){0,0,1,1});
    CGContextClearRect(c,(Rect){1,0,1,1});
    unsigned char *p=CGBitmapContextGetData(c);
    if(!p || p[0] || p[32]!=255 || p[48]!=127 || p[50]!=128 || p[51]!=255 || p[55]) return 3;
    CGContextRelease(c);
    return large();
}
