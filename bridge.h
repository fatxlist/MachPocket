// SPDX-License-Identifier: MIT
// Small, session-scoped Objective-C bridge. Only integer/pointer argument registers.
// The isolated worker owns one session. Objects are reclaimed on worker exit.
typedef struct Object Object;
typedef void (*Action)(Object *,const char *,Object *);
enum Kind { ROOT, STRING, ARRAY, DICT, WINDOW, LABEL, IMAGE, IMAGE_VIEW, BUTTON, CONTROLLER, VIEW, APP, NUMBER, DEFAULTS, FILES, FIELD, RESPONDER, CUSTOM };
static const char *const classes[]={"NSObject","NSString","NSArray","NSDictionary","UIWindow",
    "UILabel","UIImage","UIImageView","UIButton","UIViewController","UIView","UIApplication","NSNumber","NSUserDefaults","NSFileManager","UITextField","UIResponder"};
struct Object {
    // Reserve the first 256 bytes for compiler-generated instance offsets.
    Object *guest_isa;
    byte ivars[248];
    Object *raw_class, *parent;
    int loaded;
    int disabled,hidden,interaction_off,selected;
    Object *selected_title;
    intptr_t tag;
    unsigned references;
    enum Kind kind;
    int is_class;
    Object *isa, *target, *value, *key;
    const char *selector;
    char text[256];
    Object *items[16];
    unsigned count;
    struct { const char *name; Action imp; } methods[16];
};
static Object types[CUSTOM], pool[4096], *window;
static unsigned allocated;
static int bridge_error;
static char method_error[384];
static void reject_method(enum Kind k,const char *sel){
    if(!bridge_error)
        snprintf(method_error,sizeof method_error,"Unsupported method [%s %.160s]",
                 (unsigned)k<CUSTOM?classes[k]:"custom",sel);
    bridge_error=1;
}
static const char *bridge_reason(void){
    return method_error[0]?method_error:"Unsupported Objective-C call or object limit reached.";
}
static Object *registered[16], *root_controller;
static unsigned class_count;
static uintptr_t constant_class;
// Temporary storage for UTF-16 CFString literals. Preserve several arguments
// during a single call, including both operands of isEqualToString:.
static const char *utf8_literal(const byte *p,u64 length){
    static char slots[4][1024];
    static unsigned cursor;
    char *start=slots[cursor++%4],*dst=start;
    if(length>255){bridge_error=1;return "";}
    for(unsigned i=0;i<length;i++){
        u32 cp=half(p+2*i);
        if(cp>=0xd800 && cp<=0xdbff && i+1<length){
            u32 lo=half(p+2*i+2);
            if(lo>=0xdc00 && lo<=0xdfff){cp=0x10000+((cp-0xd800)<<10)+lo-0xdc00;i++;}
        }
        if(cp>=0xd800 && cp<=0xdfff) cp=0xfffd;
        if(cp<128){*dst++=cp;continue;}
        if(cp>=65536){*dst++=240|(cp>>18);*dst++=128|((cp>>12)&63);}
        else if(cp>=2048) *dst++=224|(cp>>12);
        else *dst++=192|(cp>>6);
        if(cp>=2048) *dst++=128|((cp>>6)&63);
        *dst++=128|(cp&63);
    }
    *dst=0;
    return start;
}
static const char *text_of(const Object *o){
    if(!o) return "";
    if(wide((const byte*)o)==(uintptr_t)&constant_class){
        if(word((const byte*)o+8)==0x7d0)
            return utf8_literal((const byte*)wide((const byte*)o+16),wide((const byte*)o+24));
        if(word((const byte*)o+8)!=0x7c8) {bridge_error=1;return "";}
        return (const char*)(uintptr_t)wide((const byte*)o+16);
    }
    return o->text;
}
static void log_string(Object *format){ line(text_of(format)); }
static void *pool_push(void){return NULL;}
static void pool_pop(void *token){(void)token;}

static Object *make(enum Kind k){
    if(allocated>=4096){bridge_error=1;return NULL;}
    Object *o=&pool[allocated++];
    o->kind=k; o->references=1;
    o->interaction_off=k==LABEL || k==IMAGE_VIEW;
    return o;
}
static int view_kind(enum Kind k){
    return k==VIEW || k==BUTTON || k==WINDOW || k==LABEL || k==IMAGE_VIEW || k==FIELD;
}
static Object *allocate_class(Object *parent,const char *name,uintptr_t extra){
    if(!name || extra) return NULL;
    int allowed=0;
    for(int i=0;i<CUSTOM;i++)
        if(parent==types+i && (i==ROOT || i==RESPONDER || i==CONTROLLER || view_kind(i))) allowed=1;
    if(!allowed) return NULL;
    Object *o=make(CUSTOM);
    if(o) {
        o->is_class=1; o->parent=parent;
        snprintf(o->text,sizeof o->text,"%s",name);
    }
    return o;
}
static void register_class(Object *cls){
    if(!cls || class_count==16){bridge_error=1;return;}
    registered[class_count++]=cls;
}
static Object *lookup(const char *name){
    for(unsigned i=0;i<class_count;i++) if(!strcmp(registered[i]->text,name)) return registered[i];
    for(int k=0;k<CUSTOM;k++) if(!strcmp(classes[k],name)) {
        types[k].kind=k; types[k].is_class=1;
        return &types[k];
    }
    return NULL;
}
static Object *normalize(Object *obj){
    for(unsigned i=0;i<class_count;i++)
        if(obj && registered[i]->raw_class==obj) return registered[i];
    return obj;
}
static int known_class(Object *cls){
    for(int k=0;k<CUSTOM;k++) if(cls==types+k) return 1;
    for(unsigned i=0;i<class_count;i++) if(cls==registered[i]) return 1;
    return 0;
}
static Object *superclass(Object *cls){
    cls=normalize(cls);
    if(!known_class(cls) || cls==types+ROOT) return NULL;
    if(cls->kind==CUSTOM) return cls->parent;
    if(view_kind(cls->kind) && cls->kind!=VIEW) return lookup("UIView");
    if(cls->kind==VIEW || cls->kind==CONTROLLER || cls->kind==APP) return lookup("UIResponder");
    return lookup("NSObject");
}
static Object *class_name(Object *cls){
    cls=normalize(cls);
    if(!known_class(cls)){bridge_error=1;return NULL;}
    Object *o=make(STRING);
    if(o) snprintf(o->text,sizeof o->text,"%s",cls->kind==CUSTOM?cls->text:classes[cls->kind]);
    return o;
}
// Session arena keeps returned and UI-referenced objects alive until worker exit.
static int owned(Object *o){
    uintptr_t base=(uintptr_t)pool,ptr=(uintptr_t)o;
    return ptr>=base && ptr-base<allocated*sizeof(Object) && (ptr-base)%sizeof(Object)==0;
}
static Object *retain(Object *o){if(owned(o)) o->references++; return o;}
static void release(Object *o){if(owned(o) && o->references) o->references--;}
static Object *pass_object(Object *o){return o;}
static void store_strong(Object **slot,Object *o){
    Object *old=*slot;
    *slot=retain(o);
    release(old);
}
static Object *application(void){
    static Object app={.kind=APP};
    return &app;
}
#include "defaults.h"
static Object *delegate_instance;
static int app_state=1;
static int notify_app(const char *name,int launch){
    if(!delegate_instance) return -1;
    Object *cls=delegate_instance->isa;
    for(unsigned i=0;i<cls->count;i++){
        if(strcmp(name,cls->methods[i].name)) continue;
        if(launch){
            signed char (*fn)(Object*,const char*,Object*,Object*);
            memcpy(&fn,&cls->methods[i].imp,sizeof fn);
            return !!fn(delegate_instance,cls->methods[i].name,application(),NULL);
        }
        cls->methods[i].imp(delegate_instance,cls->methods[i].name,application());
        return 1;
    }
    return -1;
}
static void lifecycle(unsigned event){
    if((event==250 || event==252) && !app_state){
        app_state=1;
        notify_app("applicationWillResignActive:",0);
        app_state=2;
        notify_app("applicationDidEnterBackground:",0);
    }
    if(event==251 && app_state){
        if(app_state==2) notify_app("applicationWillEnterForeground:",0);
        app_state=0;
        notify_app("applicationDidBecomeActive:",0);
    }
    if(event==252) notify_app("applicationWillTerminate:",0);
}
static int application_main(int argc,char **argv,Object *principal,Object *delegate){
    (void)argc; (void)argv; (void)principal;
    Object *cls=lookup(text_of(delegate)), *instance=make(CUSTOM);
    if(!cls || cls->kind!=CUSTOM || !instance){bridge_error=1;return 1;}
    instance->isa=cls; instance->guest_isa=cls->raw_class;
    delegate_instance=instance;
    if(!notify_app("application:willFinishLaunchingWithOptions:",1)) return 1;
    int ok=notify_app("application:didFinishLaunchingWithOptions:",1);
    if(ok<0) ok=notify_app("applicationDidFinishLaunching:",0);
    if(ok<0){bridge_error=1;return 1;}
    if(!ok) return 1;
    lifecycle(251);
    return 0;
}
static Object *object_class(Object *o){
    if(!o) return NULL;
    o=normalize(o);
    if(known_class(o)) return o;
    if(wide((byte*)o)==(uintptr_t)&constant_class) return lookup("NSString");
    if(!owned(o) && o!=application()) return NULL;
    return o->isa?o->isa:o->kind<CUSTOM?lookup(classes[o->kind]):NULL;
}
static const char *class_get_name(Object *cls){
    cls=normalize(cls);
    if(!known_class(cls)) return "";
    return cls->kind==CUSTOM?cls->text:classes[cls->kind];
}
static Object *from_string(Object *o){return lookup(text_of(o));}
static const char *sel_name(const char *s){return s?s:"<null selector>";}
static int sel_equal(const char *a,const char *b){return a==b || (a && b && !strcmp(a,b));}
static const char *register_selector(const char *s){
    static char names[128][128];
    static unsigned count;
    if(!s || strlen(s)>=128) return NULL;
    for(unsigned i=0;i<count;i++) if(!strcmp(names[i],s)) return names[i];
    if(count==128) return NULL;
    memcpy(names[count],s,strlen(s)+1);
    return names[count++];
}
static int add_method(Object *cls,const char *sel,Action imp,const char *encoding){
    if(!cls || !cls->is_class || cls->kind!=CUSTOM || cls->count>=8 || (strcmp(encoding,"v@:@") && strcmp(encoding,"c@:@@"))) return 0;
    cls->methods[cls->count].name=sel;
    cls->methods[cls->count++].imp=imp;
    return 1;
}
static uintptr_t dispatch_message(Object *self,const char *sel,uintptr_t a,uintptr_t b,uintptr_t c,int base);
static uintptr_t message(Object *self,const char *sel,uintptr_t a,uintptr_t b,uintptr_t c){
    return dispatch_message(self,sel,a,b,c,0);
}
static uintptr_t super_message(Object **info,const char *sel,uintptr_t a,uintptr_t b,uintptr_t c){
    if(!info || !owned(info[0]) || !info[0]->isa || info[0]->isa!=normalize(info[1])){
        bridge_error=1;return 0;
    }
    return dispatch_message(info[0],sel,a,b,c,1);
}
static uintptr_t alloc_object(Object *cls){return message(cls,"alloc",0,0,0);}
static uintptr_t alloc_init(Object *cls){return message((Object*)alloc_object(cls),"init",0,0,0);}
static uintptr_t dispatch_message(Object *self,const char *sel,uintptr_t a,uintptr_t b,uintptr_t c,int base){
    if(!self) return 0;
    self=normalize(self);
    Object *arg=(Object*)a;
    int literal=wide((const byte*)self)==(uintptr_t)&constant_class;
    if(!literal && !owned(self) && !known_class(self) && self!=application()){
        bridge_error=1;
        snprintf(method_error,sizeof method_error,"Unknown Objective-C class for %.160s",sel);
        return 0;
    }
    enum Kind k=literal?STRING:self->kind;
#define IS(name) (!strcmp(sel,name))
    if(!base && !literal && !self->is_class && self->isa && self->isa->kind==CUSTOM){
        Object *cls=self->isa;
        for(unsigned i=0;i<cls->count;i++){
            if(!strcmp(sel,cls->methods[i].name)){
                typedef uintptr_t (*Call)(Object*,const char*,uintptr_t,uintptr_t,uintptr_t);
                Call call;
                memcpy(&call,&cls->methods[i].imp,sizeof call);
                return call(self,sel,a,b,c);
            }
        }
    }
    if(IS("class")) return (uintptr_t)object_class(self);
    if(IS("isMemberOfClass:")) return object_class(self)==normalize(arg);
    if(IS("superclass")) return (uintptr_t)superclass(object_class(self));
    if(IS("isKindOfClass:")){
        for(Object *cls=object_class(self);cls;cls=superclass(cls)) if(cls==normalize(arg)) return 1;
        return 0;
    }
    if(!literal && self->is_class){
        if(k==APP && IS("sharedApplication")) return (uintptr_t)application();
        if((k==DEFAULTS && IS("standardUserDefaults")) || (k==FILES && IS("defaultManager"))){
            if(!self->value) self->value=make(k);
            return (uintptr_t)self->value;
        }
        if(k==STRING && (IS("stringWithContentsOfFile:") || (IS("stringWithContentsOfFile:encoding:error:") && b==4)))
            return (uintptr_t)read_record(find_record(arg,1,0));
        if(k==CUSTOM && self->parent && self->parent!=types+ROOT) k=self->parent->kind;
        Object *o=make(k);
        if(!o) return 0;
        o->isa=self; o->guest_isa=self->raw_class;
        if(IS("new")) return message(o,"init",0,0,0);
        if(IS("alloc") || (k==BUTTON && IS("buttonWithType:"))) return (uintptr_t)o;
        if(k==NUMBER && (IS("numberWithInt:") || IS("numberWithInteger:") || IS("numberWithBool:"))){
            o->tag=IS("numberWithInt:")?(int)a:IS("numberWithBool:")?!!(byte)a:(intptr_t)a;
            snprintf(o->text,sizeof o->text,"%ld",(long)o->tag);
        } else if(k==STRING && IS("stringWithUTF8String:") && a){
            if(strlen((char*)a)>=sizeof o->text){bridge_error=1;return 0;}
            memcpy(o->text,(char*)a,strlen((char*)a)+1);
        } else if(k==IMAGE && (IS("systemImageNamed:") || IS("imageNamed:"))) o->value=arg;
        else if(k==ARRAY && IS("arrayWithObjects:count:") && b<=16){
            if(b) memcpy(o->items,(void*)a,b*sizeof(Object*));
            o->count=b;
        } else if(k==DICT && IS("dictionaryWithObject:forKey:")){
            o->value=arg; o->key=(Object*)b; o->count=1;
        } else { reject_method(k,sel); return 0; }
        return (uintptr_t)o;
    }
    if(IS("init") || IS("retain") || IS("autorelease")) return (uintptr_t)self;
    if(IS("release")) return 0;
    if(k==APP && IS("delegate")) return (uintptr_t)delegate_instance;
    if(k==APP && IS("applicationState")) return app_state;
    if(k==APP && IS("keyWindow")) return (uintptr_t)window;
    if(k==CONTROLLER && IS("setTitle:")){self->key=arg;return 0;}
    if(k==CONTROLLER && IS("title")) return (uintptr_t)self->key;
    if(k==DEFAULTS) return preferences(sel,a,(Object*)b);
    if(k==FILES && IS("fileExistsAtPath:")) return find_record(arg,1,0)!=NULL;
    if(k==FILES && IS("removeItemAtPath:error:")) return erase_record(find_record(arg,1,0));
    if(k==STRING && (IS("writeToFile:atomically:") || (IS("writeToFile:atomically:encoding:error:") && c==4)))
        return put_record(arg,DOCUMENT,0,text_of(self));
    if(k==NUMBER && (IS("integerValue") || IS("intValue"))) return self->tag;
    if(k==NUMBER && IS("boolValue")) return self->tag!=0;
    if(k==NUMBER && IS("stringValue")){
        Object *str=make(STRING);
        if(str) memcpy(str->text,self->text,sizeof str->text);
        return (uintptr_t)str;
    }
    if(view_kind(k)){
        if(IS("setUserInteractionEnabled:")){self->interaction_off=!a;return 0;}
        if(IS("isUserInteractionEnabled")) return !self->interaction_off;
        if(IS("setHidden:")){self->hidden=!!a;return 0;}
        if(IS("isHidden")) return self->hidden;
        if(IS("setTag:")){self->tag=(intptr_t)a;return 0;}
        if(IS("tag")) return (uintptr_t)self->tag;
        if(IS("viewWithTag:")){
            if(self->tag==(intptr_t)a) return (uintptr_t)self;
            for(unsigned i=0;i<self->count;i++){
                Object *child=self->items[i];
                if(owned(child) && child->tag==(intptr_t)a) return (uintptr_t)child;
            }
            return 0;
        }
    }
    if(k==BUTTON){
        if(IS("setSelected:")){self->selected=!!a;return 0;}
        if(IS("isSelected")) return self->selected;
        if(IS("setTitle:forState:") && b==4){self->selected_title=arg;return 0;}
        if(IS("titleForState:") && a==4) return (uintptr_t)self->selected_title;
        if(IS("currentTitle") && self->selected && self->selected_title) return (uintptr_t)self->selected_title;
        if(IS("currentTitle") || (IS("titleForState:") && !a)) return (uintptr_t)self->value;
    }
    if(k==BUTTON && IS("setEnabled:")){self->disabled=!a;return 0;}
    if(k==BUTTON && IS("isEnabled")) return !self->disabled;
    if(k==FIELD && IS("setPlaceholder:")){self->key=arg;return 0;}
    if(k==FIELD && IS("placeholder")) return (uintptr_t)self->key;
    if((k==LABEL || k==FIELD) && IS("text")) return (uintptr_t)self->value;
    if(k==STRING && arg && (IS("hasPrefix:") || IS("hasSuffix:") || IS("stringByAppendingString:"))){
        const char *left=text_of(self),*right=text_of(arg);
        size_t n=strlen(left),m=strlen(right);
        if(IS("hasPrefix:")) return m<=n && !memcmp(left,right,m);
        if(IS("hasSuffix:")) return m<=n && !memcmp(left+n-m,right,m);
        if(n>=256 || m>=256-n){reject_method(k,sel);return 0;}
        Object *joined=make(STRING);
        if(!joined) return 0;
        memcpy(joined->text,left,n);
        memcpy(joined->text+n,right,m+1);
        return (uintptr_t)joined;
    }
    if(k==STRING && (IS("copy") || IS("copyWithZone:"))) return (uintptr_t)self;
    if(k==STRING && IS("containsString:") && arg){
        const char *s=text_of(self), *needle=text_of(arg);
        size_t n=strlen(needle);
        if(!n) return 0;
        for(;*s;s++) if(!strncmp(s,needle,n)) return 1;
        return 0;
    }
    if(k==STRING && (IS("substringFromIndex:") || IS("substringToIndex:"))){
        const char *start=text_of(self), *pos=start;
        uintptr_t units=0;
        while(*pos && units<a){
            units+=1+((byte)*pos>=240);
            do {pos++;} while(((byte)*pos&192)==128);
        }
        if(units!=a){bridge_error=1;return 0;}
        size_t len=IS("substringFromIndex:")?strlen(pos):(size_t)(pos-start);
        if(len>=256){bridge_error=1;return 0;}
        Object *str=make(STRING);
        if(str) memcpy(str->text,IS("substringFromIndex:")?pos:start,len);
        return (uintptr_t)str;
    }
    if(k==STRING && IS("UTF8String")) return (uintptr_t)text_of(self);
    if(k==STRING && IS("length")){
        unsigned n=0;
        for(const byte *p=(const byte*)text_of(self);*p;p++)
            if((*p&192)!=128) n+=1+(*p>=240);
        return n;
    }
    if((k==DICT || k==ARRAY) && IS("count")) return self->count;
    if(k==ARRAY && IS("objectAtIndex:")) return a<self->count?(uintptr_t)self->items[a]:0;
    if(k==DICT && (IS("objectForKey:") || IS("objectForKeyedSubscript:"))) return arg && self->key &&
        !strcmp(text_of(arg),text_of(self->key))?(uintptr_t)self->value:0;
    if(k==STRING && IS("isEqualToString:")) return arg && !strcmp(text_of(self),text_of(arg));
    if(k==ARRAY && IS("lastObject")) return self->count?(uintptr_t)self->items[self->count-1]:0;
    if(k==ARRAY && IS("objectAtIndexedSubscript:")) return a<self->count?(uintptr_t)self->items[a]:0;
    if(k==ARRAY && IS("firstObject")) return (uintptr_t)self->items[0];
    if(k==CONTROLLER && IS("viewDidLoad")) return 0;
    if(k==CONTROLLER && IS("isViewLoaded")) return self->loaded;
    if(k==CONTROLLER && IS("view")){
        if(!self->value) self->value=make(VIEW);
        if(!self->loaded){
            self->loaded=1;
            message(self,"viewDidLoad",0,0,0);
        }
        return (uintptr_t)self->value;
    }
    if(k==CONTROLLER && IS("setView:")) self->value=arg;
    else if(k==WINDOW && IS("setRootViewController:")) root_controller=arg;
    else if(k==WINDOW && IS("rootViewController")) return (uintptr_t)root_controller;
    else if((k==WINDOW || k==VIEW) && IS("addSubview:") && self->count<16) self->items[self->count++]=arg;
    else if(k==WINDOW && IS("makeKeyAndVisible")){
        window=self;
        if(root_controller) message(root_controller,"view",0,0,0);
    }
    else if(((k==LABEL || k==FIELD) && IS("setText:")) || (k==IMAGE_VIEW && IS("setImage:")) ||
            (k==BUTTON && IS("setTitle:forState:") && b==0)) self->value=arg;
    else if(k==BUTTON && IS("addTarget:action:forControlEvents:") && c==64){
        self->target=arg; self->selector=(const char*)b;
    } else reject_method(k,sel);
    return 0;
#undef IS
}
static uintptr_t resolve(const char *sym){
    if(!strcmp(sym,"___CFConstantStringClassReference")) return (uintptr_t)&constant_class;
    if(!strcmp(sym,"__objc_empty_cache")) return (uintptr_t)&constant_class;
    if(!strcmp(sym,"_OBJC_METACLASS_$_NSObject")) return (uintptr_t)&types[ROOT];
    if(!strcmp(sym,"_NSStringFromClass")) return (uintptr_t)class_name;
    if(!strcmp(sym,"_objc_storeStrong")) return (uintptr_t)store_strong;
    if(!strcmp(sym,"_objc_retain") || !strcmp(sym,"_objc_retainAutoreleasedReturnValue")) return (uintptr_t)retain;
    if(!strcmp(sym,"_objc_release")) return (uintptr_t)release;
    if(!strcmp(sym,"_objc_autoreleaseReturnValue") || !strcmp(sym,"_objc_unsafeClaimAutoreleasedReturnValue")) return (uintptr_t)pass_object;
    if(!strcmp(sym,"_NSLog")) return (uintptr_t)log_string;
    if(!strcmp(sym,"_UIApplicationMain")) return (uintptr_t)application_main;
    if(!strcmp(sym,"_object_getClass")) return (uintptr_t)object_class;
    if(!strcmp(sym,"_class_getName")) return (uintptr_t)class_get_name;
    if(!strcmp(sym,"_NSClassFromString")) return (uintptr_t)from_string;
    if(!strcmp(sym,"_sel_getName")) return (uintptr_t)sel_name;
    if(!strcmp(sym,"_sel_isEqual")) return (uintptr_t)sel_equal;
    if(!strcmp(sym,"_sel_registerName")) return (uintptr_t)register_selector;
    if(!strcmp(sym,"_objc_lookUpClass")) return (uintptr_t)lookup;
    if(!strcmp(sym,"_objc_getClass")) return (uintptr_t)lookup;
    if(!strcmp(sym,"_objc_autoreleasePoolPush")) return (uintptr_t)pool_push;
    if(!strcmp(sym,"_objc_autoreleasePoolPop")) return (uintptr_t)pool_pop;
    if(!strcmp(sym,"_puts")) return (uintptr_t)line;
    if(!strcmp(sym,"_strlen")) return (uintptr_t)strlen;
    if(!strcmp(sym,"_strcmp")) return (uintptr_t)strcmp;
    if(!strcmp(sym,"_objc_msgSendSuper2")) return (uintptr_t)super_message;
    if(!strcmp(sym,"_class_getSuperclass")) return (uintptr_t)superclass;
    if(!strcmp(sym,"_objc_alloc")) return (uintptr_t)alloc_object;
    if(!strcmp(sym,"_objc_alloc_init")) return (uintptr_t)alloc_init;
    if(!strcmp(sym,"_objc_msgSend")) return (uintptr_t)message;
    if(!strcmp(sym,"_objc_allocateClassPair")) return (uintptr_t)allocate_class;
    if(!strcmp(sym,"_objc_registerClassPair")) return (uintptr_t)register_class;
    if(!strcmp(sym,"_class_addMethod")) return (uintptr_t)add_method;
    for(int k=0;k<CUSTOM;k++){
        char name[64];
        snprintf(name,sizeof name,"_OBJC_METACLASS_$_%s",classes[k]);
        if(!strcmp(sym,name)) return (uintptr_t)lookup(classes[k]);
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
static Object *content(void){ return root_controller?root_controller->value:window; }
static const char *snapshot(void){
    if(bridge_error || !window || !content()) return bridge_reason();
    used=0; line("MPUI1");
    for(unsigned i=0;i<content()->count;i++){
        Object *o=content()->items[i];
        if(!o) return "Empty window element.";
        if(o->hidden){
            char hidden[16];
            snprintf(hidden,sizeof hidden,"H%02u ",i);
            line(hidden);
            continue;
        }
        Object *v=o->kind==BUTTON && o->selected && o->selected_title?o->selected_title:o->value;
        if(o->kind==IMAGE_VIEW && v) v=v->value;
        if(o->kind==FIELD){
            char field[528];
            const char *hint=text_of(o->key), *value=text_of(v);
            if(strlen(hint)>255 || strlen(value)>255) return "Text field too long.";
            snprintf(field,sizeof field,"T%02u %s",i,hint);
            for(char *p=field;*p;p++) if((byte)*p<32) *p=' ';
            size_t end=strlen(field);
            field[end++]='\t';
            for(;*value;value++) field[end++]=(byte)*value<32?' ':*value;
            field[end]=0;
            line(field);
            continue;
        }
        char buf[288];
        snprintf(buf,sizeof buf,"%c%02u %s",o->kind==BUTTON?((o->disabled || o->interaction_off)?'D':'B'):o->kind==IMAGE_VIEW?'I':'L',i,text_of(v));
        for(char *p=buf;*p;p++) if(*p=='\n' || *p=='\r') *p=' ';
        line(buf);
    }
    return output;
}
static const char *tap(unsigned index){
    if(!window || !content() || index>=content()->count) return "No such button.";
    Object *button=content()->items[index];
    if(button && (button->disabled || button->hidden || button->interaction_off)) return snapshot();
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
    return "Button action unavailable.";
}
