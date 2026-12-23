// SPDX-License-Identifier: MIT
package dev.machpocket;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;


public final class Main extends Activity {
    private final int mint=0xff75efca, ink=0xff0c131d, white=0xffedf5ff, muted=0xffadbed1;
    private LinearLayout body;
    private TextView output, status;
    private Button pick, demo, pulse;
    private EditText arg;
    private CheckBox cpuGL,relayGL,fullGL;
    private TextureView expanded;
    private TextView overlay;
    private TextureView screen;
    private TextView metrics;
    private Button stopFrames;
    private Session active;
    private ScrollView root;
    private LinearLayout stage, library;
    private Button hello,linked,export,score,examples;
    private TextView libraryHeader;
    private Dialog fullscreen;
    private File temporary;
    private Thread importer;
    private TextView progress;
    private Button cancel;
    private final java.util.concurrent.atomic.AtomicBoolean cancelled=new java.util.concurrent.atomic.AtomicBoolean();
    private void stopImport(){
        cancelled.set(true);
        if(importer!=null) importer.interrupt();
        cancel.setEnabled(false);
        progress.setText("Canceling…");
    }
    private void hideProgress(){
        importer=null;
        progress.setVisibility(View.GONE);
        cancel.setVisibility(View.GONE);
    }
    private PackageFile current;
    private String report="MachPocket 0.14.0";
    private SharedPreferences saved;
    private final java.util.Map<String, Bitmap> images=new java.util.HashMap<>();
    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    private GradientDrawable shape(int color) {
        GradientDrawable s=new GradientDrawable(); s.setColor(color); s.setCornerRadius(dp(16)); return s;
    }
    private void add(View v,int top) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2); p.topMargin=dp(top); body.addView(v,p);
    }
    private TextView label(String text,int size,int color,int top) {
        TextView t=new TextView(this); t.setText(text); t.setTextSize(size); t.setTextColor(color); add(t,top); return t;
    }
    private Button action(String title,int bg,int color) {
        Button b=new Button(this); b.setText(title); b.setAllCaps(false); b.setTextSize(17);
        b.setMinHeight(dp(54)); b.setBackground(shape(bg)); b.setTextColor(color); add(b,12); return b;
    }
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        root=new ScrollView(this); root.setBackgroundColor(ink);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(0,i.getSystemWindowInsetTop(),0,i.getSystemWindowInsetBottom()); return i;
        });
        body=new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.setFocusableInTouchMode(true); body.requestFocus();
        body.setPadding(dp(22),dp(26),dp(22),dp(28)); root.addView(body); setContentView(root);
        label("ARM64     /     iOS Mach-O     •     0.14.0",13,mint,0).setTypeface(Typeface.MONOSPACE);
        label("MachPocket",36,white,10).setTypeface(Typeface.DEFAULT_BOLD);
        label("iOS ARM64 executables on Android. System API support is limited.",16,muted,6);
        pick=action("Pick IPA or Mach-O",mint,ink);
        cpuGL=new CheckBox(this);
        cpuGL.setText("CPU graphics test · clear and read pixels only");
        cpuGL.setTextColor(muted);
        cpuGL.setButtonTintList(android.content.res.ColorStateList.valueOf(mint));
        relayGL=new CheckBox(this);
        relayGL.setText("Android EGL relay · interactive graphics");
        relayGL.setTextColor(muted);
        relayGL.setButtonTintList(android.content.res.ColorStateList.valueOf(mint));
        add(relayGL,6);
        fullGL=new CheckBox(this);
        fullGL.setText("Full screen · Android EGL relay");
        fullGL.setButtonTintList(android.content.res.ColorStateList.valueOf(mint));
        fullGL.setTextColor(muted);
        add(fullGL,0);
        fullGL.setOnCheckedChangeListener((v,on)->{if(on) relayGL.setChecked(true);});
        add(cpuGL,0);
        relayGL.setOnCheckedChangeListener((v,on)->{if(on) cpuGL.setChecked(false);else fullGL.setChecked(false);});
        cpuGL.setOnCheckedChangeListener((v,on)->{if(on) relayGL.setChecked(false);});
        progress=label("",15,mint,12);
        cancel=action("Cancel import",0xff233449,white);
        cancel.setOnClickListener(v->stopImport());
        hideProgress();
        libraryHeader=label("LIBRARY",13,mint,26); libraryHeader.setLetterSpacing(.10f);
        this.saved=getSharedPreferences("library",MODE_PRIVATE);
        library=new LinearLayout(this); library.setOrientation(LinearLayout.VERTICAL);
        add(library,8); refreshLibrary();
        label("EXAMPLES",13,mint,26).setLetterSpacing(.10f);
        score=action("Score   ·   Objective-C counter",0xff314465,white);
        score.setOnClickListener(v->launch(null,"Score.ipa",null));
        pulse=action("Pulse   ·   UI and button taps",0xff233449,white);
        pulse.setOnClickListener(v->launch(null,"Pulse.ipa",null));
        examples=action("2 more examples  ＋",ink,mint);
        hello=action("Hello World   ·   Objective-C",0xff233449,white);
        hello.setOnClickListener(v->launch(null,"Hello",null));
        linked=action("Linked   ·   dylib library",0xff233449,white);
        linked.setOnClickListener(v->launch(null,"Linked.ipa",null));
        hello.setVisibility(View.GONE); linked.setVisibility(View.GONE);
        examples.setOnClickListener(v->{
            boolean show=hello.getVisibility()!=View.VISIBLE;
            hello.setVisibility(show?View.VISIBLE:View.GONE); linked.setVisibility(hello.getVisibility());
            examples.setText(show?"Hide examples  −":"2 more examples  ＋");
        });
        label("CONSOLE",13,mint,26).setLetterSpacing(.10f);
        arg=new EditText(this); arg.setHint("Argument  •  1 to 9 for Orbit"); arg.setTextSize(16);
        arg.setSingleLine(); arg.setHintTextColor(muted); arg.setTextColor(white);
        arg.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
        add(arg,18);

        demo=action("Run Orbit example",0xff233449,white);
        pick.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),1));
        demo.setOnClickListener(v->launch(null,"Orbit.ipa",null));
        status=label("OUTPUT",13,mint,26); status.setLetterSpacing(.10f);
        screen=new TextureView(this);
        screen.setVisibility(View.GONE);
        body.addView(screen,new LinearLayout.LayoutParams(-1,dp(300)));
        metrics=label("",14,mint,8);
        metrics.setVisibility(View.GONE);
        stopFrames=action("Stop animation",0xff233449,white);
        stopFrames.setVisibility(View.GONE);
        stopFrames.setOnClickListener(v->{if(active!=null) active.stopFrames();});
        output=label("Program output will appear here.",13,white,10);
        output.setTypeface(Typeface.MONOSPACE); output.setTextIsSelectable(true);
        output.setBackground(shape(0xff152130)); output.setPadding(dp(14),dp(16),dp(14),dp(16));
        output.setMinHeight(dp(96));
        export=action("Save report",0xff233449,white);
        export.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .setType("text/plain").putExtra(Intent.EXTRA_TITLE,"MachPocket-report.txt"),2));
        label("Up to 64 MiB per ARM64 slice. IPA import needs free space for the copy plus 128 MiB. Trusted builds only. 4 seconds without frame progress, plus up to 15 seconds for EGL startup.",14,muted,16);
        label("Hello World © 2018–2022 Mike Donaghy · MIT",13,muted,14).setOnClickListener(v->{
            try {
                String license=new String(PackageFile.read(getAssets().open("HELLO-LICENSE.txt"),8192),StandardCharsets.UTF_8);
                new AlertDialog.Builder(this).setMessage(license).setPositiveButton("OK",null).show();
            } catch(IOException ignored) {}
        });
    }
    private void refreshLibrary(){
        library.removeAllViews();
        java.util.Map<String,?> entries=saved.getAll();
        libraryHeader.setText("LIBRARY    /    "+entries.size());
        if(saved.getAll().isEmpty()){
            TextView hint=new TextView(this); hint.setTextColor(muted); hint.setTextSize(15);
            hint.setText("Pick a file and tap Save to launch it from here.");
            library.addView(hint);
        }
        java.util.List<String> ids=new java.util.ArrayList<>(entries.keySet());
        ids.sort((a,b)->String.valueOf(entries.get(a)).compareToIgnoreCase(String.valueOf(entries.get(b))));
        for(String id:ids){
            String name=saved.getString(id,"Mach-O");
            File file=new File(getFilesDir(),id);
            LinearLayout row=new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
            Button run=new Button(this); run.setText(name); run.setAllCaps(false); run.setMaxLines(2);
            run.setTextColor(white); run.setBackground(shape(0xff233449));
            run.setOnClickListener(v->launch(null,null,file));
            row.addView(run,new LinearLayout.LayoutParams(0,-2,1));
            Button remove=new Button(this); remove.setText("×"); remove.setTextColor(muted);
            remove.setTextSize(24); remove.setContentDescription("Remove "+name); remove.setBackgroundColor(ink);
            remove.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Remove from library?")
                .setMessage(name+"\nThe original file remains on your device.")
                .setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,i)->{
                    if(file.delete() || !file.exists()){
                        saved.edit().remove(id).apply(); refreshLibrary();
                    } else toast("Failed to remove saved copy.");
                }).show());
            row.addView(remove,new LinearLayout.LayoutParams(dp(54),dp(58))); library.addView(row);
        }
    }
    private void toast(String message){ Toast.makeText(this,message,Toast.LENGTH_SHORT).show(); }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK || data==null || data.getData()==null) return;
        Uri uri=data.getData();
        if(request==1) launch(uri,null,null);
        if(request==2) {
            String log=report;
            new Thread(()->{
                try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null) throw new IOException();
                    out.write(log.getBytes(StandardCharsets.UTF_8));
                    runOnUiThread(()->toast("Report saved"));
                } catch(Exception e){runOnUiThread(()->toast("Failed to save report"));}
            }).start();
        }
    }
    private void busy(boolean b) {
        for(View v:new View[]{cpuGL,relayGL,fullGL,pick,demo,pulse,score,examples,hello,linked,export,arg}) v.setEnabled(!b);
        for(int i=0;i<library.getChildCount();i++){
            View row=library.getChildAt(i);
            if(row instanceof LinearLayout) for(int j=0;j<2;j++) ((LinearLayout)row).getChildAt(j).setEnabled(!b);
        }
        status.setText(b?"CHECKING…":"OUTPUT");
    }
    private void closeSession() {
        if(active!=null) active.close();
        active=null;
        if(expanded!=null){
            expanded.setSurfaceTextureListener(null);
            expanded.setOnTouchListener(null);
            expanded=null; overlay=null;
        }
        if(fullscreen!=null) fullscreen.dismiss();
        fullscreen=null; stage=null;
        if(temporary!=null) temporary.delete();
        temporary=null; current=null; images.clear();
    }
    private void launch(Uri uri,String sample,File installed) {
        screen.setSurfaceTextureListener(null);
        screen.setVisibility(View.GONE);
        metrics.setVisibility(View.GONE);
        closeSession(); busy(true); output.setText("Reading file…");
        report="MachPocket 0.14.0  •  API "+Build.VERSION.SDK_INT+"  •  "+Build.MODEL+"\n"+new java.util.Date()+"\n";
        body.requestFocus();
        getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(arg.getWindowToken(),0);
        byte[] param=arg.getText().toString().getBytes(StandardCharsets.UTF_8);
        cancelled.set(false);
        if(uri!=null){
            progress.setText("Opening file…");
            progress.setVisibility(View.VISIBLE);
            cancel.setEnabled(true);
            cancel.setVisibility(View.VISIBLE);
            root.post(()->root.smoothScrollTo(0,0));
        }
        importer=new Thread(()->{
            File source=installed;
            long expected=-1;
            try {
                if(source==null && uri!=null){
                    try(android.content.res.AssetFileDescriptor fd=getContentResolver().openAssetFileDescriptor(uri,"r")){
                        if(fd==null) throw new IOException("Failed to open file.");
                        expected=fd.getLength();
                        final long total=expected;
                        source=PackageFile.copy(fd.createInputStream(),getCacheDir(),total,n->{
                            if(cancelled.get()) throw new InterruptedIOException("Import canceled.");
                            String size=total>0?" of "+((total-1)/PackageFile.MIB+1):"";
                            runOnUiThread(()->{
                                if(!cancelled.get()) progress.setText("Copied "+n/PackageFile.MIB+size+" MiB");
                            });
                        });
                    }
                    runOnUiThread(()->{if(!cancelled.get()) progress.setText("Checking contents…");});
                } else if(source==null) source=PackageFile.copy(getAssets().open(sample),getCacheDir());
                if(cancelled.get()) throw new InterruptedIOException();
                PackageFile app=PackageFile.open(source);
                if(app.title.equals("Mach-O")) app.title=sample!=null?sample:"Mach-O · "+app.program.length+" B";
                String meta=app.title+" "+app.version+"\n"+app.bundle+"\n"
                    +"Package: "+app.file.length()+" B · image: "+app.program.length+" B\n"
                    +"Selected libraries: "+app.libraries.size()+" of "+app.candidates+"\n";
                String details;
                try {details=meta+Compatibility.inspect(app.program,app.libraries.keySet());}
                catch(IOException e){ throw new IOException(meta+e.getMessage()); }
                runOnUiThread(()->{
                    hideProgress();
                    if(isDestroyed() || isFinishing()){ if(installed==null) app.file.delete();return; }
                    if(cancelled.get()){
                        if(installed==null) app.file.delete();
                        result("Import canceled.");return;
                    }
                    if(installed==null) temporary=app.file;
                    current=app; report+=details+"\n";
                    int index=0;
                    for(String path:app.libraries.keySet()) report+=(++index)+". "+path+"\n";
                    if(uri==null) start(app,param);
                    else new AlertDialog.Builder(this).setTitle("Compatibility check")
                        .setMessage(details+"\n\nRun and save only trusted code.")
                        .setNegativeButton("Cancel",(d,i)->result("Launch canceled."))
                        .setNeutralButton("Save",(d,i)->save(app))
                        .setOnCancelListener(d->result("Launch canceled."))
                        .setPositiveButton("Run",(d,i)->start(app,param)).show();
                });
            } catch(Exception ex) {
                long size=source!=null?source.length():expected;
                if(installed==null && source!=null) source.delete();
                runOnUiThread(()->{
                    hideProgress();
                    if(isDestroyed() || isFinishing()) return;
                    if(size>=0) report+="File size: "+size+" B\n";
                    result(cancelled.get()?"Import canceled.":"Failed to open file\n"+
                        (ex.getMessage()!=null?ex.getMessage():ex.getClass().getSimpleName()));
                });
            }
        },"package-import");
        importer.start();
    }
    private void save(PackageFile app){
        String id=java.util.UUID.randomUUID().toString()+".pkg";
        if(!app.file.renameTo(new File(getFilesDir(),id))){ result("Failed to save copy."); return; }
        temporary=null;
        saved.edit().putString(id,app.title+" "+app.version).apply(); refreshLibrary();
        result("Saved to library · "+app.title);
    }
    private void start(PackageFile app,byte[] param) {
        status.setText("RUNNING…"); output.setText("Starting ARM64…");
        boolean cpu=cpuGL.isChecked();
        report+="Graphics mode: "+(cpu?"CPU test":relayGL.isChecked()?"Android EGL relay":"EGL driver")+"\n";
        active=new Session(this,cpu,relayGL.isChecked());
        active.open(app,param);
    }
    void prepareScreen(PixelRelay relay){
        if(active==null || !active.owns(relay) || isDestroyed()) return;
        boolean full=fullGL.isChecked();
        if(full){
            fullscreen=new Dialog(this,android.R.style.Theme_Material_NoActionBar_Fullscreen);
            FrameLayout panel=new FrameLayout(this);
            panel.setBackgroundColor(ink);
            expanded=new TextureView(this);
            panel.addView(expanded,new FrameLayout.LayoutParams(-1,-1));
            LinearLayout bar=new LinearLayout(this);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setPadding(dp(16),dp(8),dp(12),dp(24));
            bar.setBackgroundColor(0x9a07111b);
            overlay=new TextView(this);
            overlay.setTextColor(mint);
            overlay.setTextSize(13);
            overlay.setText("Waiting for display sync…");
            bar.addView(overlay,new LinearLayout.LayoutParams(0,-2,1));
            Button stop=new Button(this);
            stop.setText("Stop");
            stop.setTextColor(white);
            stop.setAllCaps(false);
            stop.setBackground(shape(0xff233449));
            stop.setOnClickListener(v->{if(active!=null) active.stopFrames();});
            bar.addView(stop,new LinearLayout.LayoutParams(dp(84),dp(46)));
            panel.addView(bar,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
            fullscreen.setContentView(panel);
            fullscreen.setOnCancelListener(d->{if(active!=null) active.stopFrames();});
            report+="Full-screen graphics\n";
        } else {
            int side=Math.max(1,body.getWidth()-body.getPaddingLeft()-body.getPaddingRight());
            screen.setLayoutParams(new LinearLayout.LayoutParams(-1,side));
        }
        TextureView target=full?expanded:screen;
        target.setSurfaceTextureListener(new TextureView.SurfaceTextureListener(){
            public void onSurfaceTextureAvailable(SurfaceTexture t,int w,int h){relay.available(t);}
            public void onSurfaceTextureUpdated(SurfaceTexture t){relay.updated();}
            public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){}
            public boolean onSurfaceTextureDestroyed(SurfaceTexture t){return true;}
        });
        target.setOnTouchListener((v,e)->{
            int action=e.getActionMasked();
            boolean down=action!=MotionEvent.ACTION_UP && action!=MotionEvent.ACTION_CANCEL;
            v.getParent().requestDisallowInterceptTouchEvent(down);
            int omit=action==MotionEvent.ACTION_POINTER_UP?e.getActionIndex():-1;
            int first=-1,second=-1;
            for(int i=0;down && i<e.getPointerCount();i++){
                if(i==omit) continue;
                if(first<0 || e.getPointerId(i)<e.getPointerId(first)){second=first;first=i;}
                else if(second<0 || e.getPointerId(i)<e.getPointerId(second)) second=i;
            }
            int count=second>=0?2:first>=0?1:0;
            if(first<0) first=0;
            if(second<0) second=first;
            relay.touched(coord(e.getX(first),v.getWidth()),coord(e.getY(first),v.getHeight()),
                coord(e.getX(second),v.getWidth()),coord(e.getY(second),v.getHeight()),count);
            if(action==MotionEvent.ACTION_UP) v.performClick();
            return true;
        });
        stopFrames.setVisibility(View.VISIBLE);
        if(full){showImmersive();return;}
        screen.setVisibility(View.VISIBLE);
        metrics.setVisibility(View.VISIBLE);
        metrics.setText("Waiting for display sync…");
        if(screen.isAvailable()) relay.available(screen.getSurfaceTexture());
        root.post(()->root.scrollTo(0,status.getTop()));
    }
    private static int coord(float x,int size){
        return Math.max(0,Math.min(511,(int)(512*x/Math.max(1,size))));
    }
    void timing(PixelRelay relay,String text){
        if(active!=null && active.owns(relay)){metrics.setText(text);if(overlay!=null) overlay.setText(text);active.heartbeat();}
    }
    void result(String text) {
        if(isDestroyed()) return;
        busy(false);
        stopFrames.setVisibility(View.GONE);
        screen.setOnTouchListener(null);
        if(active!=null && text.startsWith("MPUI1\n")){
            if(render(text)) return;
            text="Unsupported scene or missing image resource.";
        }
        report+="\nResult\n"+text;
        screen.setSurfaceTextureListener(null);
        closeSession(); output.setText(text);
        output.post(()->root.smoothScrollTo(0,Math.max(0,status.getTop()-dp(12))));
    }
    private void showWindow(){
        fullscreen=new Dialog(this,android.R.style.Theme_Material_NoActionBar_Fullscreen);
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true);
        stage=new LinearLayout(this); stage.setOrientation(LinearLayout.VERTICAL); stage.setGravity(Gravity.CENTER);
        stage.setPadding(dp(24),dp(64),dp(24),dp(48)); stage.setBackgroundColor(ink);
        scroll.addView(stage); fullscreen.setContentView(scroll);
        fullscreen.setOnCancelListener(d->closeGuest());
        fullscreen.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        showImmersive();
    }
    byte[] guestEvent(int action){
        String[] fields=new String[16];
        if(stage!=null) for(int i=0;i<stage.getChildCount();i++){
            View v=stage.getChildAt(i);
            if(v instanceof EditText) fields[(Integer)v.getTag()]=((EditText)v).getText().toString();
        }
        return Scene.event(action,fields);
    }
    private void showImmersive(){
        fullscreen.show();
        Window win=fullscreen.getWindow();
        win.setLayout(-1,-1);
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController c=win.getInsetsController();
            if(c!=null){
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                c.hide(WindowInsets.Type.systemBars());
            }
        } else win.getDecorView().setSystemUiVisibility(5894);
        report+="Window opened.\n";
    }
    private Bitmap resource(String name){
        if(images.containsKey(name)) return images.get(name);
        if(current==null || images.size()>=4) return null;
        try{
            byte[] data=current.resource(name);
            if(data==null) return null;
            BitmapFactory.Options opts=new BitmapFactory.Options(); opts.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(data,0,data.length,opts);
            if(opts.outWidth<1 || opts.outHeight<1 || opts.outWidth>4096 || opts.outHeight>4096 ||
                !("image/png".equals(opts.outMimeType) || "image/jpeg".equals(opts.outMimeType))) return null;
            opts.inJustDecodeBounds=false; opts.inSampleSize=1;
            while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>512) opts.inSampleSize*=2;
            Bitmap img=BitmapFactory.decodeByteArray(data,0,data.length,opts);
            images.put(name,img);return img;
        }catch(IOException e){return null;}
    }
    private boolean render(String snapshot) {

        String[] rows=Scene.parse(snapshot);
        if(rows==null) return false;
        if(stage==null) showWindow();
        stage.removeAllViews();
        for(int i=1;i<rows.length;i++){
            String row=rows[i];
            if(row.charAt(0)=='H') continue;
            String value=row.substring(4);
            final int index=Integer.parseInt(row.substring(1,3));
            TextView t=new TextView(this);
            t.setTextColor(white); t.setTextSize(26); t.setGravity(Gravity.CENTER);
            t.setTypeface(Typeface.DEFAULT_BOLD); t.setText(value);
            View item;
            if(row.charAt(0)=='T'){
                EditText input=new EditText(this);
                int split=value.indexOf('\t');
                input.setTag(index);
                input.setSingleLine(true);
                input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
                input.setHint(value.substring(0,split));
                input.setText(value.substring(split+1));
                input.setTextColor(white); input.setHintTextColor(muted);
                input.setTextSize(19); input.setMinHeight(dp(54));
                input.setPadding(dp(16),dp(10),dp(16),dp(10));
                input.setBackground(shape(0xff223044));
                input.setFilters(new android.text.InputFilter[]{(src,start,end,dst,left,right)->{
                    String next=dst.subSequence(0,left).toString()+src.subSequence(start,end)+dst.subSequence(right,dst.length());
                    if(next.indexOf(0)>=0 || next.getBytes(StandardCharsets.UTF_8).length>255){
                        input.setError("Maximum 255 UTF-8 bytes");
                        return dst.subSequence(left,right);
                    }
                    return null;
                }});
                item=input;
            } else if(row.charAt(0)=='I') {
                ImageView image=new ImageView(this);
                switch(value) {
                    case "heart.fill": image.setImageResource(R.drawable.heart); break;
                    case "star.fill": image.setImageResource(R.drawable.star); break;
                    case "bolt.fill": image.setImageResource(R.drawable.bolt); break;
                    default:
                        Bitmap bmp=resource(value);
                        if(bmp==null) return false;
                        image.setAdjustViewBounds(true); image.setMaxHeight(dp(200)); image.setImageBitmap(bmp);
                }
                image.setContentDescription(value); item=image;
            } else if(row.charAt(0)=='B' || row.charAt(0)=='D') {
                t=new Button(this); t.setText(value); t.setAllCaps(false); t.setTextSize(17);
                t.setMinHeight(dp(52)); t.setTextColor(ink); t.setBackground(shape(mint));
                if(row.charAt(0)=='D'){
                    t.setEnabled(false); t.setTextColor(muted); t.setBackground(shape(0xff223044));
                } else t.setOnClickListener(v->{ if(active!=null) active.tap(index); });
                item=t;
            } else item=t;
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2); lp.topMargin=dp(12);
            stage.addView(item,lp);
        }
        Button exit=new Button(this);
        exit.setBackground(shape(0xff233449)); exit.setText("Close window"); exit.setTextColor(white);
        exit.setAllCaps(false); exit.setOnClickListener(v->{ closeGuest(); root.post(()->root.smoothScrollTo(0,0)); });
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(20);
        stage.addView(exit,lp);


        return true;
    }
    private void closeGuest(){
        if(active!=null) active.lifecycle(252);
    }
    @Override protected void onResume(){
        super.onResume();
        if(active!=null && stage!=null) active.lifecycle(251);
    }
    @Override protected void onPause(){
        if(active!=null && stage!=null) active.lifecycle(250);
        if(active!=null && stopFrames!=null && stopFrames.getVisibility()==View.VISIBLE) active.stopFrames();
        super.onPause();
    }
    @Override public void onDestroy() { if(importer!=null) stopImport(); closeSession(); super.onDestroy(); }
}
