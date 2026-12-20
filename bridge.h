// SPDX-License-Identifier: MIT
// Small, session-scoped Objective-C bridge. Only integer/pointer argument registers.
// The isolated worker owns one session. Objects are reclaimed on worker exit.
typedef struct Object Object;
typedef void (*Action)(Object *,const char *,Object *);
enum Kind { ROOT, STRING, ARRAY, DICT, WINDOW, LABEL, IMAGE, IMAGE_VIEW, BUTTON, CUSTOM };
static const char *const classes[]={"NSObject","NSString","NSArray","NSDictionary","UIWindow",
    "UILabel","UIImage","UIImageView","UIButton"};
struct Object {
    enum Kind kind;
    int is_class;
    Object *isa, *target, *value, *key;
    const char *selector;
    char text[256];
    Object *items[16];
    unsigned count;
    struct { const char *name; Action imp; } methods[8];
};
static Object types[CUSTOM], pool[4096], *window;
static unsigned allocated;
static int unsupported;
static Object *make(enum Kind k){
    if(allocated>=4096){unsupported=1;return NULL;}
    Object *o=&pool[allocated++];
    o->kind=k;
    return o;
}
static Object *allocate_class(Object *parent,const char *name,uintptr_t extra){
    if(parent!=types+ROOT || !name || extra) return NULL;
    Object *o=make(CUSTOM);
    if(o) o->is_class=1;
    return o;
}
static void register_class(Object *cls){ (void)cls; }
static int add_method(Object *cls,const char *sel,Action imp,const char *encoding){
    if(!cls || !cls->is_class || cls->kind!=CUSTOM || cls->count>=8 || strcmp(encoding,"v@:@")) return 0;
    cls->methods[cls->count].name=sel;
    cls->methods[cls->count++].imp=imp;
    return 1;
}
static uintptr_t message(Object *self,const char *sel,uintptr_t a,uintptr_t b,uintptr_t c){
    if(!self) return 0;
    Object *arg=(Object*)a;
    enum Kind k=self->kind;
#define IS(name) (!strcmp(sel,name))
    if(IS("class")) return (uintptr_t)(self->is_class?self:self->isa);
    if(self->is_class){
        Object *o=make(k);
        if(!o) return 0;
        o->isa=self;
        if(IS("new") || IS("alloc")) return (uintptr_t)o;
        if(k==STRING && IS("stringWithUTF8String:") && a){
            if(strlen((char*)a)>=sizeof o->text){unsupported=1;return 0;}
            memcpy(o->text,(char*)a,strlen((char*)a)+1);
        } else if(k==IMAGE && IS("systemImageNamed:")) o->value=arg;
        else if(k==ARRAY && IS("arrayWithObjects:count:") && b<=16){
            if(b) memcpy(o->items,(void*)a,b*sizeof(Object*));
            o->count=b;
        } else if(k==DICT && IS("dictionaryWithObject:forKey:")){
            o->value=arg; o->key=(Object*)b; o->count=1;
        } else { unsupported=1; return 0; }
        return (uintptr_t)o;
    }
    if(IS("init") || IS("retain") || IS("autorelease")) return (uintptr_t)self;
    if(IS("release")) return 0;
    if(k==STRING && IS("UTF8String")) return (uintptr_t)self->text;
    if(k==STRING && IS("length")){
        unsigned n=0;
        for(const byte *p=(byte*)self->text;*p;p++)
            if((*p&192)!=128) n+=1+(*p>=240);
        return n;
    }
    if((k==DICT || k==ARRAY) && IS("count")) return self->count;
    if(k==ARRAY && IS("objectAtIndex:")) return a<self->count?(uintptr_t)self->items[a]:0;
    if(k==DICT && IS("objectForKey:")) return arg && self->key &&
        !strcmp(arg->text,self->key->text)?(uintptr_t)self->value:0;
    if(k==WINDOW && IS("addSubview:") && self->count<16) self->items[self->count++]=arg;
    else if(k==WINDOW && IS("makeKeyAndVisible")) window=self;
    else if((k==LABEL && IS("setText:")) || (k==IMAGE_VIEW && IS("setImage:")) ||
            (k==BUTTON && IS("setTitle:forState:") && b==0)) self->value=arg;
    else if(k==BUTTON && IS("addTarget:action:forControlEvents:") && c==64){
        self->target=arg; self->selector=(const char*)b;
    } else unsupported=1;
    return 0;
#undef IS
}
static uintptr_t resolve(const char *sym){
    if(!strcmp(sym,"_puts")) return (uintptr_t)line;
    if(!strcmp(sym,"_strlen")) return (uintptr_t)strlen;
    if(!strcmp(sym,"_strcmp")) return (uintptr_t)strcmp;
    if(!strcmp(sym,"_objc_msgSend")) return (uintptr_t)message;
    if(!strcmp(sym,"_objc_allocateClassPair")) return (uintptr_t)allocate_class;
    if(!strcmp(sym,"_objc_registerClassPair")) return (uintptr_t)register_class;
    if(!strcmp(sym,"_class_addMethod")) return (uintptr_t)add_method;
    for(int k=0;k<CUSTOM;k++){
        char name[64];
        snprintf(name,sizeof name,"_OBJC_CLASS_$_%s",classes[k]);
        if(!strcmp(sym,name)){
            types[k].kind=k;
            types[k].is_class=1;
            return (uintptr_t)&types[k];
        }
    }
    return 0;
}
// UI snapshots contain plain text, numeric indices and fixed image names only.
static const char *snapshot(void){
    if(unsupported || !window) return "Не поддерживается вызов Objective-C или исчерпан лимит объектов.";
    used=0; line("MPUI1");
    for(unsigned i=0;i<window->count;i++){
        Object *o=window->items[i];
        if(!o) return "Пустой элемент окна.";
        Object *v=o->value;
        if(o->kind==IMAGE_VIEW && v) v=v->value;
        char buf[288];
        snprintf(buf,sizeof buf,"%c%02u %s",o->kind==BUTTON?'B':o->kind==IMAGE_VIEW?'I':'L',i,v?v->text:"");
        for(char *p=buf;*p;p++) if(*p=='\n' || *p=='\r') *p=' ';
        line(buf);
    }
    return output;
}
static const char *tap(unsigned index){
    if(!window || index>=window->count) return "Нет такой кнопки.";
    Object *button=window->items[index];
    if(button && button->kind==BUTTON && button->target && button->selector){
        Object *cls=button->target->isa;
        if(cls && cls->kind==CUSTOM){
            for(unsigned i=0;i<cls->count;i++){
                if(!strcmp(cls->methods[i].name,button->selector)){
                    cls->methods[i].imp(button->target,button->selector,button);
                    return snapshot();
                }
            }
        }
    }
    return "Действие кнопки недоступно.";
}
