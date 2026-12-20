// SPDX-License-Identifier: MIT
package dev.machpocket;
import java.io.*;
import java.util.zip.*;

final class PackageFile {
    static final int MAX = 8 * 1024 * 1024;
    static byte[] read(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n=in.read(buf))!=-1;) {
            if (n>limit-out.size()) throw new IOException("Превышен лимит размера файла.");
            out.write(buf,0,n);
        }
        return out.toByteArray();
    }

    // Read a single top-level executable in memory. Never unpack paths to disk.
    static byte[] load(InputStream input) throws IOException {
        try (BufferedInputStream in=new BufferedInputStream(input)) {
            in.mark(4);
            boolean zip=in.read()=='P' && in.read()=='K';
            in.reset();
            if (!zip) return read(in,MAX);
            try (ZipInputStream z=new ZipInputStream(in)) {
                int budget=32*1024*1024, count=0;
                for (ZipEntry e; (e=z.getNextEntry())!=null;) {
                    if (++count>1024) throw new IOException("Слишком много файлов в IPA.");
                    String[] path=e.getName().split("/",-1);
                    boolean candidate=path.length==3 && path[0].equals("Payload") &&
                        path[1].equals(path[2]+".app") && !path[2].isEmpty();
                    if (candidate) return read(z,MAX);
                    byte[] buf=new byte[8192];
                    for (int n; (n=z.read(buf))!=-1;) {
                        budget-=n;
                        if (budget<0) throw new IOException("Превышен лимит распаковки IPA.");
                    }
                }
            }
        }
        throw new IOException("Нужен файл Payload/Имя.app/Имя внутри IPA.");
    }
}
