// SPDX-License-Identifier: MIT
package dev.machpocket;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.*;

final class PackageFile {
    static final int MIB=1024*1024, MAX=64*MIB, ARCHIVE=512*MIB, MAX_PAYLOAD=MAX+16*MIB+44;
    byte[] program;
    final Map<String,byte[]> libraries=new LinkedHashMap<>();
    private int headerSize(){
        return libraries.isEmpty()?0:libraries.size()==1?12:12+4*libraries.size();
    }
    int payloadSize(){
        int size=headerSize()+program.length;
        for(byte[] lib:libraries.values()) size+=lib.length;
        return size;
    }
    void writePayload(ByteBuffer buf){
        buf.order(ByteOrder.LITTLE_ENDIAN);
        int n=libraries.size();
        if(n>0){
            buf.putInt(n==1?0x3344504d:0x3444504d).putInt(program.length);
            if(n>1) buf.putInt(n);
            for(byte[] lib:libraries.values()) buf.putInt(lib.length);
        }
        buf.put(program);
        for(byte[] lib:libraries.values()) buf.put(lib);
    }
    byte[] payload(){
        ByteBuffer b=ByteBuffer.allocate(payloadSize());
        writePayload(b);
        return b.array();
    }
    private static byte[] image(InputStream source,long length,int max) throws IOException {
        try(DataInputStream in=new DataInputStream(source)){
            if(length<32 || length>max) throw new IOException("Размер Mach-O вне лимита: "+length+" Б");
            byte[] data=new byte[(int)length];
            in.readFully(data);
            if(in.read()!=-1) throw new IOException("Неверная длина Mach-O.");
            return slice(data);
        }
    }
    String title="Mach-O", bundle="", version="", prefix="";
    File file;
    static byte[] read(InputStream input,int limit) throws IOException {
        try(InputStream in=input; ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[32768];
            for(int n;(n=in.read(buf))!=-1;){
                if(n>limit-out.size()) throw new IOException("Превышен лимит размера файла.");
                out.write(buf,0,n);
            }
            return out.toByteArray();
        }
    }
    static byte[] slice(byte[] raw) throws IOException {
        if(raw.length<8) return raw;
        ByteBuffer b=ByteBuffer.wrap(raw);
        int magic=b.getInt();
        if(magic==0xbebafeca || magic==0xbfbafeca) {
            b.order(ByteOrder.LITTLE_ENDIAN); magic=b.getInt(0);
        }
        if(magic!=0xcafebabe && magic!=0xcafebabf) return raw;
        int n=b.getInt(), step=magic==0xcafebabe?20:32;
        if(n<1 || n>64 || 8+n*step>raw.length) throw new IOException("Повреждена таблица Fat Mach-O.");
        for(int i=0;i<n;i++){
            int p=8+i*step;
            if(b.getInt(p)!=0x100000c || (b.getInt(p+4)&0xffffff)>1) continue;
            long off=step==20?b.getInt(p+8):b.getLong(p+8);
            long size=step==20?b.getInt(p+12):b.getLong(p+16);
            if(off<8+n*step || size<32 || size>MAX || off>raw.length-size)
                throw new IOException("Повреждён срез ARM64.");
            return Arrays.copyOfRange(raw,(int)off,(int)(off+size));
        }
        throw new IOException("В Fat Mach-O нет обычного ARM64.");
    }
    private static boolean simple(String name) {
        return !name.isEmpty() && name.length()<256 && !name.contains("/") && !name.contains("\\")
            && !name.contains("\0") && !name.equals(".") && !name.equals("..");
    }
    static File copy(InputStream input,File dir) throws IOException {
        File tmp=File.createTempFile("import",".tmp",dir);
        try(InputStream in=input; OutputStream out=new FileOutputStream(tmp)){
            int budget=ARCHIVE; byte[] buf=new byte[32768];
            for(int n;(n=in.read(buf))!=-1;){
                if((budget-=n)<0) throw new IOException("Архив превышает 512 МиБ.");
                out.write(buf,0,n);
            }
        } catch(IOException e){tmp.delete();throw e;}
        return tmp;
    }
    static byte[] load(InputStream input) throws IOException {
        File tmp=copy(input,null);
        try{return open(tmp).program;} finally{tmp.delete();}
    }
    static PackageFile open(File file) throws IOException {
        PackageFile app=new PackageFile(); app.file=file;
        try(InputStream in=new BufferedInputStream(new FileInputStream(file))){
            in.mark(4);boolean zip=in.read()=='P' && in.read()=='K';in.reset();
            if(!zip){app.program=image(in,file.length(),MAX);return app;}
        }
        try(ZipFile z=new ZipFile(file)){
            if(z.size()>16384) throw new IOException("Слишком много записей в IPA.");
            String folder=null;
            Enumeration<? extends ZipEntry> entries=z.entries();
            while(entries.hasMoreElements()){
                String[] parts=entries.nextElement().getName().split("/",4);
                if(parts.length<3 || !parts[0].equals("Payload") || !parts[1].endsWith(".app")) continue;
                if(folder!=null && !parts[1].equals(folder)) throw new IOException("Несколько пакетов .app.");
                folder=parts[1];
            }
            if(folder==null) throw new IOException("В IPA нет Payload/*.app.");
            app.prefix="Payload/"+folder+"/";
            String base=folder.substring(0,folder.length()-4);
            ZipEntry info=z.getEntry(app.prefix+"Info.plist");
            Map<String,String> meta=info==null?Collections.emptyMap():Plist.parse(read(z.getInputStream(info),512*1024));
            String exec=meta.getOrDefault("CFBundleExecutable",base);
            if(!simple(exec)) throw new IOException("Недопустимый CFBundleExecutable.");
            app.title=meta.getOrDefault("CFBundleDisplayName",meta.getOrDefault("CFBundleName",base));
            app.bundle=meta.getOrDefault("CFBundleIdentifier","");
            app.version=meta.getOrDefault("CFBundleShortVersionString","");
            ZipEntry image=z.getEntry(app.prefix+exec);
            if(image==null || image.isDirectory()) throw new IOException("В IPA не найден исполняемый файл "+exec);
            app.program=image(z.getInputStream(image),image.getSize(),MAX);
            int remaining=16*MIB;
            String frameworks=app.prefix+"Frameworks/";
            entries=z.entries();
            while(entries.hasMoreElements()){
                ZipEntry lib=entries.nextElement();
                if(!lib.getName().startsWith(frameworks) || lib.isDirectory()) continue;
                String name=lib.getName().substring(frameworks.length());
                String[] parts=name.split("/",-1);
                boolean framework=parts.length==2 && simple(parts[1]) && parts[0].equals(parts[1]+".framework");
                if(!framework && !(simple(name) && name.endsWith(".dylib"))) continue;
                String path="@rpath/"+name;
                if(app.libraries.size()>=8 || app.libraries.containsKey(path))
                    throw new IOException("Повтор библиотеки или больше 8 зависимостей: "+name);
                byte[] libData=image(z.getInputStream(lib),lib.getSize(),Math.min(remaining,8*MIB));
                app.libraries.put(path,libData);
                remaining-=libData.length;
            }
        }
        return app;
    }
    byte[] resource(String name) throws IOException {
        if(prefix.isEmpty() || !simple(name)) return null;
        try(ZipFile z=new ZipFile(file)){
            for(String suffix:new String[]{"","@3x.png","@2x.png",".png",".jpg"}){
                ZipEntry entry=z.getEntry(prefix+name+suffix);
                if(entry!=null && !entry.isDirectory()) return read(z.getInputStream(entry),4*1024*1024);
            }
        }
        return null;
    }
}
