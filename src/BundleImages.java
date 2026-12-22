// SPDX-License-Identifier: MIT
package dev.machpocket;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLUtils;
import static android.opengl.GLES20.GL_TEXTURE_2D;
import java.io.IOException;

// Called only on the EGL thread. The guest supplies a flat bundle name.
final class BundleImages implements FrameStream.TextureSource {
    private final PackageFile app;
    BundleImages(PackageFile app){this.app=app;}
    public void upload(String name){
        byte[] raw;
        try {raw=app.resource(name);}
        catch(IOException e){throw new IllegalArgumentException("Unreadable image",e);}
        if(raw==null) throw new IllegalArgumentException("Image not found: "+name);
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(raw,0,raw.length,opts);
        if(opts.outWidth<1 || opts.outHeight<1 || opts.outWidth>4096 || opts.outHeight>4096 ||
           !("image/png".equals(opts.outMimeType) || "image/jpeg".equals(opts.outMimeType)))
            throw new IllegalArgumentException("Expected PNG or JPEG up to 4096 px");
        opts.inJustDecodeBounds=false;
        opts.inScaled=false;
        opts.inPreferredConfig=Bitmap.Config.ARGB_8888;
        opts.inSampleSize=1;
        while(Math.max(opts.outWidth,opts.outHeight)>1024*opts.inSampleSize) opts.inSampleSize*=2;
        Bitmap bitmap=BitmapFactory.decodeByteArray(raw,0,raw.length,opts);
        if(bitmap==null) throw new IllegalArgumentException("Image decode failed");
        try {GLUtils.texImage2D(GL_TEXTURE_2D,0,bitmap,0);}
        finally {bitmap.recycle();}
    }
}
