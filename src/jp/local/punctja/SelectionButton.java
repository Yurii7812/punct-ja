package jp.local.punctja;

import android.accessibilityservice.AccessibilityService;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.util.function.BiConsumer;

/** 文章の範囲を選んでいる間だけ、画面の右端に出るボタン。アプリのメニューに頼らない（メインスレッドだけで扱う） */
final class SelectionButton {
    private final AccessibilityService service;
    private final BiConsumer<AccessibilityNodeInfo, String> wrote;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable watch = this::watch;
    private AccessibilityNodeInfo node;
    private LinearLayout bar;
    private static final String[] LENGTHS = {"長", "中", "短"}, LANGS = {"英語", "ロシア語"}, FIXES = {"今回だけ", "登録", "一覧"};
    private static final int ENGLISH = -1, RUSSIAN = -2; // apply に渡す番号（0 以上は整え方）
    // 直前に書き換えた範囲と元の文。同じ所で別の長さを押したら、元の文からやり直す
    private String lastDone, lastPart;
    private View panel; // 登録と一覧の画面。出していない時は null

    SelectionButton(AccessibilityService service, BiConsumer<AccessibilityNodeInfo, String> wrote) {
        this.service = service;
        this.wrote = wrote;
    }

    void selectionChanged(AccessibilityNodeInfo source) {
        if (source == null || source.isPassword() || asking()) return;
        source.refresh();
        if (selected(source) != null) {
            node = source;
            show();
        } else if (source.equals(node)) {
            hide();
        }
    }

    private static int[] selected(AccessibilityNodeInfo n) {
        CharSequence text = n.getText();
        if (text == null || n.isShowingHintText()) return null;
        int a = n.getTextSelectionStart(), b = n.getTextSelectionEnd();
        int from = Math.min(a, b), to = Math.max(a, b);
        return from >= 0 && from < to && to <= text.length() ? new int[] {from, to} : null;
    }

    private void show() {
        if (bar == null) {
            LinearLayout row = new LinearLayout(service);
            DisplayMetrics screen = service.getResources().getDisplayMetrics();
            WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT); // 選択を外さない
            p.gravity = Gravity.TOP | Gravity.LEFT;
            SharedPreferences saved = service.getSharedPreferences("button", Context.MODE_PRIVATE);
            View.OnTouchListener drag = drag(row, p, saved);
            fill(row, drag, main());
            // 置いた場所を覚える。初めは右端の中ほど
            row.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            p.x = within(saved.getInt("x", screen.widthPixels), screen.widthPixels - row.getMeasuredWidth());
            p.y = within(saved.getInt("y", screen.heightPixels / 2), screen.heightPixels - row.getMeasuredHeight());
            service.getSystemService(WindowManager.class).addView(row, p);
            bar = row;
        }
        main.removeCallbacks(watch);
        main.postDelayed(watch, 700);
    }

    /** タップすると何になるかを、そのまま名前にする（適用・中・ロシア語 など） */
    private String[] main() {
        boolean russian = Engine.prefs(service).getBoolean("russian", false);
        return new String[] {"✓ 適用", "¶ " + LENGTHS[Engine.length(service) - Engine.LINES], "A/あ " + LANGS[russian ? 1 : 0], "✎ 修正"};
    }

    /** ふだんは 適用・前回の長さ・前回の言葉・修正。長さ・言葉・修正を長押しすると、選び直せる */
    private void fill(LinearLayout row, View.OnTouchListener drag, String[] labels) {
        row.removeAllViews();
        int size = Math.round(52 * service.getResources().getDisplayMetrics().density);
        for (int i = 0; i < labels.length; i++) {
            int n = i;
            Button b = new Button(service, null, 0, android.R.style.Widget_DeviceDefault_Button_Colored);
            b.setText(labels[i]);
            b.setAllCaps(false);
            b.setTextSize(13);
            int side = Math.round(6 * service.getResources().getDisplayMetrics().density);
            b.setPadding(side, 0, side, 0);
            b.setMinHeight(size);
            b.setMinimumHeight(size);
            b.setMinWidth(size);
            b.setMinimumWidth(size);
            b.setOnClickListener(v -> {
                if (labels == LENGTHS) { Engine.remember(service, Engine.LINES + n); apply(Engine.LINES + n); fill(row, drag, main()); }
                else if (labels == LANGS) { apply(n == 0 ? ENGLISH : RUSSIAN); fill(row, drag, main()); }
                else if (labels == FIXES) { fill(row, drag, main()); if (n == 0) fix(false); else if (n == 1) register(true); else list(); }
                else if (n == 3) fix(true); // 直して、そのまま登録
                else if (n == 0) apply(Engine.handMode(service));
                else if (n == 1) apply(Engine.length(service)); // タップは前回と同じ
                else apply(Engine.prefs(service).getBoolean("russian", false) ? RUSSIAN : ENGLISH); // 初めは英語
            });
            if (labels != LENGTHS && labels != LANGS && labels != FIXES && n > 0) b.setOnLongClickListener(v -> { // 長押しで選ぶ
                fill(row, drag, n == 1 ? LENGTHS : n == 2 ? LANGS : FIXES);
                return true;
            });
            b.setOnTouchListener(drag);
            row.addView(b);
        }
    }

    /** 画面を移るなど、通知なしで選択が消えることがある */
    private void watch() {
        if (node != null && node.refresh() && node.isVisibleToUser() && selected(node) != null) main.postDelayed(watch, 700);
        else hide();
    }

    void hide() {
        main.removeCallbacks(watch);
        if (bar != null) service.getSystemService(WindowManager.class).removeView(bar);
        bar = null;
        node = null;
    }

    private static int within(int v, int max) { return Math.max(0, Math.min(v, max)); }

    /** 指で動かせば移動、動かさずに離せば押したことにする */
    private View.OnTouchListener drag(View row, WindowManager.LayoutParams p, SharedPreferences saved) {
        int slop = ViewConfiguration.get(service).getScaledTouchSlop();
        float[] down = new float[2];
        int[] origin = new int[2];
        boolean[] moved = new boolean[1];
        boolean[] held = new boolean[1];
        Runnable[] longPress = new Runnable[1];
        return (v, e) -> {
            float dx = e.getRawX() - down[0], dy = e.getRawY() - down[1];
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = e.getRawX();
                    down[1] = e.getRawY();
                    origin[0] = p.x;
                    origin[1] = p.y;
                    moved[0] = false;
                    held[0] = false;
                    v.setPressed(true);
                    longPress[0] = () -> held[0] = v.performLongClick();
                    main.postDelayed(longPress[0], ViewConfiguration.getLongPressTimeout());
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!moved[0] && Math.hypot(dx, dy) < slop) break;
                    moved[0] = true;
                    main.removeCallbacks(longPress[0]);
                    v.setPressed(false);
                    if (!row.isAttachedToWindow()) break;
                    DisplayMetrics screen = service.getResources().getDisplayMetrics();
                    p.x = within(origin[0] + Math.round(dx), screen.widthPixels - row.getWidth());
                    p.y = within(origin[1] + Math.round(dy), screen.heightPixels - row.getHeight());
                    service.getSystemService(WindowManager.class).updateViewLayout(row, p);
                    break;
                case MotionEvent.ACTION_UP:
                    main.removeCallbacks(longPress[0]);
                    v.setPressed(false);
                    if (moved[0]) saved.edit().putInt("x", p.x).putInt("y", p.y).apply();
                    else if (!held[0]) v.performClick();
                    break;
                case MotionEvent.ACTION_CANCEL:
                    main.removeCallbacks(longPress[0]);
                    v.setPressed(false);
                    break;
            }
            return true;
        };
    }

    private void apply(int mode) {
        AccessibilityNodeInfo target = node;
        int[] range = target != null && target.refresh() ? selected(target) : null;
        if (range == null) { hide(); return; }
        if (mode < 0) Engine.prefs(service).edit().putBoolean("russian", mode == RUSSIAN).apply();
        String all = target.getText().toString(), part = all.substring(range[0], range[1]);
        String source = part.equals(lastDone) ? lastPart : part;
        if (mode < 0) say("翻訳しています…");
        Engine.HANDLER.post(() -> {
            String done = null;
            try { done = mode < 0 ? Engine.translate(service, source, mode == RUSSIAN) : Tidy.byHand(service, source, mode); }
            catch (Exception e) { Log.e("PunctJa", "selection", e); }
            String result = done;
            main.post(() -> {
                if (mode < 0 && result == null) say("翻訳できませんでした");
                else replace(target, all, range, source, result);
            });
        });
    }

    private void replace(AccessibilityNodeInfo target, String all, int[] range, String source, String done) {
        if (done == null) { say("整えられませんでした"); return; }
        if (done.equals(all.substring(range[0], range[1]))) { say("直す所はありません"); return; }
        if (!target.refresh() || target.getText() == null || !all.contentEquals(target.getText())) {
            service.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("yuriiredraft", done));
            say("文章が変わったので、コピーしました");
            return;
        }
        String result = all.substring(0, range[0]) + done + all.substring(range[1]);
        boolean ok = false;
        if (target.isEditable()) {
            wrote.accept(target, result); // 自分の書き換えは自動で整え直さない
            Bundle text = new Bundle();
            text.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, result);
            ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, text);
        }
        if (ok) {
            lastDone = done;
            lastPart = source;
            // 選んだままにして、別の長さを押し直せるようにする
            Bundle selection = new Bundle();
            selection.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, range[0]);
            selection.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, range[0] + done.length());
            target.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection);
        } else {
            service.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("yuriiredraft", done));
            say("置き換えられないので、コピーしました");
        }
        Log.i("PunctJa", "selection applied=" + ok);
    }

    boolean asking() { return panel != null; }

    /** 修正: 打ち直した所と音声入力の文を比べて、残りも直す。save なら、次の音声入力からも直す */
    private void fix(boolean save) {
        AccessibilityNodeInfo target = node;
        int[] range = target != null && target.refresh() ? selected(target) : null;
        if (range == null) { hide(); return; }
        String all = target.getText().toString(), part = all.substring(range[0], range[1]);
        java.util.Map<String, String> rules = Engine.rules(service);
        java.util.List<String[]> pairs = Words.learn(part, Engine.heard());
        if (!pairs.isEmpty()) {
            java.util.Map<String, String> now = new java.util.LinkedHashMap<>();
            StringBuilder what = new StringBuilder();
            for (String[] p : pairs) {
                if (p[1].equals(p[0] + "。")) for (char c : "！!？?♪〜～…".toCharArray()) now.put(p[0] + c, p[1]); // 文末の記号をやめた
                else now.put(p[0], p[1]);
                if (what.length() > 0) what.append('、');
                what.append(p[0]).append(" → ").append(p[1]);
            }
            StringBuilder out = new StringBuilder();
            int n = Words.apply(part, now, out);
            if (save) { Words.update(rules, pairs); Engine.saveRules(service, rules); }
            if (!out.toString().equals(part)) replace(target, all, range, part, out.toString());
            say(what + "：ほかに" + n + "か所直し" + (save ? "、覚えました" : "ました"));
            return;
        }
        StringBuilder out = new StringBuilder();
        int n = Words.apply(part, rules, out);
        if (n > 0) { replace(target, all, range, part, out.toString()); say("登録した言葉を" + n + "か所直しました"); }
        else register(save); // 比べる音声入力の文が無い時は、言葉を入れてもらう
    }

    /** 「この言葉は、こう書く」を入れる画面。同じままにすると、直さない登録になる */
    private void register(boolean save) {
        AccessibilityNodeInfo target = node;
        int[] range = target != null && target.refresh() ? selected(target) : null;
        if (range == null) { hide(); return; }
        String all = target.getText().toString(), part = all.substring(range[0], range[1]);
        String first = part.trim().length() <= 30 && part.indexOf('\n') < 0 ? part.trim() : "";
        hide();
        LinearLayout box = box();
        android.widget.EditText from = field(box, "直す前の言葉", first);
        android.widget.EditText to = field(box, "こう書く（同じままなら直さない）", first);
        buttons(box, new String[] {"キャンセル", save ? "登録" : "直す"}, n -> {
            String f = from.getText().toString(), t = to.getText().toString();
            if (n == 1 && (f.isEmpty() || t.isEmpty())) { say("言葉を入れてください"); return; }
            close();
            if (n == 0) return;
            if (save) {
                java.util.Map<String, String> rules = Engine.rules(service);
                Words.register(rules, f, t);
                Engine.saveRules(service, rules);
            }
            String done = Words.apply(part, java.util.Collections.singletonMap(f, t));
            // 画面を閉じた直後は、元の入力欄をまだ読めない
            if (!done.equals(part)) main.postDelayed(() -> replace(target, all, range, part, done), 600);
            say(f + " → " + t + (save ? "を登録しました" : ""));
        });
        open(box);
    }

    /** 登録した言葉の一覧。消せる */
    private void list() {
        close();
        hide();
        LinearLayout box = box();
        java.util.Map<String, String> rules = Engine.rules(service);
        LinearLayout rows = new LinearLayout(box.getContext());
        rows.setOrientation(LinearLayout.VERTICAL);
        if (rules.isEmpty()) rows.addView(label(box, "登録した言葉はありません"));
        for (java.util.Map.Entry<String, String> e : rules.entrySet()) {
            LinearLayout row = new LinearLayout(box.getContext());
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(label(box, e.getKey() + " → " + e.getValue()), new LinearLayout.LayoutParams(0, -2, 1));
            Button remove = new Button(box.getContext(), null, 0, android.R.style.Widget_Material_Light_Button_Borderless_Colored);
            remove.setText("消す");
            remove.setOnClickListener(v -> {
                java.util.Map<String, String> now = Engine.rules(service);
                now.remove(e.getKey());
                Engine.saveRules(service, now);
                rows.removeView(row);
            });
            row.addView(remove);
            rows.addView(row);
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(box.getContext()) {
            @Override protected void onMeasure(int w, int h) { // 長い一覧は、画面の半分まで伸びて、あとは中で送る
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(getResources().getDisplayMetrics().heightPixels / 2, View.MeasureSpec.AT_MOST));
            }
        };
        scroll.addView(rows);
        box.addView(scroll);
        buttons(box, new String[] {"閉じる"}, n -> close());
        open(box);
    }

    private LinearLayout box() {
        float dp = service.getResources().getDisplayMetrics().density;
        int pad = Math.round(16 * dp);
        LinearLayout box = new LinearLayout(new android.view.ContextThemeWrapper(service, android.R.style.Theme_DeviceDefault_Light));
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad / 2);
        GradientDrawable back = new GradientDrawable();
        back.setColor(0xFFFFFFFF);
        back.setCornerRadius(16 * dp);
        box.setBackground(back);
        box.setElevation(8 * dp);
        return box;
    }

    private android.widget.TextView label(LinearLayout box, String text) {
        android.widget.TextView t = new android.widget.TextView(box.getContext());
        t.setText(text);
        t.setTextSize(16);
        t.setTextColor(0xFF000000);
        return t;
    }

    private android.widget.EditText field(LinearLayout box, String name, String value) {
        box.addView(label(box, name));
        android.widget.EditText e = new android.widget.EditText(box.getContext());
        e.setText(value);
        e.setSelectAllOnFocus(true);
        box.addView(e);
        return e;
    }

    private void buttons(LinearLayout box, String[] names, java.util.function.IntConsumer pick) {
        LinearLayout row = new LinearLayout(box.getContext());
        row.setGravity(Gravity.END);
        for (int i = 0; i < names.length; i++) {
            int n = i;
            Button b = new Button(box.getContext(), null, 0, android.R.style.Widget_Material_Light_Button_Borderless_Colored);
            b.setText(names[i]);
            b.setOnClickListener(v -> pick.accept(n));
            row.addView(b);
        }
        box.addView(row);
    }

    /** 文字を打てるように、フォーカスを取る窓で上に出す */
    private void open(LinearLayout box) {
        float dp = service.getResources().getDisplayMetrics().density;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                service.getResources().getDisplayMetrics().widthPixels - Math.round(32 * dp), WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, 0, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        p.y = Math.round(48 * dp);
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN;
        service.getSystemService(WindowManager.class).addView(box, p);
        panel = box;
    }

    private void close() {
        if (panel != null) service.getSystemService(WindowManager.class).removeView(panel);
        panel = null;
    }

    private void say(String s) { Toast.makeText(service, s, Toast.LENGTH_SHORT).show(); }
}
