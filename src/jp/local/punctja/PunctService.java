package jp.local.punctja;

import android.accessibilityservice.AccessibilityService;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.List;

public class PunctService extends AccessibilityService {
    private static final String TAG = "PunctJa";
    private static final long WINDOW_MS = 120_000;
    private static final int MIN_JA = 3;
    private static final long[] POLL_MS = {1_500, 4_000, 9_000, 20_000}; // 文字起こしが終わるまでの時間はまちまち
    // 「整える」がオンの時、録音していなくても整える大きさ。打鍵や変換の確定はここまで届かない
    private static final int PASTE_MIN = 20;

    private volatile boolean recording;
    private volatile long lastRecording = -WINDOW_MS;
    private AccessibilityNodeInfo node;
    private String before;
    private boolean spoken; // 今まとめている変更が、音声入力か（HANDLER のスレッドだけ）
    private int retries;
    // 入力欄の直前の中身（メインスレッドだけで扱う。保存も記録もしない）
    private AccessibilityNodeInfo seenNode;
    private String seen;
    private final Runnable apply = this::apply;
    private SelectionButton selection;

    private final AudioManager.AudioRecordingCallback callback = new AudioManager.AudioRecordingCallback() {
        @Override
        public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
            boolean now = !configs.isEmpty();
            if (now || recording) lastRecording = SystemClock.elapsedRealtime();
            if (now && !recording) { // 登録した言葉は、整え方がオフでも直す
                Log.i(TAG, "recording detected");
                getMainExecutor().execute(PunctService.this::remember);
                if (Engine.mode(PunctService.this) != Engine.OFF) Engine.HANDLER.post(() -> { try { Engine.get(PunctService.this); } catch (Exception e) { Log.e(TAG, "load", e); } });
            }
            if (!now && recording) // 通知を出さないアプリがあるので、録音の後は入力欄を読み直す
                for (long ms : POLL_MS) Engine.HANDLER.postDelayed(() -> getMainExecutor().execute(PunctService.this::poll), ms);
            recording = now;
        }
    };

    @Override
    protected void onServiceConnected() {
        selection = new SelectionButton(this, (field, result) -> { seenNode = field; seen = result; });
        getSystemService(AudioManager.class).registerAudioRecordingCallback(callback, Engine.HANDLER);
    }

    @Override
    public void onDestroy() {
        getSystemService(AudioManager.class).unregisterAudioRecordingCallback(callback);
        if (selection != null) selection.hide();
        super.onDestroy();
    }

    @Override
    public void onInterrupt() { }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) { // 手で使うので、オフでも出す
            if (selection != null && !event.isPassword()) selection.selectionChanged(event.getSource());
            return;
        }
        if (event.getEventType() != AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED || event.isPassword()) return;
        if (selection != null && selection.asking() && getPackageName().contentEquals(String.valueOf(event.getPackageName()))) return;
        keep(event);
        boolean voice = recording || SystemClock.elapsedRealtime() - lastRecording <= WINDOW_MS;
        if (Engine.mode(this) == Engine.OFF && !voice) { seenNode = null; return; }
        AccessibilityNodeInfo source = event.getSource();
        if (source == null || !source.isEditable() || source.isPassword()) {
            Log.i(TAG, source == null ? "no source" : "not an editable field");
            return;
        }
        source.refresh();
        String cur = textOf(source);
        String prev;
        if (source.equals(seenNode)) {
            prev = seen;
        } else {
            prev = event.getBeforeText() == null ? "" : event.getBeforeText().toString();
            CharSequence hint = source.getHintText();
            if (hint != null && prev.contentEquals(hint)) prev = "";
        }
        seenNode = source;
        seen = cur;
        // 音声入力は一度にまとまって増える。打鍵や変換の確定では始めない
        int grown = cur.length() - prev.length();
        // 録音していない時は、カーソルのある欄にまとまって入った時だけ
        boolean bulk = voice ? grown >= 3 : grown >= PASTE_MIN && source.isFocused();
        Log.i(TAG, "event len=" + cur.length() + " grown=" + (cur.length() - prev.length()));
        String base = prev;
        Engine.HANDLER.post(() -> {
            if (!bulk && !source.equals(node)) return;
            // 続けて来た変更はまとめ、最初の「変更前」と最後の内容を比べる
            if (!source.equals(node)) { node = source; before = base; retries = 0; spoken = false; }
            spoken |= voice;
            Engine.HANDLER.removeCallbacks(apply);
            Engine.HANDLER.postDelayed(apply, 500);
        });
    }

    /** 「修正」で比べる、打ち直す前の中身を控える（整え方がオフでも） */
    private void keep(AccessibilityEvent event) {
        AccessibilityNodeInfo source = event.getSource();
        if (source == null || !source.isEditable() || source.isPassword()) return;
        source.refresh();
        String before = event.getBeforeText() == null ? "" : event.getBeforeText().toString();
        CharSequence hint = source.getHintText();
        if (hint != null && before.contentEquals(hint)) before = "";
        Engine.changing(source, before, textOf(source).isEmpty());
    }

    /** 録音の後、通知が来ないまま入力欄が増えていたら整える（メインスレッド）。通知が来ていれば seen は新しいので何もしない */
    private void poll() {
        AccessibilityNodeInfo focus = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (recording || focus == null || !focus.isEditable() || focus.isPassword() || !focus.equals(seenNode)) return;
        focus.refresh();
        String cur = textOf(focus), prev = seen;
        if (cur.length() - prev.length() < 3) return;
        seen = cur;
        Log.i(TAG, "no event, found by polling grown=" + (cur.length() - prev.length()));
        Engine.HANDLER.post(() -> {
            if (!focus.equals(node)) { node = focus; before = prev; retries = 0; }
            spoken = true;
            Engine.HANDLER.removeCallbacks(apply);
            Engine.HANDLER.postDelayed(apply, 500);
        });
    }

    private void apply() {
        AccessibilityNodeInfo target = node;
        String old = before;
        if (target == null) return;
        if (!readable(target)) {
            // 入力欄が作り直されるアプリがあるので、今カーソルがある欄を読み直す
            AccessibilityNodeInfo focus = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (focus != null && focus.isEditable() && !focus.isPassword() && readable(focus)
                    && focus.getPackageName() != null && focus.getPackageName().equals(target.getPackageName())) {
                target = focus;
                Log.i(TAG, "using focused field");
            } else if (retries++ < 2) {
                Engine.HANDLER.postDelayed(apply, 500);
                return;
            } else {
                node = null;
                Log.i(TAG, "field unreadable");
                return;
            }
        }
        node = null;
        String now = target.getText().toString();
        int max = Math.min(old.length(), now.length()), head = 0, tail = 0;
        while (head < max && old.charAt(head) == now.charAt(head)) head++;
        while (tail < max - head && old.charAt(old.length() - 1 - tail) == now.charAt(now.length() - 1 - tail)) tail++;
        String added = now.substring(head, now.length() - tail);
        Log.i(TAG, "changed added=" + added.length() + " ja=" + japanese(added));
        // 欄の中身がそれだけの時（あいさつ・単語）は、モデルを使わず「。」も付けない
        String bare = (now.substring(0, head) + now.substring(now.length() - tail)).trim().isEmpty() ? Punctuator.alone(added) : null;
        boolean voice = spoken;
        java.util.Map<String, String> rules = voice ? Engine.rules(this) : new java.util.HashMap<>();
        boolean plain = bare != null ? bare.equals(added) : japanese(added) < MIN_JA && Punctuator.fullWidthQuestion(added).equals(added);
        if (plain && Words.apply(added, rules).equals(added)) {
            if (voice && !added.isEmpty()) Engine.heard(added);
            return;
        }
        try {
            long start = SystemClock.elapsedRealtime();
            boolean lines = Engine.mode(this) >= Engine.LINES; // 多くのアプリは複数行でも単一行と申告する
            String done = Engine.mode(this) == Engine.OFF || plain ? added : bare;
            if (done == null) {
                done = Engine.get(this).restore(lines ? Punctuator.joinLines(added) : added);
                if (lines) done = Engine.breakUp(this, done);
            }
            done = Words.apply(done, rules);
            Log.i(TAG, "multiline=" + target.isMultiLine() + " newlines=" + (done.length() - done.replace("\n", "").length()));
            if (done.equals(added)) {
                Log.i(TAG, "nothing to add");
                if (voice) { Engine.heard(added); lastRecording = -WINDOW_MS; }
                return;
            }
            // 推論中に内容が変わっていたら何もしない
            if (!target.refresh() || target.getText() == null || !now.contentEquals(target.getText())) {
                Log.i(TAG, "text changed during inference");
                return;
            }
            Bundle text = new Bundle();
            text.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    now.substring(0, head) + done + now.substring(now.length() - tail));
            boolean ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, text);
            if (ok) {
                if (voice) Engine.heard(done);
                String result = now.substring(0, head) + done + now.substring(now.length() - tail);
                AccessibilityNodeInfo field = target;
                getMainExecutor().execute(() -> { seenNode = field; seen = result; }); // 自分の書き換えは整え直さない
                Bundle cursor = new Bundle();
                cursor.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, head + done.length());
                cursor.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, head + done.length());
                target.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, cursor);
                lastRecording = -WINDOW_MS; // 1回の録音につき1回
            }
            Log.i(TAG, "applied=" + ok + " chars=" + added.length() + " marks=" + (done.length() - added.length())
                    + " ms=" + (SystemClock.elapsedRealtime() - start));
        } catch (Exception e) {
            Log.e(TAG, "punctuate", e);
        }
    }

    private void remember() {
        AccessibilityNodeInfo focus = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focus == null || !focus.isEditable() || focus.isPassword()) {
            seenNode = null;
            return;
        }
        seenNode = focus;
        seen = textOf(focus);
    }

    private static String textOf(AccessibilityNodeInfo n) {
        return n.isShowingHintText() || n.getText() == null ? "" : n.getText().toString();
    }

    private static boolean readable(AccessibilityNodeInfo n) {
        return n.refresh() && n.getText() != null && !n.isShowingHintText();
    }

    private static int japanese(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'ぁ' && c <= 'ヿ') || (c >= '一' && c <= '鿿')) n++;
        }
        return n;
    }
}
