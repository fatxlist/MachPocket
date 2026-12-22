// SPDX-License-Identifier: MIT
package dev.machpocket;

import java.nio.*;
import java.nio.charset.StandardCharsets;
import static android.opengl.GLES30.*;

// Decode on the context-owning thread. Never use guest handles as GL names.
final class FrameStream {
    private final int[] names=new int[64],types=new int[64],check=new int[1];
    private int uniformProgram,array,indices;
    private final ByteBuffer[] buffers=new ByteBuffer[64];
    private final int[] attr=new int[8],stride=new int[8],end=new int[8];
    private final boolean[] enabled=new boolean[8];
    private void checkVertices(int last){
        for(int i=0;i<8;i++) if(enabled[i]){
            ByteBuffer source=buffers[attr[i]];
            require(source!=null && end[i]+last*stride[i]<=source.limit());
        }
    }
    interface TextureSource { void upload(String name); }
    TextureSource textureSource;
    int batches,commands,images;
    private static void require(boolean valid){
        if(!valid) throw new IllegalArgumentException("Invalid GLES command");
    }
    private int handle(int id,int type){
        require(id>0 && id<64 && types[id]==type);
        return names[id];
    }
    private void save(int id,int type,int name){
        require(id>0 && id<64 && types[id]==0 && (name!=0 || type==4));
        names[id]=name;
        types[id]=type;
    }
    private static ByteBuffer data(ByteBuffer b,int size,int limit){
        require(size>0 && size<=limit && ((size+3)&~3)<=b.remaining());
        ByteBuffer result=b.slice();
        result.limit(size);
        b.position(b.position()+((size+3)&~3));
        return result;
    }
    private static String text(ByteBuffer b,int limit){
        return StandardCharsets.UTF_8.decode(data(b,b.getInt(),limit)).toString();
    }
    void run(byte[] packet,int width,int height){
        run(packet,packet.length,width,height);
    }
    void run(byte[] packet,int length,int width,int height){
        ByteBuffer b=ByteBuffer.wrap(packet,0,length).order(ByteOrder.LITTLE_ENDIAN);
        batches++;
        int draws=0,ops=0;
        while(b.hasRemaining()){
            require(++ops<=4096);
            commands++;
            int op=b.getInt(),id,s,p,t;
            switch(op){
                case 1:
                    id=b.getInt(); t=b.getInt();
                    require(t==GL_VERTEX_SHADER || t==GL_FRAGMENT_SHADER);
                    save(id,1,glCreateShader(t));break;
                case 2: glShaderSource(handle(b.getInt(),1),text(b,8192));break;
                case 3:
                    s=handle(b.getInt(),1); glCompileShader(s);
                    glGetShaderiv(s,GL_COMPILE_STATUS,check,0);
                    if(check[0]==0) throw new IllegalArgumentException("Shader: "+glGetShaderInfoLog(s));
                    break;
                case 4: save(b.getInt(),2,glCreateProgram());break;
                case 5: glAttachShader(handle(b.getInt(),2),handle(b.getInt(),1));break;
                case 6:
                    p=handle(b.getInt(),2); glLinkProgram(p);
                    glGetProgramiv(p,GL_LINK_STATUS,check,0);
                    if(check[0]==0) throw new IllegalArgumentException("Link: "+glGetProgramInfoLog(p));
                    break;
                case 7: glUseProgram(handle(b.getInt(),2));break;
                case 8: glGenTextures(1,check,0); save(b.getInt(),3,check[0]);break;
                case 9: glBindTexture(GL_TEXTURE_2D,handle(b.getInt(),3));break;
                case 10:{
                    int dims=b.getInt(),w=dims>>>16,h=dims&65535,size=b.getInt();
                    require(w>0 && h>0 && w<=128 && h<=128 && size==w*h*4);
                    ByteBuffer rgba=ByteBuffer.allocateDirect(size);
                    rgba.put(data(b,size,65536)).flip();
                    glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA,w,h,0,GL_RGBA,GL_UNSIGNED_BYTE,rgba);
                    break;
                }
                case 11:{
                    int key=b.getInt(),value=b.getInt();
                    require(((key==GL_TEXTURE_MIN_FILTER || key==GL_TEXTURE_MAG_FILTER) &&
                            (value==GL_LINEAR || value==GL_NEAREST)) ||
                            ((key==GL_TEXTURE_WRAP_S || key==GL_TEXTURE_WRAP_T) &&
                            (value==GL_CLAMP_TO_EDGE || value==GL_REPEAT)));
                    glTexParameteri(GL_TEXTURE_2D,key,value);break;
                }
                case 12: uniformProgram=handle(b.getInt(),2);break;
                case 13:
                    require(uniformProgram!=0);
                    id=b.getInt();
                    save(id,4,glGetUniformLocation(uniformProgram,text(b,127)));break;
                case 14: glUniform1f(handle(b.getInt(),4),b.getFloat());break;
                case 15: glUniform1i(handle(b.getInt(),4),b.getInt());break;
                case 16:{
                    int x=b.getInt(),y=b.getInt(),w=b.getInt(),h=b.getInt();
                    require(x>=0 && y>=0 && w>=0 && h>=0 && w<=512-x && h<=512-y);
                    glViewport(x*width/512,y*height/512,w*width/512,h*height/512);break;
                }
                case 17: glClearColor(b.getFloat(),b.getFloat(),b.getFloat(),b.getFloat());break;
                case 18: require(b.getInt()==GL_COLOR_BUFFER_BIT);glClear(GL_COLOR_BUFFER_BIT);break;
                case 19:{
                    int mode=b.getInt(),first=b.getInt(),n=b.getInt();
                    require(mode==GL_TRIANGLES && first>=0 && n>0 && n<=4096-first && ++draws<=4096);
                    checkVertices(first+n-1);
                    glDrawArrays(mode,first,n);break;
                }
                case 20:
                    glGenBuffers(1,check,0);
                    save(b.getInt(),5,check[0]);break;
                case 21:
                    t=b.getInt();id=b.getInt();
                    require(t==GL_ARRAY_BUFFER || t==GL_ELEMENT_ARRAY_BUFFER);
                    glBindBuffer(t,id==0?0:handle(id,5));
                    if(t==GL_ARRAY_BUFFER) array=id;else indices=id;
                    break;
                case 22:{
                    t=b.getInt();
                    require(t==GL_ARRAY_BUFFER || t==GL_ELEMENT_ARRAY_BUFFER);
                    id=t==GL_ARRAY_BUFFER?array:indices;
                    require(id!=0);
                    int n=b.getInt();
                    ByteBuffer bytes=data(b,n,65536);
                    ByteBuffer store=buffers[id];
                    if(store==null || store.capacity()<n)
                        store=ByteBuffer.allocateDirect(n).order(ByteOrder.LITTLE_ENDIAN);
                    store.clear();
                    store.put(bytes).flip();
                    buffers[id]=store;
                    glBufferData(t,n,store,GL_STATIC_DRAW);break;
                }
                case 23:{
                    int i=b.getInt(),n=b.getInt(),step=b.getInt(),offset=b.getInt();
                    require(i>=0 && i<8 && array!=0 && n>=1 && n<=4 && step>=0 &&
                        step<=256 && step%4==0 && offset>=0 && offset<65536 && offset%4==0);
                    attr[i]=array;stride[i]=step==0?n*4:step;end[i]=offset+n*4;
                    glVertexAttribPointer(i,n,GL_FLOAT,false,step,offset);break;
                }
                case 24:
                    id=b.getInt();require(id>=0 && id<8);
                    enabled[id]=true;glEnableVertexAttribArray(id);break;
                case 25:{
                    int n=b.getInt(),offset=b.getInt();
                    ByteBuffer ix=buffers[indices];
                    require(ix!=null && n>0 && n<=4096 && offset>=0 && offset%2==0 &&
                        offset<=ix.limit()-2*n && ++draws<=4096);
                    int last=0;
                    for(int i=0;i<n;i++) last=Math.max(last,ix.getShort(offset+2*i)&65535);
                    checkVertices(last);
                    glDrawElements(GL_TRIANGLES,n,GL_UNSIGNED_SHORT,offset);break;
                }
                case 26:
                    require(textureSource!=null && b.getInt()==0 && images<16);
                    textureSource.upload(text(b,255));
                    images++;break;
                case 27:
                    int unit=b.getInt();
                    require(unit>=GL_TEXTURE0 && unit<GL_TEXTURE0+4);
                    glActiveTexture(unit);break;
                default: throw new IllegalArgumentException("Unknown graphics opcode");
            }
        }
        int error=glGetError();
        if(error!=GL_NO_ERROR) throw new IllegalArgumentException("GL 0x"+Integer.toHexString(error));
    }
}
