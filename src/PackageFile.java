// SPDX-License-Identifier: MIT
package dev.machpocket;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.*;

final class PackageFile {
    static final int MIB=1024*1024, MAX=64*MIB, MAX_LIBRARIES=64, MAX_PAYLOAD=MAX+16*MIB+12+4*MAX_LIBRARIES;
    byte[] program;
    int candidates;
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
    // A universal binary may contain large, irrelevant slices. Read the
    // architecture table first, then allocate only the chosen ARM64 slice.
    private static byte[] image(InputStream source,long length,int max) throws IOException {
        return image(source,length,max,null);
    }
    private static byte[] image(InputStream source,long length,int max,Set<String> available) throws IOException {
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(source,65536))){
            if(length<32) throw new IOException("Слишком короткий Mach-O: "+length+" Б");
            byte[] head=new byte[32];
            in.readFully(head);
            ByteBuffer b=ByteBuffer.wrap(head);
            boolean fat=universal(b);
            if(fat){
                int n=b.getInt(4),step=b.getInt(0)==0xcafebabe?20:32;
                if(n<1 || n>64 || 8+n*step>length) throw new IOException("Повреждена таблица Fat Mach-O.");
                byte[] table=Arrays.copyOf(head,8+n*step);
                if(table.length>32) in.readFully(table,32,table.length-32);
                long[] range=arm(ByteBuffer.wrap(table).order(b.order()),length);
                long skip=range[0]-Math.max(32,table.length);
                if(skip<0 || skip>512L*MIB) throw new IOException("Недоступное смещение ARM64: "+range[0]+" Б");
                while(skip>0){
                    long moved=in.skip(skip);
                    if(moved<=0){in.readByte();moved=1;}
                    skip-=moved;
                }
                length=range[1];
                in.readFully(head);
            }
            if(length>max){
                String reason="Размер ARM64: "+length+" Б. Лимит запуска: "+max/MIB+" МиБ.";
                long commands=Integer.toUnsignedLong(ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).getInt(20));
                if((max==MAX || available!=null) && commands<=MIB && commands<=length-32){
                    byte[] header=Arrays.copyOf(head,32+(int)commands);
                    in.readFully(header,32,(int)commands);
                    try {
                        if(available==null) Compatibility.inspect(header);
                        else {
                            Set<String> nested=new LinkedHashSet<>();
                            Compatibility.inspect(header,available,nested,true);
                            reason+="\nВстроенные зависимости: "+nested.size();
                            if(!nested.isEmpty()) reason+="\n"+String.join(", ",new ArrayList<>(nested).subList(0,Math.min(nested.size(),16)));
                        }
                        reason+="\nЗаголовок ARM64 прочитан.";
                    } catch(IOException e){reason+="\n"+e.getMessage();}
                } else if(available!=null) {
                    reason+="\nРазмер таблицы команд вне допустимых границ.";
                }
                throw new IOException(reason);
            }
            byte[] data=Arrays.copyOf(head,(int)length);
            in.readFully(data,32,data.length-32);
            if(!fat && in.read()!=-1) throw new IOException("Неверная длина Mach-O.");
            return data;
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
    private static boolean universal(ByteBuffer b){
        int magic=b.getInt(0);
        if(magic==0xbebafeca || magic==0xbfbafeca) {
            b.order(ByteOrder.LITTLE_ENDIAN); magic=b.getInt(0);
        }
        return magic==0xcafebabe || magic==0xcafebabf;
    }
    private static long[] arm(ByteBuffer b,long length) throws IOException {
        int n=b.getInt(4), step=b.getInt(0)==0xcafebabe?20:32;
        if(n<1 || n>64 || 8+n*step>b.capacity()) throw new IOException("Повреждена таблица Fat Mach-O.");
        for(int i=0;i<n;i++){
            int p=8+i*step;
            if(b.getInt(p)!=0x100000c || (b.getInt(p+4)&0xffffff)>1) continue;
            long off=step==20?Integer.toUnsignedLong(b.getInt(p+8)):b.getLong(p+8);
            long size=step==20?Integer.toUnsignedLong(b.getInt(p+12)):b.getLong(p+16);
            if(off<8+n*step || size<32 || off>length-size)
                throw new IOException("Повреждён срез ARM64.");
            return new long[]{off,size};
        }
        throw new IOException("В Fat Mach-O нет обычного ARM64.");
    }
    static byte[] slice(byte[] raw) throws IOException {
        ByteBuffer b=ByteBuffer.wrap(raw);
        if(raw.length<8 || !universal(b)) return raw;
        long[] range=arm(b,raw.length);
        return Arrays.copyOfRange(raw,(int)range[0],(int)(range[0]+range[1]));
    }
    private static boolean simple(String name) {
        return !name.isEmpty() && name.length()<256 && !name.contains("/") && !name.contains("\\")
            && !name.contains("\0") && !name.equals(".") && !name.equals("..");
    }
    interface Progress { void update(long bytes) throws IOException; }
    static File copy(InputStream input,File dir) throws IOException {
        return copy(input,dir,-1,bytes->{});
    }
    static File copy(InputStream input,File dir,long expected,Progress progress) throws IOException {
        File tmp=null;
        boolean complete=false;
        try(InputStream in=input){
            tmp=File.createTempFile("import",".tmp",dir);
            long copied=0, nextCheck=0;
            byte[] buf=new byte[256*1024];
            try(OutputStream out=new FileOutputStream(tmp)){
                for(int n;(n=in.read(buf))!=-1;){
                    if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Импорт отменён.");
                    if(copied>=nextCheck){
                        long free=tmp.getUsableSpace();
                        long need=Math.max(n,expected-copied);
                        if(need>free-128L*MIB)
                            throw new IOException("Недостаточно места для копии. Свободно "+free/MIB+
                                " МиБ, резерв 128 МиБ. Скопировано "+copied/MIB+" МиБ.");
                        nextCheck=copied+4L*MIB;
                        progress.update(copied);
                    }
                    out.write(buf,0,n);
                    copied+=n;
                }
            }
            progress.update(copied);
            complete=true;
            return tmp;
        } finally { if(!complete && tmp!=null) tmp.delete(); }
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
            if(z.size()>100000) throw new IOException("Слишком много записей в IPA.");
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
            try {
                app.program=image(z.getInputStream(image),image.getSize(),MAX);
            } catch(IOException e){
                throw new IOException(app.title+" "+app.version+"\n"+app.bundle+"\n"+
                    "Файл: "+exec+" · "+image.getSize()+" Б\n"+e.getMessage(),e);
            }
            Map<String,ZipEntry> available=new HashMap<>();
            Set<String> duplicates=new HashSet<>();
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
                if(available.put(path,lib)!=null) duplicates.add(path);
            }
            app.candidates=available.size();
            Set<String> required=new LinkedHashSet<>();
            try {
                String mainDetails=Compatibility.inspect(app.program,available.keySet(),required);
                if(required.size()>MAX_LIBRARIES)
                    throw new IOException("Прямых встроенных зависимостей "+required.size()+", предел "+MAX_LIBRARIES+".");
                for(String path:required)
                    if(duplicates.contains(path)) throw new IOException("Повтор записи в IPA: "+path);
                int remaining=16*MIB;
                ArrayDeque<String> queue=new ArrayDeque<>(required);
                while(!queue.isEmpty()){
                    String path=queue.removeFirst();
                    ZipEntry lib=available.get(path);
                    try {
                        byte[] bytes=image(z.getInputStream(lib),lib.getSize(),Math.min(remaining,8*MIB),available.keySet());
                        Set<String> imports=new LinkedHashSet<>();
                        Compatibility.inspect(bytes,available.keySet(),imports,true);
                        for(String dep:imports){
                            if(!required.add(dep)) continue;
                            if(required.size()>MAX_LIBRARIES) throw new IOException("Больше 64 библиотек с учётом вложенных.");
                            if(duplicates.contains(dep)) throw new IOException("Повтор записи в IPA: "+dep);
                            queue.addLast(dep);
                        }
                        app.libraries.put(path,bytes);
                        remaining-=bytes.length;
                    } catch(IOException e){
                        throw new IOException(path+" · "+lib.getSize()+" Б до выбора среза.\n"+
                            "До 8 МиБ на файл, всего до 16 МиБ.\n"+e.getMessage()+
                            "\n\nОсновная программа\n"+mainDetails,e);
                    }
                }
            } catch(IOException e){
                throw new IOException(app.title+" "+app.version+"\n"+app.bundle+"\n"+
                    "Файл: "+exec+" · "+image.getSize()+" Б\nБиблиотек в Frameworks: "+app.candidates+
                    "\n"+e.getMessage(),e);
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
