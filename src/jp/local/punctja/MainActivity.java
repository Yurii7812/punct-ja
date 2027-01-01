package jp.local.punctja;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.util.function.IntConsumer;

/** 設定画面。項目ごとのカードと、設定を変えるとすぐ変わる例 */
public class MainActivity extends Activity {
    private static final String SAMPLE = "明日の会議は午後三時から始まります資料の準備をお願いします前回の議事録も配るので目を通しておいてください"
            + "また先日お借りした本は読み終わりました特に後半の話がおもしろかったです今度会う時にお返しします"
            + "この前話していた旅行の件ですが行き先はもう決まりましたか温泉でもいいし海でもいいと思っています"
            + "最後に体調には気をつけてください寒い日が続くので暖かくして過ごしてください返事は急ぎません";
    private float dp;
    private boolean dark;
    private TextView state, result;
    private EditText sample;
    private RadioGroup modes;
    private final Runnable preview = this::preview;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        dp = getResources().getDisplayMetrics().density;
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        LinearLayout page = column();
        page.setPadding(px(12), px(12), px(12), px(24));

        LinearLayout service = card(page, null);
        state = text("", 16);
        service.addView(state);
        Button open = new Button(this);
        open.setText("ユーザー補助の設定を開く");
        open.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        service.addView(open);

        LinearLayout example = card(page, "例（下の設定を変えると、すぐ変わります）");
        sample = new EditText(this);
        sample.setText(SAMPLE);
        sample.setTextSize(14);
        sample.setMaxLines(3);
        sample.setHint("自分の文を入れて試せます");
        sample.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable e) { refresh(600); }
        });
        example.addView(sample);
        example.addView(caption("↓ こうなります"));
        result = text("", 16);
        result.setLineSpacing(0, 1.25f);
        result.setBackground(round(dark ? 0xFF15202B : 0xFFEAF2FB, 12));
        result.setPadding(px(14), px(12), px(14), px(12));
        example.addView(result);

        LinearLayout mode = card(page, "整え方");
        modes = radios(mode, Engine.MODES, Engine.mode(this), i -> Engine.setMode(this, i));

        LinearLayout marks = card(page, "句読点の付け方");
        marks.addView(caption("「、」の多さ"));
        radios(marks, Engine.COMMAS, Engine.prefs(this).getInt("comma", 2), i -> Engine.prefs(this).edit().putInt("comma", i).apply())
                .setOrientation(LinearLayout.HORIZONTAL);
        toggle(marks, "文の最後にも「。」を付ける", "lastPeriod");
        toggle(marks, "「?」を全角の「？」にする", "fullQuestion");

        LinearLayout use = card(page, "手で使う");
        use.addView(text("① 文章の範囲を選ぶと、ボタンが4つ出ます。\n　✓ 適用　上の設定で整える\n　¶ 改行　長・中・短 から選ぶ\n　A/あ 翻訳　英語・ロシア語にして置き換える\n　✎ 修正　音声入力の文の1か所を打ち直し、範囲を選んで押すと残りも直り、次の音声入力からも直る\n　　長押し: 今回だけ・登録・一覧\n　ドラッグで動かせます。", 15));
        use.addView(caption("端末の中だけで処理し、通信はしません。パスワード欄は対象外です。"));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        setContentView(scroll);
        scroll.requestFocus();
        page.setFocusableInTouchMode(true);
        page.requestFocus(); // 開いた時にキーボードを出さない
    }

    @Override
    protected void onResume() {
        super.onResume();
        String enabled = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        boolean on = enabled != null && enabled.contains(getPackageName() + "/");
        state.setText(on ? "● 自動追加と浮かぶボタンは使えます" : "○ オフです。下のボタンから「yuriiredraft」をオンにしてください");
        state.setTypeface(null, on ? Typeface.NORMAL : Typeface.BOLD);
        modes.check(Engine.mode(this) + 1); // 通知バーで変えた分を映す
        refresh(0);
    }

    private void refresh(long wait) {
        if (result == null) return;
        result.removeCallbacks(preview);
        result.postDelayed(preview, wait);
    }

    private void preview() {
        String in = sample.getText().toString();
        int mode = Engine.mode(this);
        if (mode == Engine.OFF) { result.setText(in); return; }
        Engine.HANDLER.post(() -> {
            String out;
            try { out = Tidy.byHand(getApplicationContext(), in, mode); }
            catch (Exception e) { Log.e("PunctJa", "preview", e); out = "失敗: " + e; }
            String shown = out;
            runOnUiThread(() -> result.setText(shown));
        });
    }

    private int px(int v) { return Math.round(v * dp); }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(px(radius));
        return d;
    }

    private LinearLayout card(LinearLayout page, String title) {
        LinearLayout card = column();
        card.setBackground(round(dark ? 0xFF2A2A2E : 0xFFFFFFFF, 16));
        card.setPadding(px(16), px(14), px(16), px(14));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = px(12);
        page.addView(card, p);
        if (title != null) {
            TextView t = text(title, 17);
            t.setTypeface(null, Typeface.BOLD);
            t.setPadding(0, 0, 0, px(6));
            card.addView(t);
        }
        return card;
    }

    private TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(dark ? 0xFFEDEDED : 0xFF1B1B1F);
        return t;
    }

    private TextView caption(String s) {
        TextView t = text(s, 13);
        t.setTextColor(dark ? 0xFF9A9AA2 : 0xFF6B6B73);
        t.setPadding(0, px(8), 0, px(4));
        return t;
    }

    private RadioGroup radios(LinearLayout card, String[] labels, int checked, IntConsumer pick) {
        RadioGroup g = new RadioGroup(this);
        for (int i = 0; i < labels.length; i++) {
            RadioButton b = new RadioButton(this);
            b.setId(i + 1);
            b.setText(labels[i]);
            b.setTextSize(15);
            b.setPadding(0, 0, px(10), 0);
            b.setMinHeight(px(40));
            g.addView(b);
        }
        g.check(checked + 1);
        g.setOnCheckedChangeListener((group, id) -> {
            if (id < 1) return;
            pick.accept(id - 1);
            refresh(0);
        });
        card.addView(g);
        return g;
    }

    private void toggle(LinearLayout card, String label, String key) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setTextSize(15);
        s.setGravity(Gravity.CENTER_VERTICAL);
        s.setMinHeight(px(48));
        s.setChecked(Engine.prefs(this).getBoolean(key, true));
        s.setOnCheckedChangeListener((v, on) -> {
            Engine.prefs(this).edit().putBoolean(key, on).apply();
            refresh(0);
        });
        card.addView(s);
    }
}
