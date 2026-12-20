// SPDX-License-Identifier: MIT
package dev.machpocket;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.*;

final class PackageFile {
    static final int MAX=32*1024*1024, ARCHIVE=128*1024*1024;
    byte[] program,library;
    String importName="";
    byte[] payload(){
        if(library==null) return program;
        return ByteBuffer.allocate(12+program.length+library.length).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x3344504d).putInt(program.length).putInt(library.length).put(program).put(library).array();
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
                if((budget-=n)<0) throw new IOException("Архив превышает 128 МиБ.");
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
            if(!zip){app.program=slice(read(in,MAX));return app;}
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
            app.program=slice(read(z.getInputStream(image),MAX));
            String frameworks=app.prefix+"Frameworks/";
            entries=z.entries();
            while(entries.hasMoreElements()){
                ZipEntry lib=entries.nextElement();
                if(!lib.getName().startsWith(frameworks) || !lib.getName().endsWith(".dylib")) continue;
                String name=lib.getName().substring(frameworks.length());
                if(!simple(name)) continue;
                if(app.library!=null) throw new IOException("Поддерживается одна встроенная dylib.");
                app.library=slice(read(z.getInputStream(lib),4*1024*1024));
                app.importName="@rpath/"+name;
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
