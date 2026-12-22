# SPDX-License-Identifier: MIT
# Generate the small subset of Android GLES30 bindings used by FrameStream
# against a real surfaceless Mesa context on the test host.
from pathlib import Path
java=['''package android.opengl;
import java.nio.ByteBuffer;
public final class GLES30 {
    static {System.load(new java.io.File("build/mesa.so").getAbsolutePath());}
    public static native void init();
    public static native int pixels();
''']
native=['''#include <jni.h>
#include <stdint.h>
#include <string.h>
#include <stdio.h>
#include <stdlib.h>
#include <assert.h>
#define POCKET_MESA
#include "../gles.h"
#define API(n) Java_android_opengl_GLES30_##n
JNIEXPORT void API(init)(JNIEnv *e,jclass c){
    assert(gl_symbol("_glClear") && gl_enter());
}
JNIEXPORT jint API(pixels)(JNIEnv *e,jclass c){
    unsigned char rgba[64*64*4];
    void (*readback)(int,int,int,int,unsigned,unsigned,void*)=(void*)gl_symbol("_glReadPixels");
    readback(0,0,64,64,0x1908,0x1401,rgba);
    uint32_t hash=0;
    for(int i=0;i<sizeof rgba;i++) hash=hash*31+rgba[i];
    if(getenv("DRIFT_TEST")) assert(rgba[3]==255 && rgba[2]>10);
    else if(!getenv("TOUCH_TEST")) assert(rgba[4*(32*64+32)]>180 && rgba[0]<50);
    else assert(rgba[3]==255 && rgba[0]<100);
    return hash;
}
''']
for pair in '''VERTEX_SHADER:8b31 FRAGMENT_SHADER:8b30 COMPILE_STATUS:8b81 LINK_STATUS:8b82
TEXTURE0:84c0 TEXTURE_2D:de1 RGBA:1908 UNSIGNED_BYTE:1401 TEXTURE_MIN_FILTER:2801 TEXTURE_MAG_FILTER:2800
LINEAR:2601 NEAREST:2600 TEXTURE_WRAP_S:2802 TEXTURE_WRAP_T:2803 CLAMP_TO_EDGE:812f REPEAT:2901
COLOR_BUFFER_BIT:4000 TRIANGLES:4 NO_ERROR:0 ARRAY_BUFFER:8892 ELEMENT_ARRAY_BUFFER:8893 STATIC_DRAW:88e4 FLOAT:1406 UNSIGNED_SHORT:1403'''.split():
    name,value=pair.split(':')
    java.append(f'public static final int GL_{name}=0x{value};')
java.append('''public static String glGetShaderInfoLog(int id){return "compile failed";}
public static String glGetProgramInfoLog(int id){return "link failed";}''')
for item in '''iCreateShader:i vShaderSource:is vCompileShader:i vGetShaderiv:iiai iCreateProgram:
vAttachShader:ii vLinkProgram:i vGetProgramiv:iiai vUseProgram:i vGenTextures:iai
vActiveTexture:i vBindTexture:ii vTexImage2D:iiiiiiiib vTexParameteri:iii iGetUniformLocation:is
vUniform1f:if vUniform1i:ii vViewport:iiii vClearColor:ffff vClear:i vDrawArrays:iii vGenBuffers:iai vBindBuffer:ii vBufferData:iibi vVertexAttribPointer:iiizip vEnableVertexAttribArray:i vDrawElements:iiip iGetError:'''.split():
    ret,name,args=item[0],item[1:].split(':')[0],item.split(':')[1]
    jt=dict(z='boolean',p='int',i='int',f='float',s='String',v='void',b='ByteBuffer',a='int[]')
    ct=dict(z='unsigned char',p='const void*',i='int',f='float',s='const char*',v='void',b='void*',a='int*')
    jni=dict(z='jboolean',p='jint',i='jint',f='jfloat',s='jstring',v='void',b='jobject',a='jintArray')
    params=','.join(f'{jt[t]} x{i}' for i,t in enumerate(args))
    java.append(f'public static native {jt[ret]} gl{name}({params});')
    params=''.join(f',{jni[t]} x{i}' for i,t in enumerate(args))
    native.append(f'JNIEXPORT {jni[ret]} API(gl{name})(JNIEnv *e,jclass c{params})'+'{')
    if 'a' in args: args=args[:-1] # Android output array offset is always zero
    types=','.join(ct[t] for t in args) or 'void'
    native.append(f'{ct[ret]} (*fn)({types})=(void*)gl_symbol("_gl{name}");assert(fn);')
    values=[]
    cleanup=[]
    for i,t in enumerate(args):
        if t=='a':
            native.append('jint output=0;')
            values.append('&output')
            cleanup.append(f'(*e)->SetIntArrayRegion(e,x{i},0,1,&output);')
        elif t=='s':
            native.append(f'const char *str=(*e)->GetStringUTFChars(e,x{i},NULL);')
            values.append('str')
            cleanup.append(f'(*e)->ReleaseStringUTFChars(e,x{i},str);')
        elif t=='p': values.append(f'(const void*)(uintptr_t)x{i}')
        elif t=='b': values.append(f'(*e)->GetDirectBufferAddress(e,x{i})')
        else: values.append(f'x{i}')
    if name=='ShaderSource':
        native.append('((void(*)(int,int,const char**,int*))gl_symbol("_glShaderSource"))(x0,1,&str,NULL);')
    else: native.append(('int result=' if ret=='i' else '')+'fn('+','.join(values)+');')
    native.extend(cleanup)
    if ret=='i': native.append('return result;')
    native.append('}')
Path('build/GLES30.java').write_text('\n'.join(java+['}']))
Path('build/mesa.c').write_text('\n'.join(native))
