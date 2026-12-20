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
    private LinearLayout stage;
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
        label("ARM64     /     iOS Mach-O     •     0.2",13,mint,0).setTypeface(Typeface.MONOSPACE);
        label("MachPocket",36,white,10).setTypeface(Typeface.DEFAULT_BOLD);
        label("Запуск ARM64-программ без образа iOS. Поддерживаются отдельные функции UIKit и Foundation.",16,muted,6);
        pulse=action("Открыть Pulse  ·  кнопки и графика",mint,ink);
        pulse.setOnClickListener(v->launch(null,"Pulse.ipa"));
        pick=action("Выбрать IPA или Mach-O",0xff233449,white);
        label("КОНСОЛЬ",13,mint,26).setLetterSpacing(.10f);
        arg=new EditText(this); arg.setHint("Аргумент  •  для Orbit от 1 до 9"); arg.setTextSize(16);
        arg.setSingleLine(); arg.setHintTextColor(muted); arg.setTextColor(white);
        arg.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
        add(arg,18);

        demo=action("Запустить пример Orbit",0xff233449,white);
        pick.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),1));
        demo.setOnClickListener(v->launch(null,"Orbit.ipa"));
        stage=new LinearLayout(this);
        stage.setOrientation(LinearLayout.VERTICAL);
        stage.setBackground(shape(0xff152130)); stage.setPadding(dp(20),dp(24),dp(20),dp(24));
        add(stage,20); stage.setVisibility(View.GONE);
        status=label("ВЫВОД",13,mint,26); status.setLetterSpacing(.10f);
        output=label("Здесь появится результат программы.",13,white,10);
        output.setTypeface(Typeface.MONOSPACE); output.setTextIsSelectable(true);
        output.setBackground(shape(0xff152130)); output.setPadding(dp(14),dp(16),dp(14),dp(16));
        output.setMinHeight(dp(96));
        label("Исполняемый файл до 8 МиБ. Только доверенные сборки. Каждый вызов ограничен четырьмя секундами.",14,muted,16);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request==1 && result==RESULT_OK && data!=null && data.getData()!=null)
            launch(data.getData(),null);
    }
    private void busy(boolean b) {
        pick.setEnabled(!b); demo.setEnabled(!b); pulse.setEnabled(!b); arg.setEnabled(!b);
        status.setText(b?"ПРОВЕРКА…":"ВЫВОД");
    }
    private void closeSession() {
        if(active!=null) active.close();
        active=null;
        stage.removeAllViews(); stage.setVisibility(View.GONE);
        output.setVisibility(View.VISIBLE); status.setVisibility(View.VISIBLE);
    }
    private void launch(Uri uri,String sample) {
        closeSession(); busy(true); output.setText("Чтение файла…");
        body.requestFocus();
        getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(arg.getWindowToken(),0);
        byte[] param=arg.getText().toString().getBytes(StandardCharsets.UTF_8);
        new Thread(()->{
            try {
                InputStream in=uri==null?getAssets().open(sample):getContentResolver().openInputStream(uri);
                if (in==null) throw new IOException("Не удалось открыть файл.");
                byte[] program=PackageFile.load(in);
                String report=Compatibility.inspect(program);
                runOnUiThread(()->{
                    if(isDestroyed() || isFinishing()) return;
                    if(uri==null) start(program,param);
                    else new AlertDialog.Builder(this).setTitle("Проверка совместимости")
                        .setMessage(report+"\n\nЗапускайте только доверенный код.")
                        .setNegativeButton("Отмена",(d,i)->result("Запуск отменён."))
                        .setOnCancelListener(d->result("Запуск отменён."))
                        .setPositiveButton("Запустить",(d,i)->start(program,param)).show();
                });
            } catch (Exception ex) { runOnUiThread(()->result("Не удалось открыть файл\n"+ex.getMessage())); }
        }).start();
    }
    private void start(byte[] program,byte[] param) {
        status.setText("ВЫПОЛНЕНИЕ…"); output.setText("Запуск ARM64…");
        active=new Session(this); active.open(program,param);
    }
    void result(String text) {
        if(isDestroyed()) return;
        busy(false);
        if(active!=null && text.startsWith("MPUI1\n") && render(text)) return;
        closeSession();
        output.setText(text);
        output.post(()->root.smoothScrollTo(0,Math.max(0,status.getTop()-dp(12))));
    }
    private boolean render(String snapshot) {
        boolean first=stage.getVisibility()!=View.VISIBLE;
        String[] rows=Scene.parse(snapshot);
        if(rows==null) return false;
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
                    default: return false;
                }
                image.setContentDescription(value); item=image;
            } else if(row.charAt(0)=='B') {
                t=new Button(this); t.setText(value); t.setAllCaps(false); t.setTextSize(17);
                t.setMinHeight(dp(52)); t.setTextColor(ink); t.setBackground(shape(mint));
                t.setOnClickListener(v->{ if(active!=null) active.tap(index); });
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
        output.setVisibility(View.GONE); status.setVisibility(View.GONE); stage.setVisibility(View.VISIBLE);
        if(first) stage.post(()->root.smoothScrollTo(0,Math.max(0,stage.getTop()-dp(14))));
        return true;
    }
    @Override public void onDestroy() { closeSession(); super.onDestroy(); }
}
