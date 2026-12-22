// SPDX-License-Identifier: MIT
package dev.machpocket;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.*;
import java.nio.channels.WritableByteChannel;

final class PackageFile {
    static final int MIB=1024*1024, MAX=64*MIB, MAX_LIBRARIES=64, LIB_BUDGET=1024*MIB, MAX_PAYLOAD=MAX+LIB_BUDGET+12+4*MAX_LIBRARIES;
    byte[] program;
    int candidates;
    // Keep only ranges and validated headers until the user chooses Run.
    static final class Slice {
        final String entry;
        final long offset;
        final int length;
        Slice(String entry,long offset,int length){
            this.entry=entry;this.offset=offset;this.length=length;
        }
    }
    final Map<String,Slice> libraries=new LinkedHashMap<>();
    private int headerSize(){
        return libraries.isEmpty()?0:libraries.size()==1?12:12+4*libraries.size();
    }
    int payloadSize(){
        int size=headerSize()+program.length;
        for(Slice lib:libraries.values()) size+=lib.length;
        return size;
    }
    byte[] writePayload(ByteBuffer buf) throws IOException {
        return writePayload(new WritableByteChannel(){
            public boolean isOpen(){return true;}
            public void close(){}
            public int write(ByteBuffer part){int n=part.remaining();buf.put(part);return n;}
        });
    }
    private static void send(WritableByteChannel out,ByteBuffer part) throws IOException {
        while(part.hasRemaining()) if(out.write(part)<=0) throw new IOException("Failed to write package.");
    }
    // Include the header, executable and every loaded library in the storage identity.
    byte[] writePayload(WritableByteChannel out) throws IOException {
        java.security.MessageDigest digest;
        try {digest=java.security.MessageDigest.getInstance("SHA-256");}
        catch(java.security.NoSuchAlgorithmException e){throw new IOException(e);}

        ByteBuffer buf=ByteBuffer.allocate(headerSize());
        buf.order(ByteOrder.LITTLE_ENDIAN);
        int n=libraries.size();
        if(n>0){
            buf.putInt(n==1?0x3344504d:0x3444504d).putInt(program.length);
            if(n>1) buf.putInt(n);
            for(Slice lib:libraries.values()) buf.putInt(lib.length);
        }
        buf.flip();
        digest.update(buf.asReadOnlyBuffer());
        digest.update(program);
        send(out,buf);
        send(out,ByteBuffer.wrap(program));
        if(n==0) return digest.digest();
        byte[] chunk=new byte[128*1024];
        try(ZipFile zip=new ZipFile(file)){
            for(Slice lib:libraries.values()){
                ZipEntry entry=zip.getEntry(lib.entry);
                if(entry==null) throw new IOException("Missing archive entry: "+lib.entry);
                try(DataInputStream in=new DataInputStream(zip.getInputStream(entry))){
                    skip(in,lib.offset);
                    for(int left=lib.length;left>0;){
                        if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                        int part=Math.min(chunk.length,left);
                        in.readFully(chunk,0,part);
                        digest.update(chunk,0,part);
                        send(out,ByteBuffer.wrap(chunk,0,part));
                        left-=part;
                    }
                }
            }
        }
        return digest.digest();
    }
    byte[] payload() throws IOException {
        ByteBuffer b=ByteBuffer.allocate(payloadSize());
        writePayload(b);
        return b.array();
    }
    private static void skip(DataInputStream in,long left) throws IOException {
        // InflaterInputStream.skip can inflate in very small chunks.
        if(left==0) return;
        byte[] scratch=new byte[(int)Math.min(left,128*1024)];
        while(left>0){
            if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            int part=(int)Math.min(left,scratch.length);
            in.readFully(scratch,0,part);
            left-=part;
        }
    }
    // A universal binary may contain large, irrelevant slices. Read the
    // architecture table first, then allocate only the chosen ARM64 slice.
    private static byte[] image(InputStream source,long length,int max) throws IOException {
        return image(source,length,max,null);
    }
    private static final class LibraryHeader {
        final String entry;
        final Set<String> available, imports=new LinkedHashSet<>();
        Slice slice;
        LibraryHeader(String entry,Set<String> available){this.entry=entry;this.available=available;}
    }
    private static byte[] image(InputStream source,long length,int max,LibraryHeader target) throws IOException {
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(source,65536))){
            if(length<32) throw new IOException("Mach-O file is too short: "+length+" B");
            byte[] head=new byte[32];
            in.readFully(head);
            ByteBuffer b=ByteBuffer.wrap(head);
            long offset=0;
            boolean fat=universal(b);
            if(fat){
                int n=b.getInt(4),step=b.getInt(0)==0xcafebabe?20:32;
                if(n<1 || n>64 || 8+n*step>length) throw new IOException("Corrupted Fat Mach-O table.");
                byte[] table=Arrays.copyOf(head,8+n*step);
                if(table.length>32) in.readFully(table,32,table.length-32);
                long[] range=arm(ByteBuffer.wrap(table).order(b.order()),length);
                long skip=range[0]-Math.max(32,table.length);
                if(skip<0 || skip>512L*MIB) throw new IOException("ARM64 slice offset out of range: "+range[0]+" B");
                skip(in,skip);
                offset=range[0];
                length=range[1];
                in.readFully(head);
            }
            if(target!=null || length>max){
                String reason="ARM64 size: "+length+" B.";
                long commands=Integer.toUnsignedLong(ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).getInt(20));
                if(commands>MIB || commands>length-32)
                    throw new IOException(reason+" Load commands table size is out of bounds.");
                byte[] header=Arrays.copyOf(head,32+(int)commands);
                in.readFully(header,32,(int)commands);
                try {
                    if(target==null) Compatibility.inspect(header);
                    else {
                        long sliceSize=length;
                        Compatibility.inspect(header,target.available,target.imports,true,(pos,size)->{
                            if(pos<header.length || pos>sliceSize-size || pos>LIB_BUDGET || size>16*MIB)
                                throw new IOException("Offset outside slice or table larger than 16 MiB.");
                            skip(in,pos-header.length);
                            byte[] blob=new byte[size];
                            in.readFully(blob);
                            return blob;
                        });
                    }
                } catch(InterruptedIOException e){throw e;}
                catch(IOException e){throw new IOException(reason+"\n"+e.getMessage(),e);}
                if(length>max) throw new IOException(reason+" ARM64 header read. Remaining budget: "+max/MIB+" MiB.");
                target.slice=new Slice(target.entry,offset,(int)length);
                return header;
            }
            byte[] data=Arrays.copyOf(head,(int)length);
            in.readFully(data,32,data.length-32);
            if(!fat && in.read()!=-1) throw new IOException("Invalid Mach-O length.");
            return data;
        }
    }
    String title="Mach-O", bundle="", version="", prefix="";
    File file;
    static byte[] read(InputStream input,int limit) throws IOException {
        try(InputStream in=input; ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[32768];
            for(int n;(n=in.read(buf))!=-1;){
                if(n>limit-out.size()) throw new IOException("File size limit exceeded.");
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
        if(n<1 || n>64 || 8+n*step>b.capacity()) throw new IOException("Corrupted Fat Mach-O table.");
        for(int i=0;i<n;i++){
            int p=8+i*step;
            if(b.getInt(p)!=0x100000c || (b.getInt(p+4)&0xffffff)>1) continue;
            long off=step==20?Integer.toUnsignedLong(b.getInt(p+8)):b.getLong(p+8);
            long size=step==20?Integer.toUnsignedLong(b.getInt(p+12)):b.getLong(p+16);
            if(off<8+n*step || size<32 || off>length-size)
                throw new IOException("Corrupted ARM64 slice.");
            return new long[]{off,size};
        }
        throw new IOException("Fat Mach-O has no plain ARM64 slice.");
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
                    if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Import canceled.");
                    if(copied>=nextCheck){
                        long free=tmp.getUsableSpace();
                        long need=Math.max(n,expected-copied);
                        if(need>free-128L*MIB)
                            throw new IOException("Not enough space for copy. Free: "+free/MIB+
                                " MiB, reserve: 128 MiB. Copied: "+copied/MIB+" MiB.");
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
            if(z.size()>100000) throw new IOException("Too many entries in IPA.");
            String folder=null;
            Enumeration<? extends ZipEntry> entries=z.entries();
            while(entries.hasMoreElements()){
                String[] parts=entries.nextElement().getName().split("/",4);
                if(parts.length<3 || !parts[0].equals("Payload") || !parts[1].endsWith(".app")) continue;
                if(folder!=null && !parts[1].equals(folder)) throw new IOException("Multiple .app bundles in IPA.");
                folder=parts[1];
            }
            if(folder==null) throw new IOException("IPA contains no Payload/*.app.");
            app.prefix="Payload/"+folder+"/";
            String base=folder.substring(0,folder.length()-4);
            ZipEntry info=z.getEntry(app.prefix+"Info.plist");
            Map<String,String> meta=info==null?Collections.emptyMap():Plist.parse(read(z.getInputStream(info),512*1024));
            String exec=meta.getOrDefault("CFBundleExecutable",base);
            if(!simple(exec)) throw new IOException("Invalid CFBundleExecutable.");
            app.title=meta.getOrDefault("CFBundleDisplayName",meta.getOrDefault("CFBundleName",base));
            app.bundle=meta.getOrDefault("CFBundleIdentifier","");
            app.version=meta.getOrDefault("CFBundleShortVersionString","");
            ZipEntry image=z.getEntry(app.prefix+exec);
            if(image==null || image.isDirectory()) throw new IOException("Executable not found in IPA: "+exec);
            try {
                app.program=image(z.getInputStream(image),image.getSize(),MAX);
            } catch(IOException e){
                throw new IOException(app.title+" "+app.version+"\n"+app.bundle+"\n"+
                    "File: "+exec+" · "+image.getSize()+" B\n"+e.getMessage(),e);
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
                    throw new IOException("Direct embedded dependencies: "+required.size()+", limit: "+MAX_LIBRARIES+".");
                for(String path:required)
                    if(duplicates.contains(path)) throw new IOException("Duplicate entry in IPA: "+path);
                int remaining=LIB_BUDGET;
                ArrayDeque<String> queue=new ArrayDeque<>(required);
                while(!queue.isEmpty()){
                    String path=queue.removeFirst();
                    ZipEntry lib=available.get(path);
                    try {
                        LibraryHeader target=new LibraryHeader(lib.getName(),available.keySet());
                        image(z.getInputStream(lib),lib.getSize(),remaining,target);
                        Slice slice=target.slice;
                        for(String dep:target.imports){
                            if(!required.add(dep)) continue;
                            if(required.size()>MAX_LIBRARIES) throw new IOException("More than 64 libraries including nested dependencies.");
                            if(duplicates.contains(dep)) throw new IOException("Duplicate entry in IPA: "+dep);
                            queue.addLast(dep);
                        }
                        app.libraries.put(path,slice);
                        remaining-=slice.length;
                    } catch(IOException e){
                        throw new IOException(path+" · "+lib.getSize()+" B before slice selection.\n"+
                            "Total library budget is 1 GiB.\n"+e.getMessage()+
                            "\n\nMain program\n"+mainDetails,e);
                    }
                }
            } catch(IOException e){
                throw new IOException(app.title+" "+app.version+"\n"+app.bundle+"\n"+
                    "File: "+exec+" · "+image.getSize()+" B\nLibraries in Frameworks: "+app.candidates+
                    "\n"+e.getMessage(),e);
            }
        }
        return app;
    }
    byte[] resource(String name) throws IOException {
        if(prefix.isEmpty() || !simple(name)) return null;
        try(ZipFile z=new ZipFile(file)){
            for(String suffix:new String[]{"","@3x.png","@2x.png",".png",".jpg",".jpeg"}){
                ZipEntry entry=z.getEntry(prefix+name+suffix);
                if(entry!=null && !entry.isDirectory()) return read(z.getInputStream(entry),4*1024*1024);
            }
        }
        return null;
    }
}
