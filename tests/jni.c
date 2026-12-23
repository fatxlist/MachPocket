// SPDX-License-Identifier: MIT
// Minimal fake JNI byte arrays for the ARM64 APK smoke test.
#include <jni.h>
#include <stdio.h>
#include <assert.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <dlfcn.h>
#include <sys/mman.h>
#include <sys/stat.h>
static void *mapped;
struct array { int length; signed char data[600000]; };
static struct array image,argument,reply,stage;
static jsize size(JNIEnv *env,jarray arr){return ((struct array*)arr)->length;}
static void *get(JNIEnv *env,jobject a){return mapped?mapped:((struct array*)a)->data;}
static jlong capacity(JNIEnv *env,jobject a){return ((struct array*)a)->length;}
static void readArg(JNIEnv *env,jbyteArray a,jsize start,jsize n,jbyte *b){
    memcpy(b,((struct array*)a)->data+start,n);
}
static void writeOut(JNIEnv *env,jbyteArray a,jsize start,jsize n,const jbyte *b){
    memcpy(((struct array*)a)->data+start,b,n);
}
static jbyteArray create(JNIEnv *env,jsize n){
    if(n>=sizeof reply.data) abort();
    reply.length=n;
    return (jbyteArray)&reply;
}
static const char *utf(JNIEnv *e,jstring s,jboolean *copy){return (const char*)s;}
static void release(JNIEnv *e,jstring s,const char *ptr){}
// Exercise the exact JNI calls made by the packaged ARM64 library, with a
// bounded memory target standing in for Android's Binder/EGL endpoint.
static jclass worker_class(JNIEnv *e,jobject o){return (jclass)&image;}
static jmethodID method(JNIEnv *e,jclass c,const char *name,const char *sig){
    if(!strcmp(name,"commands") && !strcmp(sig,"(IZ)J")) return (jmethodID)&reply;
    if(!strcmp(name,"pixels") && !strcmp(sig,"(IIIIII)[B")) return (jmethodID)&image;
    if(!strcmp(name,"initializingEgl") && !strcmp(sig,"(Z)V")) return (jmethodID)&argument;
    return NULL;
}
static int frames;
static jlong commands(JNIEnv *e,jobject o,jmethodID m,...){
    va_list args;
    va_start(args,m);
    int bytes=va_arg(args,int);
    int present=va_arg(args,int);
    va_end(args);
    assert(m==(jmethodID)&reply && bytes>0 && bytes<=98304);
    if(getenv("CAPTURE_FRAMES")){
        FILE *f=fopen("build/frames.bin",frames?"ab":"wb");
        assert(f && present);
        fwrite(&bytes,4,1,f);
        fwrite(stage.data+16,1,bytes,f);
        fclose(f);
    }
    frames+=present;
    if(getenv("DRIFT_TEST")){
        if(frames>=120) return 1|(1<<22);
        if(frames>=20 && frames<70){
            int d=(frames-20);
            return 3LL|(140LL<<2)|(190LL<<12)|(1LL<<23)|((300LL+2*d)<<24)|((190LL+3*d)<<34);
        }
        if(frames>=70 && frames<100) return 3|(220<<2)|((190+frames-70)<<12);
        return 1;
    }
    if(getenv("TOUCH_TEST")){
        if(frames>=120) return 1|(1<<22);
        if(frames>20 && frames<100) return 3|(384<<2)|(128<<12);
    }
    return 1;
}
static void timer(JNIEnv *e,jobject o,jmethodID m,...){assert(m==(jmethodID)&argument);}
static void drop(JNIEnv *e,jobject o){}
static jobject pixels(JNIEnv *e,jobject o,jmethodID m,...){
    static uint32_t target[64][64];
    static struct array result;
    assert(m==(jmethodID)&image);
    va_list args;
    va_start(args,m);
    int op=va_arg(args,int),x=va_arg(args,int),y=va_arg(args,int);
    int w=va_arg(args,int),h=va_arg(args,int);
    uint32_t color=va_arg(args,int);
    va_end(args);
    assert(op>=0 && op<=3 && x>=0 && y>=0 && w>=0 && h>=0 && w<=64-x && h<=64-y);
    result.length=op==2?w*h*4:0;
    for(int row=0;row<h;row++){
        if(op==1) for(int col=0;col<w;col++) target[y+row][x+col]=color;
        if(op==2) memcpy(result.data+row*w*4,&target[y+row][x],w*4);
    }
    return (jobject)&result;
}
int main(int argc,char **argv){
    const struct JNINativeInterface_ table={
        .GetObjectClass=worker_class,.GetMethodID=method,.DeleteLocalRef=drop,
        .CallLongMethod=commands,.CallObjectMethod=pixels,.CallVoidMethod=timer,
        .GetStringUTFChars=utf,.ReleaseStringUTFChars=release,
        .GetArrayLength=size,.GetDirectBufferAddress=get,.GetDirectBufferCapacity=capacity,
        .GetByteArrayRegion=readArg,.NewByteArray=create,.SetByteArrayRegion=writeOut
    };
    JNIEnv env=&table;
    void *lib=dlopen("./build/extracted.so",RTLD_NOW);
    if(!lib){puts(dlerror());return 2;}
    jbyteArray (*call)(JNIEnv*,jobject,jobject,jbyteArray,jboolean)=dlsym(lib,"Java_dev_machpocket_Worker_execute");
    jint (*probe)(JNIEnv*,jclass,jstring,jstring)=dlsym(lib,"Java_dev_machpocket_Compatibility_probe");
    jstring media=(jstring)"/System/Library/Frameworks/CoreMedia.framework/CoreMedia";
    jstring gl=(jstring)"/System/Library/Frameworks/OpenGLES.framework/OpenGLES";
    if(!call || !probe || probe(&env,NULL,media,(jstring)"_CMTimeMake")!=1 ||
       probe(&env,NULL,media,(jstring)"_CMTimeFaux")!=0 ||
       probe(&env,NULL,gl,(jstring)"_glReadPixels")!=2 ||
       probe(&env,NULL,(jstring)"unknown",(jstring)"_missing")!=-1) return 3;
    void (*configure)(JNIEnv*,jclass,jint,jobject)=dlsym(lib,"Java_dev_machpocket_Worker_configure");
    if(!configure) return 5;
    stage.length=16+98304;
    configure(&env,NULL,getenv("TEST_RELAY")?2:1,(jobject)&stage);
    const char *path=getenv("KEEP_STATE");
    jboolean (*restore)(JNIEnv*,jclass,jbyteArray)=dlsym(lib,"Java_dev_machpocket_Worker_restore");
    jbyteArray (*changes)(JNIEnv*,jclass)=dlsym(lib,"Java_dev_machpocket_Worker_changes");
    if(path){
        FILE *f=fopen(path,"rb");
        if(f){
            reply.length=fread(reply.data,1,sizeof reply.data,f);
            fclose(f);
            if(!restore(&env,NULL,(jbyteArray)&reply)) return 2;
        }
    }
    struct stat st;
    if(!fstat(0,&st) && S_ISREG(st.st_mode) && st.st_size>0){
        image.length=st.st_size;
        mapped=mmap(NULL,image.length,PROT_READ,MAP_PRIVATE,0,0);
        if(mapped==MAP_FAILED) return 4;
    } else image.length=fread(image.data,1,sizeof image.data,stdin);
    if(argc>1) argument.length=snprintf((char*)argument.data,sizeof argument.data,"%s",argv[1]);
    call(&env,NULL,(jbyteArray)&image,(jbyteArray)&argument,mapped!=NULL);
    fwrite(reply.data,1,reply.length,stdout);
    if(getenv("CAPTURE_FRAMES")) assert(frames==((getenv("TOUCH_TEST") || getenv("DRIFT_TEST"))?120:72));
    for(int i=2;i<argc;i++){
        image.length=1;argument.length=1;argument.data[0]=argv[i][0]=='p'?250:argv[i][0]=='r'?251:argv[i][0]=='q'?252:argv[i][0]-48;
        size_t n=strlen(argv[i]+1);
        if(n){
            assert(n<=255);
            argument.data[1]=1;argument.data[2]=n;
            memcpy(argument.data+3,argv[i]+1,n);
            argument.length=3+n;
        }
        call(&env,NULL,NULL,(jbyteArray)&argument,JNI_FALSE);
        fwrite(reply.data,1,reply.length,stdout);
    }
    if(path && changes(&env,NULL)){
        FILE *f=fopen(path,"wb");
        assert(f && fwrite(reply.data,1,reply.length,f)==reply.length && !fclose(f));
        assert(!changes(&env,NULL));
    }
}
