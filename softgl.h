// SPDX-License-Identifier: MIT
// Small RGBA8 framebuffer for diagnostic programs. Never mix driver and CPU state.
// op 0 creates a session, 1 clears a rectangle, 2 reads RGBA8 bytes.
static int (*pixel_call)(int,int,int,int,int,uint32_t,void*);
static struct {
    unsigned char pixels[64][64][4],color[4];
    int scissor,x,y,w,h;
    unsigned error;
} raster={.w=64,.h=64};
static void soft_error(unsigned e){if(!raster.error) raster.error=e;}
static unsigned soft_get(void){unsigned e=raster.error;raster.error=0;return e;}
static unsigned char channel8(float f){
    return !(f>0)?0:f>=1?255:(unsigned char)(f*255+0.5f);
}
static void soft_color(float r,float g,float b,float a){
    unsigned char c[]={channel8(r),channel8(g),channel8(b),channel8(a)};
    memcpy(raster.color,c,4);
}
static void soft_enable(unsigned cap){
    if(cap==0xc11) raster.scissor=1; else soft_error(0x500);
}
static void soft_disable(unsigned cap){
    if(cap==0xc11) raster.scissor=0; else soft_error(0x500);
}
static void soft_scissor(int x,int y,int w,int h){
    if(w<0 || h<0){soft_error(0x501);return;}
    raster.x=x;raster.y=y;raster.w=w;raster.h=h;
}
static void soft_viewport(int x,int y,int w,int h){
    // GL viewport affects drawing, never clears or pixel reads.
    (void)x;(void)y;
    if(w<0 || h<0) soft_error(0x501);
}
static void soft_clear(unsigned mask){
    if(mask&~0x4500u){soft_error(0x501);return;}
    if(!(mask&0x4000)) return;
    if(pixel_call){
        int x=0,y=0,w=64,h=64;
        if(raster.scissor){
            x=raster.x<0?0:raster.x;
            y=raster.y<0?0:raster.y;
            int64_t right=(int64_t)raster.x+raster.w,top=(int64_t)raster.y+raster.h;
            if(x>=64 || y>=64 || right<=x || top<=y) return;
            w=(right>64?64:(int)right)-x;
            h=(top>64?64:(int)top)-y;
        }
        uint32_t color;
        memcpy(&color,raster.color,4);
        if(!pixel_call(1,x,y,w,h,color,NULL)) soft_error(0x502);
        return;
    }
    for(int y=0;y<64;y++) for(int x=0;x<64;x++){
        if(raster.scissor && (x<raster.x || y<raster.y ||
           x>=(int64_t)raster.x+raster.w || y>=(int64_t)raster.y+raster.h)) continue;
        memcpy(raster.pixels[y][x],raster.color,4);
    }
}
static void soft_read(int x,int y,int w,int h,unsigned format,unsigned type,void *dst){
    if(format!=0x1908 || type!=0x1401){soft_error(0x500);return;}
    if(x<0 || y<0 || w<0 || h<0 || x>64-w || y>64-h){soft_error(0x501);return;}
    if(!w || !h) return;
    if(!dst){soft_error(0x502);return;}
    if(pixel_call){
        if(!pixel_call(2,x,y,w,h,0,dst)) soft_error(0x502);
        return;
    }
    for(int row=0;row<h;row++)
        memcpy((unsigned char*)dst+row*w*4,raster.pixels[y+row][x],w*4);
}
static uintptr_t soft_symbol(const char *s){
#define SOFT(name,fn) if(!strcmp(s,"_gl" #name)) return (uintptr_t)fn
    SOFT(Clear,soft_clear);
    SOFT(ClearColor,soft_color);
    SOFT(Viewport,soft_viewport);
    SOFT(Scissor,soft_scissor);
    SOFT(Enable,soft_enable);
    SOFT(Disable,soft_disable);
    SOFT(ReadPixels,soft_read);
    SOFT(GetError,soft_get);
#undef SOFT
    return 0;
}
