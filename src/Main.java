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
import java.util.UUID;

public final class Main extends Activity {
    private final int mint=0xff75efca, ink=0xff0c131d, white=0xffedf5ff, muted=0xffadbed1;
    private LinearLayout body;
    private TextView output, status;
    private Button pick, demo;
    private EditText arg;
    private ServiceConnection active;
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
        ScrollView root=new ScrollView(this); root.setBackgroundColor(ink);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(0,i.getSystemWindowInsetTop(),0,i.getSystemWindowInsetBottom()); return i;
        });
        body=new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(22),dp(26),dp(22),dp(28)); root.addView(body); setContentView(root);
        label("ARM64     /     iOS Mach-O     •     0.1",13,mint,0).setTypeface(Typeface.MONOSPACE);
        label("MachPocket",36,white,10).setTypeface(Typeface.DEFAULT_BOLD);
        label("Запуск небольших консольных программ без образа iOS. Приложения с UIKit и Swift не поддерживаются.",16,muted,6);
        arg=new EditText(this); arg.setHint("Аргумент  •  для Orbit от 1 до 9"); arg.setTextSize(16);
        arg.setSingleLine(); arg.setHintTextColor(muted); arg.setTextColor(white);
        arg.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
        add(arg,18);
        pick=action("Выбрать IPA или Mach-O",mint,ink);
        demo=action("Запустить пример Orbit",0xff233449,white);
        pick.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),1));
        demo.setOnClickListener(v->launch(null));
        status=label("ВЫВОД",13,mint,26); status.setLetterSpacing(.10f);
        output=label("Здесь появится результат программы.",13,white,10);
        output.setTypeface(Typeface.MONOSPACE); output.setTextIsSelectable(true);
        output.setBackground(shape(0xff152130)); output.setPadding(dp(14),dp(16),dp(14),dp(16));
        output.setMinHeight(dp(96));
        label("Только доверенные файлы до 384 КиБ. Каждый запуск проходит в отдельном процессе. Лимит времени — 4 секунды.",14,muted,16);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request!=1 || result!=RESULT_OK || data==null || data.getData()==null) return;
        Uri uri=data.getData();
        new AlertDialog.Builder(this).setTitle("Запустить нативный код?")
            .setMessage("Подпись файла не проверяется. Выбирайте только собственные сборки или файлы из доверенного источника.")
            .setNegativeButton("Отмена",null).setPositiveButton("Запустить",(d,i)->launch(uri)).show();
    }
    private void busy(boolean b) {
        pick.setEnabled(!b); demo.setEnabled(!b); arg.setEnabled(!b);
        status.setText(b?"ВЫПОЛНЕНИЕ…":"ВЫВОД");
    }
    private void launch(Uri uri) {
        busy(true); output.setText("Чтение файла…");
        byte[] param=arg.getText().toString().getBytes(StandardCharsets.UTF_8);
        new Thread(()->{
            try {
                InputStream in=uri==null?getAssets().open("Orbit.ipa"):getContentResolver().openInputStream(uri);
                if (in==null) throw new IOException("Не удалось открыть файл.");
                byte[] program=PackageFile.load(in);
                runOnUiThread(()->{ if (!isDestroyed()) start(program,param); });
            } catch (Exception ex) { runOnUiThread(()->{ busy(false); output.setText(ex.toString()); }); }
        }).start();
    }
    private void finishRun(ServiceConnection connection,String message) {
        if (active!=connection) return;
        active=null;
        unbindService(connection);
        busy(false); output.setText(message);
    }
    private void start(byte[] program,byte[] param) {
        output.setText("Запуск ARM64…");
        ServiceConnection link=new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name,IBinder remote) {
                if (active!=this) return;
                new Thread(()->{
                    Parcel in=Parcel.obtain(),out=Parcel.obtain();
                    try {
                        in.writeByteArray(program); in.writeByteArray(param);
                        if (!remote.transact(IBinder.FIRST_CALL_TRANSACTION,in,out,0)) throw new IOException();
                        out.readException();
                        String result=new String(out.createByteArray(),StandardCharsets.UTF_8);
                        runOnUiThread(()->finishRun(this,result));
                    } catch (Exception e) {
                        runOnUiThread(()->finishRun(this,"Ошибка выполнения или превышен лимит времени."));
                    } finally { in.recycle(); out.recycle(); }
                }).start();
            }
            @Override public void onServiceDisconnected(ComponentName name) {
                finishRun(this,"Процесс завершился аварийно или истекли 4 секунды.");
            }
        };
        active=link;
        try {
            if (bindIsolatedService(new Intent(this,Worker.class),BIND_AUTO_CREATE,
                    "job"+UUID.randomUUID().toString().replace("-",""),getMainExecutor(),link)) {
                output.postDelayed(()->finishRun(link,"Истекло время ожидания процесса."),8000);
                return;
            }
        } catch (RuntimeException ignored) {}
        active=null; busy(false); output.setText("Android не создал изолированный процесс.");
    }
    @Override public void onDestroy() {
        if (active!=null) { unbindService(active); active=null; }
        super.onDestroy();
    }
}
