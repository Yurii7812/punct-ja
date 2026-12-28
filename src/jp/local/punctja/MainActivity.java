package jp.local.punctja;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private android.widget.RadioGroup modes;

    @Override
    protected void onResume() { // 通知バーで切り替えた分を映す
        super.onResume();
        modes.check(Engine.mode(this) + 1); // 0 は ID に使えないので +1
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 48, 48, 48);
        TextView help = new TextView(this);
        help.setText(getString(R.string.desc) + "\n\n自動追加を使うには、下のボタンから「句読点の自動追加」をオンにします。オフにすれば元どおりです。\n\n手動: 文章を選択して、メニューの「句読点」を押します。");
        Button settings = new Button(this);
        settings.setText("ユーザー補助の設定を開く");
        settings.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        modes = new android.widget.RadioGroup(this);
        for (int m = 0; m < Engine.MODES.length; m++) {
            android.widget.RadioButton b = new android.widget.RadioButton(this);
            b.setId(m + 1);
            b.setText(Engine.MODES[m]);
            modes.addView(b);
        }
        modes.check(Engine.mode(this) + 1);
        modes.setOnCheckedChangeListener((g, id) -> Engine.setMode(this, id - 1));
        EditText field = new EditText(this);
        field.setHint("試し書き");
        field.setText("明日の会議は午後三時から始まります資料の準備をお願いします");
        Button run = new Button(this);
        run.setText("この欄で試す");
        TextView result = new TextView(this);
        result.setTextSize(18);
        run.setOnClickListener(v -> {
            String in = field.getText().toString();
            result.setText("処理中…");
            Engine.HANDLER.post(() -> {
                String msg;
                try {
                    long t0 = SystemClock.elapsedRealtime();
                    Punctuator p = Engine.get(getApplicationContext());
                    long t1 = SystemClock.elapsedRealtime();
                    String out = Punctuator.alone(in);
                    if (out == null) out = p.restore(in);
                    long t2 = SystemClock.elapsedRealtime();
                    Log.i("PunctJa", "test load=" + (t1 - t0) + "ms infer=" + (t2 - t1) + "ms");
                    msg = out + "\n\n読み込み " + (t1 - t0) + " ms・推論 " + (t2 - t1) + " ms";
                } catch (Exception e) {
                    Log.e("PunctJa", "test", e);
                    msg = "失敗: " + e;
                }
                String m = msg;
                runOnUiThread(() -> result.setText(m));
            });
        });
        box.addView(help);
        box.addView(settings);
        box.addView(modes);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            Button tile = new Button(this);
            tile.setText("通知バーに「整える」ボタンを追加");
            tile.setOnClickListener(v -> getSystemService(android.app.StatusBarManager.class).requestAddTileService(
                new android.content.ComponentName(this, NewlineTile.class), "整える",
                android.graphics.drawable.Icon.createWithResource(this, R.drawable.newline), getMainExecutor(), r -> {}));
            box.addView(tile);
        }
        box.addView(field);
        box.addView(run);
        box.addView(result);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        scroll.setFitsSystemWindows(true);
        setContentView(scroll);
    }
}
