// SPDX-License-Identifier: MIT
// Read post-fixup arm64 Objective-C class_t, class_ro_t and method_list_t.
// This subset accepts direct NSObject subclasses and instance methods.
struct Image { byte *base; const struct segment *segments; unsigned count; };
static int mapped(struct Image image,u64 addr,u64 length,int exec){
    for(unsigned i=0;i<image.count;i++){
        struct segment s=image.segments[i];
        if(!s.prot || (exec && !(s.prot&4))) continue;
        u64 start=(uintptr_t)image.base+(s.addr-BASE);
        if(addr>=start && fits(addr-start,length,s.bytes)) return 1;
    }
    return 0;
}
static const char *cstring(struct Image image,u64 addr){
    for(unsigned i=0;i<192;i++){
        if(!mapped(image,addr+i,1,0)) return NULL;
        if(!*(const byte*)(addr+i)) return i?(const char*)addr:NULL;
    }
    return NULL;
}
static u64 relative(const byte *field){
    return (uintptr_t)field+(int32_t)word(field);
}
static int read_methods(struct Image im,Object *cls,u64 list){
    if(!list) return 1;
    if(!mapped(im,list,8,0)) return 0;
    const byte *p=(const byte*)list;
    u32 flags=word(p),count=word(p+4),step=flags&0xfffc;
    int small=(flags>>31);
    if(step!=(small?12:24) || count>16 || !mapped(im,list+8,count*step,0)) return 0;
    for(unsigned j=0;j<count;j++){
        const byte *m=p+8+j*step;
        u64 name=small?relative(m):wide(m);
        if(small && !(flags&0x40000000)){
            if(!mapped(im,name,8,0)) return 0;
            name=wide((const byte*)name);
        }
        const char *selector=cstring(im,name);
        const char *encoding=cstring(im,small?relative(m+4):wide(m+8));
        u64 code=small?relative(m+8):wide(m+16);
        if(!selector || !encoding || (code&3) || !mapped(im,code,4,1)) return 0;
        // Dispatch only register-sized integer and pointer arguments.
        unsigned args=0;
        for(const char *s=encoding;*s;s++){
            if(*s>='0' && *s<='9') continue;
            if(!memchr("v@:#cCiIqQlLBsS",*s,15)) return 0;
            ++args;
        }
        if(args<3 || args>6) return 0;
        cls->methods[j].name=selector;
        cls->methods[j].imp=(Action)(uintptr_t)code;
    }
    cls->count=count;
    return 1;
}
static int install_classes(byte *mem,const struct segment *segments,unsigned count,u64 off,u64 size){
    struct Image im={mem,segments,count};
    for(u64 i=0;i<size;i+=8){
        u64 raw=wide(mem+off+i);
        if(!mapped(im,raw,40,0) || wide((byte*)raw+8)!=(uintptr_t)&types[ROOT]) return 0;
        u64 ro=wide((byte*)raw+32)&~7ULL;
        if(!mapped(im,ro,40,0) || word((byte*)ro+8)>256) return 0;
        const char *name=cstring(im,wide((byte*)ro+24));
        if(!name || lookup(name)) return 0;
        Object *cls=allocate_class(types+ROOT,name,0);
        if(!cls || !read_methods(im,cls,wide((byte*)ro+32))) return 0;
        cls->raw_class=(Object*)raw;
        register_class(cls);
    }
    return !bridge_error;
}
