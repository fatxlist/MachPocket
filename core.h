// SPDX-License-Identifier: MIT
// A narrow CoreFoundation/NSString bridge and DeviceRGB bitmap contexts.
#define CF_PATH "/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation"
#define CG_PATH "/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics"
#define UTF8_ENCODING 0x08000100u
static Object *cf_create(void *allocator,const char *s,u32 encoding){
    if(allocator || !s || encoding!=UTF8_ENCODING || strlen(s)>=sizeof pool[0].text) return NULL;
    PocketString *checked=js_utf8(s);
    if(!checked) return NULL;
    js_drop(checked);
    Object *o=make(STRING);
    if(o){o->isa=&types[STRING];memcpy(o->text,s,strlen(s)+1);}
    return o;
}
static intptr_t cf_length(Object *o){return message(o,"length",0,0,0);}
static unsigned char cf_copy(Object *o,char *dst,intptr_t capacity,u32 encoding){
    if(!o || !dst || encoding!=UTF8_ENCODING || capacity<=0) return 0;
    const char *s=text_of(o);
    size_t n=strlen(s);
    if(n>=(size_t)capacity) return 0;
    memcpy(dst,s,n+1);
    return 1;
}
static uintptr_t cf_symbol(const char *sym){
    if(!strcmp(sym,"_CFStringCreateWithCString")) return (uintptr_t)cf_create;
    if(!strcmp(sym,"_CFStringGetCString")) return (uintptr_t)cf_copy;
    if(!strcmp(sym,"_CFStringGetLength")) return (uintptr_t)cf_length;
    if(!strcmp(sym,"_CFRetain")) return (uintptr_t)retain;
    if(!strcmp(sym,"_CFRelease")) return (uintptr_t)release;
    if(!strcmp(sym,"___CFConstantStringClassReference")) return (uintptr_t)&constant_class;
    return 0;
}

typedef struct {double x,y,w,h;} Rect;
typedef struct {byte *data;size_t w,h,stride;byte color[4];int owns;} Canvas;
static int device_rgb;
static void *rgb_create(void){return &device_rgb;}
static void rgb_release(void *space){(void)space;}
static Canvas *bitmap(void *data,size_t w,size_t h,size_t bits,size_t stride,void *space,u32 info){
    // 8-bit premultiplied RGBA, default or 32-bit big-endian byte order.
    if(!w || !h || w>4096 || h>4096 || bits!=8 || space!=&device_rgb ||
       (info!=1 && info!=0x4001)) return NULL;
    if(!stride && !data) stride=w*4;
    if(stride<w*4 || stride>(16u<<20)/h) return NULL;
    Canvas *c=raw_storage(sizeof(Canvas),15);
    if(!c) return NULL;
    *c=(Canvas){data,w,h,stride,{0,0,0,255},!data};
    if(!data){
        c->data=raw_storage(h*stride,15);
        if(!c->data){free(c);return NULL;}
        memset(c->data,0,h*stride);
    }
    return c;
}
static void canvas_release(Canvas *c){if(c){if(c->owns) free(c->data);free(c);}}
static void *pixels(Canvas *c){return c?c->data:NULL;}
static double clamp(double v){return !(v>0)?0:v>1?1:v;}
static void fill_color(Canvas *c,double r,double g,double b,double a){
    a=clamp(a)*255;
    c->color[0]=(byte)(clamp(r)*a+0.5);
    c->color[1]=(byte)(clamp(g)*a+0.5);
    c->color[2]=(byte)(clamp(b)*a+0.5);
    c->color[3]=(byte)(a+0.5);
}
static size_t clip(double v,size_t limit){return !(v>0)?0:v>=limit?limit:(size_t)(v+0.5);}
static void paint(Canvas *c,Rect rect,int clear){
    if(rect.w<0){rect.x+=rect.w;rect.w=-rect.w;}
    if(rect.h<0){rect.y+=rect.h;rect.h=-rect.h;}
    size_t x0=clip(rect.x,c->w),x1=clip(rect.x+rect.w,c->w);
    size_t y0=clip(rect.y,c->h),y1=clip(rect.y+rect.h,c->h);
    for(size_t y=y0;y<y1;y++){
        byte *row=c->data+(c->h-1-y)*c->stride;
        for(size_t x=x0;x<x1;x++)
            for(unsigned k=0;k<4;k++){
                byte *p=row+4*x+k;
                *p=clear?0:c->color[k]+(*p*(255-c->color[3])+127)/255;
            }
    }
}
static void fill_rect(Canvas *c,Rect rect){paint(c,rect,0);}
static void clear_rect(Canvas *c,Rect rect){paint(c,rect,1);}
static uintptr_t cg_symbol(const char *sym){
#define CG(name,fn) if(!strcmp(sym,"_CG" #name)) return (uintptr_t)fn
    CG(ColorSpaceCreateDeviceRGB,rgb_create);
    CG(ColorSpaceRelease,rgb_release);
    CG(BitmapContextCreate,bitmap);
    CG(BitmapContextGetData,pixels);
    CG(ContextSetRGBFillColor,fill_color);
    CG(ContextFillRect,fill_rect);
    CG(ContextClearRect,clear_rect);
    CG(ContextRelease,canvas_release);
#undef CG
    return 0;
}
