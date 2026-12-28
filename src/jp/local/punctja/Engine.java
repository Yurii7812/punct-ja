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

    // 3段階：オフ・句読点だけ・句読点と改行
    static final int OFF = 0, MARKS = 1, LINES = 2;
    static final String[] MODES = {"オフ", "句読点", "句読点・改行"};

    static int mode(Context c) {
        android.content.SharedPreferences s = c.getSharedPreferences("s", Context.MODE_PRIVATE);
        return s.getInt("mode", s.getBoolean("newline", true) ? LINES : MARKS); // 前の版のオン・オフを引き継ぐ
    }

    static void setMode(Context c, int mode) {
        c.getSharedPreferences("s", Context.MODE_PRIVATE).edit().putInt("mode", mode).apply();
    }

    /** HANDLER のスレッドから呼ぶこと。 */
    static Punctuator get(Context c) throws Exception {
        HANDLER.removeCallbacks(RELEASE);
        if (model == null) {
            byte[] bytes;
            try (InputStream in = c.getAssets().open("model.onnx")) { bytes = in.readAllBytes(); }
            try (InputStream v = c.getAssets().open("vocab.tsv")) { model = new Punctuator(bytes, v); }
        }
        HANDLER.postDelayed(RELEASE, 5 * 60_000);
        return model;
    }
}
