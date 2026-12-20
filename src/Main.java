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
        progress.setText("Отмена…");
    }
    private void hideProgress(){
        importer=null;
        progress.setVisibility(View.GONE);
        cancel.setVisibility(View.GONE);
    }
    private PackageFile current;
    private String report="MachPocket 0.7.0";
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
        label("ARM64     /     iOS Mach-O     •     0.7.0",13,mint,0).setTypeface(Typeface.MONOSPACE);
        label("MachPocket",36,white,10).setTypeface(Typeface.DEFAULT_BOLD);
        label("Программы ARM64 для iOS на Android. Поддержка системных функций ограничена.",16,muted,6);
        pick=action("Выбрать IPA или Mach-O",mint,ink);
        progress=label("",15,mint,12);
        cancel=action("Отменить импорт",0xff233449,white);
        cancel.setOnClickListener(v->stopImport());
        hideProgress();
        libraryHeader=label("БИБЛИОТЕКА",13,mint,26); libraryHeader.setLetterSpacing(.10f);
        this.saved=getSharedPreferences("library",MODE_PRIVATE);
        library=new LinearLayout(this); library.setOrientation(LinearLayout.VERTICAL);
        add(library,8); refreshLibrary();
        label("ПРИМЕРЫ",13,mint,26).setLetterSpacing(.10f);
        score=action("Score   ·   счётчик на Objective-C",0xff314465,white);
        score.setOnClickListener(v->launch(null,"Score.ipa",null));
        pulse=action("Pulse   ·   интерфейс и нажатия",0xff233449,white);
        pulse.setOnClickListener(v->launch(null,"Pulse.ipa",null));
        examples=action("Ещё 2 примера  ＋",ink,mint);
        hello=action("Hello World   ·   Objective-C",0xff233449,white);
        hello.setOnClickListener(v->launch(null,"Hello",null));
        linked=action("Linked   ·   библиотека dylib",0xff233449,white);
        linked.setOnClickListener(v->launch(null,"Linked.ipa",null));
        hello.setVisibility(View.GONE); linked.setVisibility(View.GONE);
        examples.setOnClickListener(v->{
            boolean show=hello.getVisibility()!=View.VISIBLE;
            hello.setVisibility(show?View.VISIBLE:View.GONE); linked.setVisibility(hello.getVisibility());
            examples.setText(show?"Свернуть примеры  −":"Ещё 2 примера  ＋");
        });
        label("КОНСОЛЬ",13,mint,26).setLetterSpacing(.10f);
        arg=new EditText(this); arg.setHint("Аргумент  •  для Orbit от 1 до 9"); arg.setTextSize(16);
        arg.setSingleLine(); arg.setHintTextColor(muted); arg.setTextColor(white);
        arg.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
        add(arg,18);

        demo=action("Запустить пример Orbit",0xff233449,white);
        pick.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),1));
        demo.setOnClickListener(v->launch(null,"Orbit.ipa",null));
        status=label("ВЫВОД",13,mint,26); status.setLetterSpacing(.10f);
        output=label("Здесь появится результат программы.",13,white,10);
        output.setTypeface(Typeface.MONOSPACE); output.setTextIsSelectable(true);
        output.setBackground(shape(0xff152130)); output.setPadding(dp(14),dp(16),dp(14),dp(16));
        output.setMinHeight(dp(96));
        export=action("Сохранить отчёт",0xff233449,white);
        export.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .setType("text/plain").putExtra(Intent.EXTRA_TITLE,"MachPocket-report.txt"),2));
        label("До 64 МиБ на срез ARM64. Для IPA нужна свободная память на диске под копию и ещё 128 МиБ. Только доверенные сборки. Лимит вызова — 4 секунды.",14,muted,16);
        label("Hello World © 2018–2022 Mike Donaghy · MIT",13,muted,14).setOnClickListener(v->{
            try {
                String license=new String(PackageFile.read(getAssets().open("HELLO-LICENSE.txt"),8192),StandardCharsets.UTF_8);
                new AlertDialog.Builder(this).setMessage(license).setPositiveButton("ОК",null).show();
            } catch(IOException ignored) {}
        });
    }
    private void refreshLibrary(){
        library.removeAllViews();
        java.util.Map<String,?> entries=saved.getAll();
        libraryHeader.setText("БИБЛИОТЕКА    /    "+entries.size());
        if(saved.getAll().isEmpty()){
            TextView hint=new TextView(this); hint.setTextColor(muted); hint.setTextSize(15);
            hint.setText("Выберите файл и нажмите «Сохранить», чтобы запускать его отсюда.");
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
            remove.setTextSize(24); remove.setContentDescription("Удалить "+name); remove.setBackgroundColor(ink);
            remove.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Удалить из библиотеки?")
                .setMessage(name+"\nИсходный файл останется на устройстве.")
                .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,i)->{
                    if(file.delete() || !file.exists()){
                        saved.edit().remove(id).apply(); refreshLibrary();
                    } else toast("Не удалось удалить копию.");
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
                    runOnUiThread(()->toast("Отчёт сохранён"));
                } catch(Exception e){runOnUiThread(()->toast("Не удалось сохранить отчёт"));}
            }).start();
        }
    }
    private void busy(boolean b) {
        for(View v:new View[]{pick,demo,pulse,score,examples,hello,linked,export,arg}) v.setEnabled(!b);
        for(int i=0;i<library.getChildCount();i++){
            View row=library.getChildAt(i);
            if(row instanceof LinearLayout) for(int j=0;j<2;j++) ((LinearLayout)row).getChildAt(j).setEnabled(!b);
        }
        status.setText(b?"ПРОВЕРКА…":"ВЫВОД");
    }
    private void closeSession() {
        if(active!=null) active.close();
        active=null;
        if(fullscreen!=null) fullscreen.dismiss();
        fullscreen=null; stage=null;
        if(temporary!=null) temporary.delete();
        temporary=null; current=null; images.clear();
    }
    private void launch(Uri uri,String sample,File installed) {
        closeSession(); busy(true); output.setText("Чтение файла…");
        report="MachPocket 0.7.0  •  API "+Build.VERSION.SDK_INT+"  •  "+Build.MODEL+"\n"+new java.util.Date()+"\n";
        body.requestFocus();
        getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(arg.getWindowToken(),0);
        byte[] param=arg.getText().toString().getBytes(StandardCharsets.UTF_8);
        cancelled.set(false);
        if(uri!=null){
            progress.setText("Открываю файл…");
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
                        if(fd==null) throw new IOException("Не удалось открыть файл.");
                        expected=fd.getLength();
                        final long total=expected;
                        source=PackageFile.copy(fd.createInputStream(),getCacheDir(),total,n->{
                            if(cancelled.get()) throw new InterruptedIOException("Импорт отменён.");
                            String size=total>0?" из "+((total-1)/PackageFile.MIB+1):"";
                            runOnUiThread(()->{
                                if(!cancelled.get()) progress.setText("Скопировано "+n/PackageFile.MIB+size+" МиБ");
                            });
                        });
                    }
                    runOnUiThread(()->{if(!cancelled.get()) progress.setText("Проверяю содержимое…");});
                } else if(source==null) source=PackageFile.copy(getAssets().open(sample),getCacheDir());
                if(cancelled.get()) throw new InterruptedIOException();
                PackageFile app=PackageFile.open(source);
                if(app.title.equals("Mach-O")) app.title=sample!=null?sample:"Mach-O · "+app.program.length+" Б";
                String meta=app.title+" "+app.version+"\n"+app.bundle+"\n"
                    +"Пакет: "+app.file.length()+" Б · образ: "+app.program.length+" Б\n"
                    +"Выбрано библиотек: "+app.libraries.size()+" из "+app.candidates+"\n";
                String details;
                try {details=meta+Compatibility.inspect(app.program,app.libraries.keySet());}
                catch(IOException e){ throw new IOException(meta+e.getMessage()); }
                runOnUiThread(()->{
                    hideProgress();
                    if(isDestroyed() || isFinishing()){ if(installed==null) app.file.delete();return; }
                    if(cancelled.get()){
                        if(installed==null) app.file.delete();
                        result("Импорт отменён.");return;
                    }
                    if(installed==null) temporary=app.file;
                    current=app; report+=details+"\n";
                    int index=0;
                    for(String path:app.libraries.keySet()) report+=(++index)+". "+path+"\n";
                    if(uri==null) start(app,param);
                    else new AlertDialog.Builder(this).setTitle("Проверка совместимости")
                        .setMessage(details+"\n\nЗапускайте и сохраняйте только доверенный код.")
                        .setNegativeButton("Отмена",(d,i)->result("Запуск отменён."))
                        .setNeutralButton("Сохранить",(d,i)->save(app))
                        .setOnCancelListener(d->result("Запуск отменён."))
                        .setPositiveButton("Запустить",(d,i)->start(app,param)).show();
                });
            } catch(Exception ex) {
                long size=source!=null?source.length():expected;
                if(installed==null && source!=null) source.delete();
                runOnUiThread(()->{
                    hideProgress();
                    if(isDestroyed() || isFinishing()) return;
                    if(size>=0) report+="Размер файла: "+size+" Б\n";
                    result(cancelled.get()?"Импорт отменён.":"Не удалось открыть файл\n"+
                        (ex.getMessage()!=null?ex.getMessage():ex.getClass().getSimpleName()));
                });
            }
        },"package-import");
        importer.start();
    }
    private void save(PackageFile app){
        String id=java.util.UUID.randomUUID().toString()+".pkg";
        if(!app.file.renameTo(new File(getFilesDir(),id))){ result("Не удалось сохранить копию."); return; }
        temporary=null;
        saved.edit().putString(id,app.title+" "+app.version).apply(); refreshLibrary();
        result("Сохранено в библиотеке · "+app.title);
    }
    private void start(PackageFile app,byte[] param) {
        status.setText("ВЫПОЛНЕНИЕ…"); output.setText("Запуск ARM64…");
        active=new Session(this);
        active.open(app,param);
    }
    void result(String text) {
        if(isDestroyed()) return;
        busy(false);
        if(active!=null && text.startsWith("MPUI1\n")){
            if(render(text)) return;
            text="Неподдерживаемая сцена или отсутствует ресурс изображения.";
        }
        report+="\nРезультат\n"+text;
        closeSession(); output.setText(text);
        output.post(()->root.smoothScrollTo(0,Math.max(0,status.getTop()-dp(12))));
    }
    private void showWindow(){
        fullscreen=new Dialog(this,android.R.style.Theme_Material_NoActionBar_Fullscreen);
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true);
        stage=new LinearLayout(this); stage.setOrientation(LinearLayout.VERTICAL); stage.setGravity(Gravity.CENTER);
        stage.setPadding(dp(24),dp(64),dp(24),dp(48)); stage.setBackgroundColor(ink);
        scroll.addView(stage); fullscreen.setContentView(scroll);
        fullscreen.setOnCancelListener(d->result("Окно закрыто."));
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
        report+="Окно открыто.\n";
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
            String value=row.substring(4);
            final int index=Integer.parseInt(row.substring(1,3));
            TextView t=new TextView(this);
            t.setTextColor(white); t.setTextSize(26); t.setGravity(Gravity.CENTER);
            t.setTypeface(Typeface.DEFAULT_BOLD); t.setText(value);
            View item;
            if(row.charAt(0)=='I') {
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
        exit.setBackground(shape(0xff233449)); exit.setText("Закрыть окно"); exit.setTextColor(white);
        exit.setAllCaps(false); exit.setOnClickListener(v->{ result("Окно закрыто."); root.post(()->root.smoothScrollTo(0,0)); });
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(20);
        stage.addView(exit,lp);


        return true;
    }
    @Override public void onDestroy() { if(importer!=null) stopImport(); closeSession(); super.onDestroy(); }
}
