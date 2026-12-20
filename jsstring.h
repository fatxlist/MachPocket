// SPDX-License-Identifier: MIT
// JSStringRef subset. No JS contexts or script evaluation.
#define JSC_PATH "/System/Library/Frameworks/JavaScriptCore.framework/JavaScriptCore"
typedef struct { size_t refs, length; uint16_t chars[]; } PocketString;
static PocketString *js_new(const uint16_t *src,size_t count){
    if(count>(1u<<20)) return NULL;
    PocketString *s=raw_storage(sizeof(*s)+2*count,15);
    if(!s) return NULL;
    s->refs=1;
    s->length=count;
    if(src && count) memcpy(s->chars,src,2*count);
    return s;
}
static PocketString *js_utf8(const char *text){
    if(!text) return NULL;
    const byte *p=(const byte*)text;
    PocketString *s=js_new(NULL,strlen(text));
    if(!s) return NULL;
    size_t i=0;
    while(*p){
        u32 v=*p++;
        if(v>=128){
            if(v<194 || v>244) goto invalid;
            unsigned n=v<224?1:v<240?2:3;
            v&=63u>>n;
            for(unsigned k=0;k<n;k++){
                if((*p&192)!=128) goto invalid;
                v=(v<<6)|(*p++&63);
            }
            if((n==2 && v<2048) || (n==3 && v<65536) || v>0x10ffff ||
               (v>=0xd800 && v<=0xdfff)) goto invalid;
        }
        if(v>65535){
            v-=65536;
            s->chars[i++]=0xd800+(v>>10);
            v=0xdc00+(v&1023);
        }
        s->chars[i++]=(uint16_t)v;
    }
    s->length=i;
    return s;
invalid:
    free(s);
    return NULL;
}
static PocketString *js_hold(PocketString *s){if(s) s->refs++;return s;}
static void js_drop(PocketString *s){if(s && !--s->refs) free(s);}
static size_t js_length(PocketString *s){return s->length;}
static size_t js_capacity(PocketString *s){return 3*s->length+1;}
static const uint16_t *js_chars(PocketString *s){return s->chars;}
static _Bool js_equal(PocketString *a,PocketString *b){
    return a==b || (a && b && a->length==b->length && !memcmp(a->chars,b->chars,2*a->length));
}
static _Bool js_equal_utf8(PocketString *a,const char *b){
    PocketString *temp=js_utf8(b);
    _Bool same=temp && js_equal(a,temp);
    js_drop(temp);
    return same;
}
static size_t js_copy(PocketString *s,char *dst,size_t cap){
    if(!cap || !dst) return 0;
    size_t used=0;
    for(size_t i=0;i<s->length;i++){
        u32 v=s->chars[i];
        if(v>=0xd800 && v<=0xdfff){
            if(v<0xdc00 && i+1<s->length && (s->chars[i+1]&0xfc00)==0xdc00)
                v=65536+((v-0xd800)<<10)+(s->chars[++i]&1023);
            else v=0xfffd;
        }
        unsigned n=v<128?1:v<2048?2:v<65536?3:4;
        if(cap-used<=n) break;
        for(unsigned k=n-1;k;k--){dst[used+k]=(char)(128|(v&63));v>>=6;}
        dst[used]=(char)(v|(n==1?0:n==2?192:n==3?224:240));
        used+=n;
    }
    dst[used]=0;
    return used+1;
}
static uintptr_t js_symbol(const char *sym){
#define JS(name,fn) if(!strcmp(sym,"_JSString" #name)) return (uintptr_t)fn
    JS(CreateWithUTF8CString,js_utf8);
    JS(CreateWithCharacters,js_new);
    JS(Retain,js_hold);
    JS(Release,js_drop);
    JS(GetLength,js_length);
    JS(GetCharactersPtr,js_chars);
    JS(GetMaximumUTF8CStringSize,js_capacity);
    JS(GetUTF8CString,js_copy);
    JS(IsEqual,js_equal);
    JS(IsEqualToUTF8CString,js_equal_utf8);
#undef JS
    return 0;
}
