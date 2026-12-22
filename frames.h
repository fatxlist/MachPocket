// SPDX-License-Identifier: MIT
// Little-endian GLES commands in a single shared slot. A synchronous
// Binder reply releases the slot. The decoder takes a private snapshot.
static int (*frame_call)(const void *,int,int);
static int frame_mode,queued,handles;
static uint32_t local_commands[24576],*commands=local_commands;
static int submit_frame(int present){
    if(!queued && !present) return 1;
    int ok=frame_call && frame_call(commands,queued*4,present);
    queued=0;
    if(!ok) soft_error(0x502);
    return ok;
}
static void emit_words(const uint32_t *args,int n){
    if(queued+n>24576 && !submit_frame(0)) return;
    memcpy(commands+queued,args,n*4);
    queued+=n;
}
#define EMIT(...) do{const uint32_t args[]={__VA_ARGS__};emit_words(args,sizeof args/4);}while(0)
static void blob_words(int op,unsigned id,const void *data,int len){
    int words=(len+3)/4;
    if(queued+3+words>24576 && !submit_frame(0)) return;
    EMIT(op,id,len);
    commands[queued+words-1]=0;
    memcpy(commands+queued,data,len);
    queued+=words;
}
static unsigned new_id(void){
    if(handles>=63){soft_error(0x505);return 0;}
    return ++handles;
}
static unsigned make_shader(unsigned type){
    unsigned id=new_id();
    EMIT(1,id,type);
    return id;
}
static void shader_text(unsigned id,int count,const char *const *src,const int *length){
    if(count!=1 || !src || !*src){soft_error(0x501);return;}
    int n=length?*length:-1;
    if(n<0){n=0;while(n<=8192 && (*src)[n]) n++;}
    if(n<1 || n>8192){soft_error(0x501);return;}
    blob_words(2,id,*src,n);
}
static void compile_one(unsigned s){EMIT(3,s);}
static unsigned make_program(void){unsigned p=new_id();EMIT(4,p);return p;}
static void attach_one(unsigned p,unsigned s){EMIT(5,p,s);}
static void link_one(unsigned p){EMIT(6,p);}
static void use_one(unsigned p){EMIT(7,p);}
static void gen_textures(int n,unsigned *ids){
    if(!ids || n<0 || n>16){soft_error(0x501);return;}
    for(int i=0;i<n;i++){ids[i]=new_id();EMIT(8,ids[i]);}
}
static void bind_texture(unsigned target,unsigned id){
    if(target!=0xde1){soft_error(0x500);return;}
    EMIT(9,id);
}
static void tex_image(unsigned target,int level,int internal,int w,int h,int border,unsigned format,unsigned type,const void *data){
    if(target!=0xde1 || level || border || (internal!=0x1908 && internal!=0x8058) ||
       format!=0x1908 || type!=0x1401 || !data || w<1 || h<1 || w>128 || h>128){
        soft_error(0x501);return;
    }
    blob_words(10,(unsigned)w<<16|h,data,w*h*4);
}
static void tex_param(unsigned target,unsigned key,int value){
    if(target!=0xde1){soft_error(0x500);return;}
    EMIT(11,key,value);
}
static int uniform_location(unsigned p,const char *name){
    if(!name) return -1;
    int n=0;while(n<=127 && name[n]) n++;
    if(n<1 || n>127) return -1;
    unsigned id=new_id();
    EMIT(12,p);
    blob_words(13,id,name,n);
    return (int)id;
}
static uint32_t float_word(float f){uint32_t u;memcpy(&u,&f,4);return u;}
static void uniform_float(int id,float f){if(id!=-1) EMIT(14,id,float_word(f));}
static void uniform_int(int id,int i){if(id!=-1) EMIT(15,id,i);}
static void frame_view(int x,int y,int w,int h){EMIT(16,x,y,w,h);}
static void frame_color(float r,float g,float b,float a){
    EMIT(17,float_word(r),float_word(g),float_word(b),float_word(a));
}
static void frame_clear(unsigned mask){EMIT(18,mask);}
static void frame_draw(unsigned mode,int first,int count){EMIT(19,mode,first,count);}
static void frame_flush(void){submit_frame(1);}
static unsigned frame_error(void){submit_frame(0);return soft_get();}
static void gen_buffers(int count,unsigned *names){
    if(!names || count<0 || count>16){soft_error(0x501);return;}
    for(int i=0;i<count;i++){names[i]=new_id();EMIT(20,names[i]);}
}
static void bind_buffer(unsigned target,unsigned id){EMIT(21,target,id);}
static void buffer_data(unsigned target,intptr_t n,const void *data,unsigned usage){
    if(n<=0 || n>65536 || !data || (usage!=0x88e4 && usage!=0x88e8)){
        soft_error(0x501);return;
    }
    blob_words(22,target,data,(int)n);
}
static void attrib_pointer(unsigned index,int count,unsigned type,unsigned char norm,int stride,const void *ptr){
    if(type!=0x1406 || norm || (uintptr_t)ptr>65535){soft_error(0x501);return;}
    EMIT(23,index,count,stride,(uintptr_t)ptr);
}
static void enable_array(unsigned index){EMIT(24,index);}
static void draw_elements(unsigned mode,int count,unsigned type,const void *ptr){
    if(mode!=4 || type!=0x1403 || (uintptr_t)ptr>65535){soft_error(0x501);return;}
    EMIT(25,count,(uintptr_t)ptr);
}
static void active_unit(unsigned unit){EMIT(27,unit);}
static void bundle_texture(const char *name){
    int n=0;
    if(name) while(n<=255 && name[n]) n++;
    if(n<1 || n>255 || !frame_call){soft_error(0x501);return;}
    blob_words(26,0,name,n);
}
#undef EMIT
static uintptr_t frame_symbol(const char *s){
#define FRAME(name,fn) if(!strcmp(s,"_gl" #name)) return (uintptr_t)fn
    FRAME(ActiveTexture,active_unit);
    FRAME(GenBuffers,gen_buffers);
    FRAME(BindBuffer,bind_buffer);
    FRAME(BufferData,buffer_data);
    FRAME(VertexAttribPointer,attrib_pointer);
    FRAME(EnableVertexAttribArray,enable_array);
    FRAME(DrawElements,draw_elements);
    FRAME(CreateShader,make_shader);
    FRAME(ShaderSource,shader_text);
    FRAME(CompileShader,compile_one);
    FRAME(CreateProgram,make_program);
    FRAME(AttachShader,attach_one);
    FRAME(LinkProgram,link_one);
    FRAME(UseProgram,use_one);
    FRAME(GenTextures,gen_textures);
    FRAME(BindTexture,bind_texture);
    FRAME(TexImage2D,tex_image);
    FRAME(TexParameteri,tex_param);
    FRAME(GetUniformLocation,uniform_location);
    FRAME(Uniform1f,uniform_float);
    FRAME(Uniform1i,uniform_int);
    FRAME(Viewport,frame_view);
    FRAME(ClearColor,frame_color);
    FRAME(Clear,frame_clear);
    FRAME(DrawArrays,frame_draw);
    FRAME(Flush,frame_flush);
    FRAME(GetError,frame_error);
#undef FRAME
    return 0;
}
