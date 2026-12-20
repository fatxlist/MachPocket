// SPDX-License-Identifier: MIT
// Minimal fake JNI byte arrays for the ARM64 APK smoke test.
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <dlfcn.h>
struct array { int length; signed char data[600000]; };
static struct array image,argument,reply;
static jsize size(JNIEnv *env,jarray arr){return ((struct array*)arr)->length;}
static jbyte *get(JNIEnv *env,jbyteArray a,jboolean *copy){return ((struct array*)a)->data;}
static void release(JNIEnv *env,jbyteArray a,jbyte *b,jint mode){}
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
int main(int argc,char **argv){
    const struct JNINativeInterface_ table={
        .GetArrayLength=size,.GetByteArrayElements=get,.ReleaseByteArrayElements=release,
        .GetByteArrayRegion=readArg,.NewByteArray=create,.SetByteArrayRegion=writeOut
    };
    JNIEnv env=&table;
    void *lib=dlopen("./build/extracted.so",RTLD_NOW);
    if(!lib){puts(dlerror());return 2;}
    jbyteArray (*call)(JNIEnv*,jclass,jbyteArray,jbyteArray)=dlsym(lib,"Java_dev_machpocket_Worker_execute");
    if(!call) return 3;
    image.length=fread(image.data,1,sizeof image.data,stdin);
    if(argc>1) argument.length=snprintf((char*)argument.data,sizeof argument.data,"%s",argv[1]);
    call(&env,NULL,(jbyteArray)&image,(jbyteArray)&argument);
    fwrite(reply.data,1,reply.length,stdout);
    for(int i=2;i<argc;i++){
        image.length=1;argument.length=1;argument.data[0]=argv[i][0]-48;
        call(&env,NULL,(jbyteArray)&image,(jbyteArray)&argument);
        fwrite(reply.data,1,reply.length,stdout);
    }
}
