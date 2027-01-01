package jp.local.punctja;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import java.io.InputStream;

/** モデルは1本のスレッドで扱い、5分使わなければ解放する。 */
final class Engine {
    private static final HandlerThread THREAD = new HandlerThread("punct");
    static final Handler HANDLER;
    static { THREAD.start(); HANDLER = new Handler(THREAD.getLooper()); }
    private static Punctuator model;
    private static final Runnable RELEASE = () -> {
        try { if (model != null) model.close(); } catch (Exception ignored) { }
        model = null;
    };

    // オフ・句読点だけ・句読点と改行（改行の多さは3段階）。前の版の「句読点・改行」は「少なめ」になる
    static final int OFF = 0, MARKS = 1, LINES = 2, DEFAULT_LINES = 3;
    static final String[] MODES = {"オフ", "句読点", "句読点・改行 長", "句読点・改行 中", "句読点・改行 短"};
    private static final int[] TARGET = {220, 110, 55}; // 段落の目安の字数（長・中・短） // 切れ目らしさがこれ以上の所で切る
    private static Breaks breaks;

    /** 文の段落分け。HANDLER のスレッドから呼ぶこと。mode が改行なしでも、手で呼んだ時は「ふつう」で切る */
    static String breakUp(Context c, String text) throws java.io.IOException { return breakUp(c, text, mode(c)); }

    static String breakUp(Context c, String text, int mode) throws java.io.IOException {
        if (breaks == null) try (InputStream in = c.getAssets().open("breaks.bin")) { breaks = new Breaks(in); }
        return breaks.add(text, TARGET[(mode >= LINES ? mode : DEFAULT_LINES) - LINES]);
    }

    /** 翻訳。HANDLER のスレッドから呼ぶこと。ロシア語は、いったん英語にしてから。モデルは1つずつ読んで、使ったら放す */
    static String translate(Context c, String text, boolean russian) throws Exception {
        text = Tidy.byHand(c, text, MARKS); // 音声入力などの句読点が無い文は、付けてから訳す（文の区切りで訳すので）
        RELEASE.run(); // 句読点のモデルは、いったん放してメモリを空ける
        String english = translate(c, "mt/ja-en/", text);
        return russian ? translate(c, "mt/en-ru/", english) : english;
    }

    private static String translate(Context c, String dir, String text) throws Exception {
        try (Translator t = new Translator(name -> asset(c, dir + name))) { return t.translate(text); }
    }

    /** アプリの中身を、展開せずにそのまま読む（build.sh で無圧縮にしている） */
    private static java.nio.ByteBuffer asset(Context c, String name) throws java.io.IOException {
        try (android.content.res.AssetFileDescriptor f = c.getAssets().openFd(name);
             java.io.FileInputStream in = f.createInputStream()) {
            return in.getChannel().map(java.nio.channels.FileChannel.MapMode.READ_ONLY, f.getStartOffset(), f.getLength());
        }
    }

    static int mode(Context c) {
        android.content.SharedPreferences s = c.getSharedPreferences("s", Context.MODE_PRIVATE);
        return s.getInt("mode", s.getBoolean("newline", true) ? LINES : MARKS); // 前の版のオン・オフを引き継ぐ
    }

    static void setMode(Context c, int mode) {
        c.getSharedPreferences("s", Context.MODE_PRIVATE).edit().putInt("mode", mode).apply();
    }

    /** 手で「適用」した時の整え方は、アプリの「整え方」の設定どおり。オフの時は「中」 */
    static int handMode(Context c) {
        return mode(c) != OFF ? mode(c) : DEFAULT_LINES;
    }

    /** 浮かぶボタンの長さ（長・中・短）。アプリの設定とは別に覚える。初めは 中 */
    static int length(Context c) {
        return prefs(c).getInt("length", DEFAULT_LINES);
    }

    static void remember(Context c, int mode) {
        prefs(c).edit().putInt("length", mode).apply();
    }

    /** 登録した「この並びは、こう書く」 */
    static java.util.Map<String, String> rules(Context c) {
        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
        try {
            org.json.JSONObject o = new org.json.JSONObject(prefs(c).getString("words", "{}"));
            for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) { String k = it.next(); m.put(k, o.getString(k)); }
        } catch (org.json.JSONException e) { android.util.Log.e("PunctJa", "words", e); }
        return m;
    }

    static synchronized void saveRules(Context c, java.util.Map<String, String> m) {
        java.util.Map<String, String> old = rules(c);
        java.util.Map<String, Long> at = rulesAt(c);
        long now = System.currentTimeMillis();
        java.util.Set<String> all = new java.util.HashSet<>(old.keySet());
        all.addAll(m.keySet());
        for (String k : all) if (!java.util.Objects.equals(old.get(k), m.get(k))) at.put(k, now); // 消した時刻も残す
        store(c, m, at);
    }

    /** 登録を最後に変えた（消した）時刻。PC と合わせる時、新しい方を取る */
    private static java.util.Map<String, Long> rulesAt(Context c) {
        try { return times(new org.json.JSONObject(prefs(c).getString("wordsAt", "{}"))); }
        catch (org.json.JSONException e) { android.util.Log.e("PunctJa", "wordsAt", e); return new java.util.HashMap<>(); }
    }

    private static java.util.Map<String, Long> times(org.json.JSONObject o) throws org.json.JSONException {
        java.util.Map<String, Long> m = new java.util.HashMap<>();
        for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) { String k = it.next(); m.put(k, o.getLong(k)); }
        return m;
    }

    private static void store(Context c, java.util.Map<String, String> m, java.util.Map<String, Long> at) {
        prefs(c).edit().putString("words", new org.json.JSONObject(m).toString())
                .putString("wordsAt", new org.json.JSONObject(at).toString()).apply();
    }

    /** PC の {rules, at} とここの登録を合わせて保存し、合わせた結果を返す */
    static synchronized String sync(Context c, String json) throws org.json.JSONException {
        org.json.JSONObject in = new org.json.JSONObject(json), r = in.getJSONObject("rules");
        java.util.Map<String, String> pc = new java.util.LinkedHashMap<>();
        for (java.util.Iterator<String> it = r.keys(); it.hasNext(); ) { String k = it.next(); pc.put(k, r.getString(k)); }
        java.util.Map<String, String> rules = new java.util.LinkedHashMap<>();
        java.util.Map<String, Long> at = new java.util.HashMap<>();
        Words.merge(pc, times(in.getJSONObject("at")), rules(c), rulesAt(c), rules, at);
        store(c, rules, at);
        return new org.json.JSONObject().put("rules", new org.json.JSONObject(rules)).put("at", new org.json.JSONObject(at)).toString();
    }

    // 直近の音声入力で入った文。「修正」で打ち直しと比べる。メモリの中だけで、保存しない
    private static final java.util.LinkedList<String> HEARD = new java.util.LinkedList<>();

    static synchronized void heard(String text) {
        HEARD.addFirst(text);
        while (HEARD.size() > 10) HEARD.removeLast();
    }

    static synchronized java.util.List<String> heard() { return new java.util.ArrayList<>(HEARD); }

    // 打ち直す前の中身。今の入力欄の分だけを、メモリの中に持つ
    private static final java.util.LinkedList<String> EARLIER = new java.util.LinkedList<>();
    private static Object field;
    private static long changed;

    /** 入力欄が変わる時に呼ぶ。手が止まった後の最初の変更なら、変わる前の中身を控える */
    static synchronized void changing(Object in, String before, boolean emptied) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (!in.equals(field) || emptied) { EARLIER.clear(); changed = 0; } // 別の欄・送った後
        field = in;
        if (emptied) return;
        if (now - changed >= 1500 && !before.isEmpty() && !EARLIER.contains(before)) {
            EARLIER.addLast(before);
            if (EARLIER.size() > 20) EARLIER.removeFirst();
        }
        changed = now;
    }

    /** その欄の打ち直す前の中身（古い順） */
    static synchronized java.util.List<String> earlier(Object in) {
        return in.equals(field) ? new java.util.ArrayList<>(EARLIER) : new java.util.ArrayList<>();
    }

    // 句読点の付け方
    static final String[] COMMAS = {"なし", "少なめ", "ふつう", "多め"};
    private static final float[] COMMA_MIN = {2f, 0.75f, 0.5f, 0.3f};

    static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences("s", Context.MODE_PRIVATE); }

    static void style(Context c) {
        android.content.SharedPreferences s = prefs(c);
        Punctuator.commaMin = COMMA_MIN[s.getInt("comma", 2)];
        Punctuator.lastPeriod = s.getBoolean("lastPeriod", true);
        Punctuator.fullQuestion = s.getBoolean("fullQuestion", true);
    }

    /** HANDLER のスレッドから呼ぶこと。 */
    static Punctuator get(Context c) throws Exception {
        HANDLER.removeCallbacks(RELEASE);
        style(c);
        if (model == null) {
            byte[] bytes;
            try (InputStream in = c.getAssets().open("model.onnx")) { bytes = in.readAllBytes(); }
            try (InputStream v = c.getAssets().open("vocab.tsv")) { model = new Punctuator(bytes, v); }
        }
        HANDLER.postDelayed(RELEASE, 5 * 60_000);
        return model;
    }
}
