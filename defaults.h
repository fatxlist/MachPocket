// SPDX-License-Identifier: MIT
// One fixed-size, pointer-free store per executable. Guest keys never become host paths.
enum { EMPTY, INTEGER, TEXT, DOCUMENT };
typedef struct {
    int64_t number;
    char key[64], text[256];
    uint32_t type, reserved;
} Record;
static Record records[32];
_Static_assert(sizeof records==10752,"Storage layout v1");
static int dirty;
static int valid_store(void){
    for(unsigned i=0;i<32;i++){
        Record *r=records+i;
        if(r->type>DOCUMENT || r->reserved || r->key[63] || r->text[255]) return 0;
    }
    return 1;
}
static Record *find_record(Object *key,int file,int create){
    const char *s=text_of(key);
    if(file && !strncmp(s,"Documents/",10)) s+=10;
    if(!*s || strlen(s)>=64 || (file && (strchr(s,'/') || !strcmp(s,".") || !strcmp(s,"..")))) return NULL;
    Record *empty=NULL;
    for(unsigned i=0;i<32;i++){
        Record *r=records+i;
        if(!r->type){if(!empty) empty=r;continue;}
        if((r->type==DOCUMENT)==file && !strcmp(r->key,s)) return r;
    }
    if(!create || !empty) return NULL;
    memcpy(empty->key,s,strlen(s)+1);
    return empty;
}
static int put_record(Object *key,unsigned type,intptr_t n,const char *s){
    if(strlen(s)>=256) return 0;
    Record *r=find_record(key,type==DOCUMENT,1);
    if(!r) return 0;
    r->type=type; r->number=n;
    memset(r->text,0,sizeof r->text);
    memcpy(r->text,s,strlen(s));
    dirty=1;
    return 1;
}
static int erase_record(Record *r){
    if(!r) return 0;
    memset(r,0,sizeof *r);
    dirty=1;
    return 1;
}
static Object *read_record(Record *r){
    if(!r) return NULL;
    Object *o=make(r->type==INTEGER?NUMBER:STRING);
    if(o){
        o->tag=r->number;
        if(r->type==INTEGER) snprintf(o->text,sizeof o->text,"%ld",(long)o->tag);
        else memcpy(o->text,r->text,sizeof o->text);
    }
    return o;
}
static uintptr_t preferences(const char *sel,uintptr_t a,Object *key){
    Object *arg=(Object*)a;
    if(!strcmp(sel,"synchronize")) return 1; // Host commits at the transaction boundary.
    if(!strcmp(sel,"setInteger:forKey:") || !strcmp(sel,"setBool:forKey:")){
        if(!put_record(key,INTEGER,sel[3]=='B'?!!(byte)a:(intptr_t)a,"")) bridge_error=1;
        return 0;
    }
    if(!strcmp(sel,"setObject:forKey:")){
        if(!arg) return erase_record(find_record(key,0,0));
        int ok=0;
        if(owned(arg) && arg->kind==NUMBER) ok=put_record(key,INTEGER,arg->tag,"");
        else if((owned(arg) && arg->kind==STRING) || wide((byte*)arg)==(uintptr_t)&constant_class)
            ok=put_record(key,TEXT,0,text_of(arg));
        if(!ok) bridge_error=1;
        return 0;
    }
    if(!strcmp(sel,"removeObjectForKey:")) return erase_record(find_record(arg,0,0));
    if(!strcmp(sel,"objectForKey:") || !strcmp(sel,"stringForKey:") ||
       !strcmp(sel,"integerForKey:") || !strcmp(sel,"boolForKey:")){
        Record *r=find_record(arg,0,0);
        if(!r) return 0;
        if(!strcmp(sel,"integerForKey:")) return r->number;
        if(!strcmp(sel,"boolForKey:")) return r->number!=0;
        if(!strcmp(sel,"stringForKey:") && r->type!=TEXT) return 0;
        return (uintptr_t)read_record(r);
    }
    reject_method(DEFAULTS,sel);
    return 0;
}
