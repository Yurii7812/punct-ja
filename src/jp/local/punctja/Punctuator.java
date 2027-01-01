package jp.local.punctja;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 句読点を挿入する。元の文字で変えるのは、日本語の直後の半角 ? → ？ だけ。 */
public final class Punctuator implements AutoCloseable {
    private static final String[] LABELS = {"", "、", "。", "。", "！"}; // ？は勝手に付けない。疑問と見た所も。
    private static final String MARKS = "。、！？!?…,.，．";
    // 設定。「、」はこの確からしさ以上で付ける（2 にすると付けない）
    static volatile float commaMin = 0.5f;
    static volatile boolean lastPeriod = true, fullQuestion = true;
    private static final int MAX_CHARS = 400;

    private final Map<String, Integer> ids = new HashMap<>(220000);
    private final float[] scores = new float[102400];
    private int maxTokenLen = 1;
    private float unkScore;
    private final OrtEnvironment env = OrtEnvironment.getEnvironment();
    private final OrtSession session;

    public Punctuator(byte[] model, InputStream vocab) throws IOException, OrtException {
        float min = 0;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(vocab, StandardCharsets.UTF_8))) {
            String line;
            int i = 0;
            while ((line = r.readLine()) != null) {
                int tab = line.lastIndexOf('\t');
                String t = line.substring(0, tab);
                scores[i] = Float.parseFloat(line.substring(tab + 1));
                min = Math.min(min, scores[i]);
                maxTokenLen = Math.max(maxTokenLen, t.length());
                ids.put(t, i++);
            }
        }
        unkScore = min - 10f;
        try (OrtSession.SessionOptions o = new OrtSession.SessionOptions()) {
            o.setIntraOpNumThreads(2);
            o.setInterOpNumThreads(1);
            session = env.createSession(model, o);
        }
    }

    private static final class Token {
        final int id, end; // end: 入力(正規化後)の char 位置
        Token(int id, int end) { this.id = id; this.end = end; }
    }

    /** SentencePiece Unigram の Viterbi（byte fallback つき）。 */
    private List<Token> tokenize(String s) {
        int n = s.length();
        double[] best = new double[n + 1];
        int[] from = new int[n + 1];
        int[] tok = new int[n + 1];
        java.util.Arrays.fill(best, Double.NEGATIVE_INFINITY);
        best[0] = 0;
        for (int i = 0; i < n; i += Character.charCount(s.codePointAt(i))) {
            if (best[i] == Double.NEGATIVE_INFINITY) continue;
            int one = i + Character.charCount(s.codePointAt(i));
            boolean single = false;
            for (int j = one; j <= Math.min(n, i + maxTokenLen); j++) {
                Integer id = ids.get(s.substring(i, j));
                if (id == null || id < 15) continue; // 0..14 は制御トークン
                if (j == one) single = true;
                double v = best[i] + scores[id];
                if (v > best[j]) { best[j] = v; from[j] = i; tok[j] = id; }
            }
            if (!single) {
                double v = best[i] + unkScore;
                if (v > best[one]) { best[one] = v; from[one] = i; tok[one] = -1; }
            }
        }
        List<Token> out = new ArrayList<>();
        for (int j = n; j > 0; j = from[j]) {
            if (tok[j] >= 0) {
                out.add(new Token(tok[j], j));
            } else {
                byte[] b = s.substring(from[j], j).getBytes(StandardCharsets.UTF_8);
                for (int k = b.length - 1; k >= 0; k--) {
                    out.add(new Token(ids.get(String.format("<0x%02X>", b[k] & 255)), j));
                }
            }
        }
        java.util.Collections.reverse(out);
        return out;
    }

    public String restore(String text) throws OrtException {
        StringBuilder out = new StringBuilder();
        int start = 0;
        while (start < text.length()) {
            int nl = text.indexOf('\n', start);
            int end = nl < 0 ? text.length() : nl;
            while (end - start > MAX_CHARS) {
                int cut = start + MAX_CHARS;
                if (Character.isLowSurrogate(text.charAt(cut))) cut--;
                out.append(line(text.substring(start, cut)));
                start = cut;
            }
            out.append(line(text.substring(start, end)));
            if (nl >= 0) out.append('\n');
            start = end + 1;
        }
        String done = fullQuestion ? fullWidthQuestion(out.toString()) : out.toString();
        // 文の最後の「。」を付けない設定。元からある「。」は残す
        if (!lastPeriod && done.endsWith("。") && !text.endsWith("。")) done = done.substring(0, done.length() - 1);
        return done;
    }

    private static final java.util.regex.Pattern HALF_QUESTION = java.util.regex.Pattern.compile(
            "(?<=[\\p{IsHiragana}\\p{IsKatakana}\\p{IsHan}ー々」』）？])\\?");

    public static String fullWidthQuestion(String s) {
        // ?? のように続く場合も順に置き換える
        String next = HALF_QUESTION.matcher(s).replaceAll("？");
        return next.equals(s) ? s : fullWidthQuestion(next);
    }


    private static final java.util.regex.Pattern JA = java.util.regex.Pattern.compile("[ぁ-んァ-ヶ一-龠]");
    // 箇条書き・引用・見出し・URL などの行は、つなぎも区切りもしない
    private static final java.util.regex.Pattern SKIP = java.util.regex.Pattern.compile(
            "^[ \\t　]*(\\[|!\\[|https?:|[|<>`・■□●○◆◇※①-⑳]|\\d+[.)．、] ?|[-*+#] )|https?://|\\]\\(");

    private static boolean prose(String l) { return JA.matcher(l).find() && !SKIP.matcher(l).find(); }

    // 行が文の途中で切れているか。短い言葉を並べた行は、つながない（almanote と同じ決まり）
    private static final java.util.regex.Pattern CONT = java.util.regex.Pattern.compile("([てでがをにはともへやのしばず、]|から|ので|けど|のに|たら|なら|って)$");
    private static final java.util.regex.Pattern NOUN = java.util.regex.Pattern.compile("(こと|もの|かも)$");
    private static final java.util.regex.Pattern NEXT = java.util.regex.Pattern.compile("^(けど|だけど|ので|のに|って|んだ|んで|です|ます)");

    private static boolean continues(String last, String next) {
        char end = last.charAt(last.length() - 1);
        if ("。？！".indexOf(end) >= 0) return false;
        if (end == '、' || NEXT.matcher(next).find()) return true;
        return last.length() >= 6 && CONT.matcher(last).find() && !NOUN.matcher(last).find();
    }

    /** すでにある改行は残し、文の途中で切れた所だけつなぐ。空行は、文の途中でなければ残す。句読点を足す前に行う（切れた所に。が付かないように） */
    public static String joinLines(String s) {
        List<String> out = new ArrayList<>();
        String para = null, last = "";
        int gap = 0; // まだ出していない空の行
        for (String l : s.split("\n", -1)) {
            String t = l.replaceAll("^[ 　\\t\r]+|[ 　\\t\r]+$", "");
            if (t.isEmpty()) { gap++; continue; }
            if (para != null && prose(l) && continues(last, t)) {
                para += t;
                last = t;
                gap = 0;
                continue;
            }
            if (para != null) out.add(para);
            for (; gap > 0; gap--) if (out.isEmpty() || !out.get(out.size() - 1).isEmpty()) out.add("");
            if (prose(l)) { para = l.replaceAll("[ 　\\t\r]+$", ""); last = t; }
            else { para = null; out.add(l); }
        }
        if (para != null) out.add(para);
        for (; gap > 0; gap--) out.add("");
        return String.join("\n", out);
    }

    /** 文の切れ目で分ける（空行を入れる場所を探すのに使う） */
    public static String splitLines(String s) {
        String[] lines = s.split("\n", -1);
        for (int i = 0; i < lines.length; i++)
            if (prose(lines[i])) lines[i] = lines[i].replaceAll("([。？！])(?![。？！」』）]|という|っていう|って|$)[ 　]*", "$1\n");
        return String.join("\n", lines);
    }

    // 空行は字数の境目で決めず、ゆるく決める。ちょうどいい段落の長さは全体が長いほど少しずつ大きくし（30〜100字）、
    // それに近くなる切れ目を全体を見て選ぶ。「。」と入っている改行が先で、「、」は切ったほうがずっと読みやすい時だけ
    private static final double COMMA = 0.25; // 「、」で切る分の重み
    private static final int SHORTEST = 12; // これより短い段落は作らない
    private static final java.util.regex.Pattern CLAUSE = java.util.regex.Pattern.compile("[^、]*、|[^、]+$");

    private static String fit(List<String> t, List<String> sep, List<Double> extra, double want) {
        int n = t.size();
        double[] best = new double[n + 1];
        int[] back = new int[n + 1];
        for (int j = 1; j <= n; j++) {
            best[j] = Double.MAX_VALUE;
            int length = 0;
            for (int i = j - 1; i >= 0; i--) {
                length += t.get(i).trim().length();
                double d = (length - want) / want;
                double cost = best[i] + d * d + (i > 0 ? extra.get(i) : 0) + (length < SHORTEST && (i > 0 || j < n) ? 10 : 0);
                if (cost < best[j]) { best[j] = cost; back[j] = i; }
            }
        }
        java.util.Set<Integer> cuts = new java.util.HashSet<>();
        for (int j = n; j > 0; ) { j = back[j]; cuts.add(j); }
        StringBuilder out = new StringBuilder();
        for (int k = 0; k < n; k++) out.append(k == 0 ? "" : cuts.contains(k) ? "\n\n" : sep.get(k)).append(t.get(k));
        return out.toString();
    }

    public static String addBlanks(String text) {
        double want = Math.min(100, Math.max(30, text.replace("\n", "").length() * 0.2 + 15));
        List<String> out = new ArrayList<>(), block = new ArrayList<>();
        for (String l : (text + "\n\u0000").split("\n", -1)) {
            if (!l.trim().isEmpty() && prose(l)) { block.add(l); continue; }
            List<String> t = new ArrayList<>(), sep = new ArrayList<>();
            List<Double> extra = new ArrayList<>();
            for (String line : block) {
                String[] sentences = splitLines(line).split("\n");
                for (int j = 0; j < sentences.length; j++) {
                    java.util.regex.Matcher m = CLAUSE.matcher(sentences[j]);
                    for (int k = 0; m.find(); k++) {
                        t.add(m.group());
                        sep.add(j > 0 || k > 0 ? "" : "\n");
                        extra.add(k > 0 ? COMMA : 0);
                    }
                }
            }
            if (!t.isEmpty()) out.add(fit(t, sep, extra, want));
            block.clear();
            if (!l.equals("\u0000")) out.add(l);
        }
        return String.join("\n", out);
    }

    public static String breakLines(String s) { return addBlanks(joinLines(s)); }

    // あいさつや単語だけの文。「。」は付けず、付いていたら取る（漢字・カタカナ・英数だけは10字まで、ひらがなだけは6字まで、ほかは下の一覧）
    private static final List<String> GREETINGS = java.util.Arrays.asList("おはようございます", "ありがとうございます", "ありがとうございました", "おやすみなさい", "お疲れ様でした", "お疲れさまでした", "よろしくお願いします", "よろしくお願いいたします", "お疲れ様", "お疲れさま", "お疲れ様です", "お疲れさまです", "お願いします", "よろしくです", "了解です", "了解しました");

    /** それだけの文なら、文末の「。」を取った文。そうでなければ null */
    public static String alone(String text) {
        String t = text.trim(), body = t.replaceAll("[。．]+$", "");
        if (body.indexOf('\n') >= 0 || !prose(body) || body.matches(".*[。、！？!?].*")) return null;
        return body.matches("[ァ-ヶー一-龠々A-Za-z0-9Ａ-Ｚａ-ｚ０-９]{1,10}|[ぁ-んー〜～]{1,6}") || GREETINGS.contains(body) ? text.replace(t, body) : null;
    }

    private String line(String text) throws OrtException {
        // モデル入力は NFKC + 空白を ▁ に。位置は元の文字列へ対応づける。
        StringBuilder in = new StringBuilder();
        List<Integer> origEnd = new ArrayList<>();
        int a = 0, b = text.length();
        while (a < b && Character.isWhitespace(text.charAt(a))) a++;
        while (b > a && Character.isWhitespace(text.charAt(b - 1))) b--;
        for (int i = a; i < b; ) {
            int next = i + Character.charCount(text.codePointAt(i));
            while (next < b && (text.charAt(next) == 'ﾞ' || text.charAt(next) == 'ﾟ')) next++;
            String norm = Normalizer.normalize(text.substring(i, next), Normalizer.Form.NFKC);
            if (Character.isWhitespace(text.charAt(i))) norm = "▁";
            for (int k = 0; k < norm.length(); k++) { in.append(norm.charAt(k)); origEnd.add(next); }
            i = next;
        }
        if (in.length() == 0) return text;

        List<Token> tokens = tokenize(in.toString());
        long[] input = new long[tokens.size() + 2];
        long[] mask = new long[input.length];
        input[0] = 1;
        input[input.length - 1] = 2;
        for (int i = 0; i < tokens.size(); i++) input[i + 1] = tokens.get(i).id;
        java.util.Arrays.fill(mask, 1);

        String[] markAt = new String[text.length() + 1];
        try (OnnxTensor x = OnnxTensor.createTensor(env, new long[][] {input});
             OnnxTensor m = OnnxTensor.createTensor(env, new long[][] {mask});
             OrtSession.Result res = session.run(Map.of("input_ids", x, "attention_mask", m))) {
            float[][] logits = ((float[][][]) res.get(0).getValue())[0];
            for (int i = 0; i < tokens.size(); i++) {
                float[] l = logits[i + 1];
                double sum = 0;
                for (float v : l) sum += Math.exp(v);
                int top = 0; // ！は使わない。、は確率が高いときだけ。
                for (int k = 1; k < 4; k++) {
                    if (k == 1 && Math.exp(l[1]) / sum < commaMin) continue;
                    if (l[k] > l[top]) top = k;
                }
                if (top > 0) if (top > 0) markAt[origEnd.get(tokens.get(i).end - 1)] = LABELS[top];
            }
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            out.append(text.charAt(i));
            String mk = markAt[i + 1];
            if (mk == null || mk.isEmpty()) continue;
            if (MARKS.indexOf(text.charAt(i)) >= 0) continue;
            if (i + 1 < text.length() && MARKS.indexOf(text.charAt(i + 1)) >= 0) continue;
            out.append(mk);
        }
        return out.toString();
    }

    @Override
    public void close() throws OrtException { session.close(); }
}
