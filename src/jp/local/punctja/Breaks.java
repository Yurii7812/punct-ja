package jp.local.punctja;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 段落の切れ目らしさを、文の間ごとに点にする小さいモデル。特徴の作り方は tools/train_breaks.py と同じにする。
 *  すでにある改行は残す。足すのは空行だけ（それ以外の文は続ける）。 */
public final class Breaks {
    private static final int SIZE = 1 << 18;
    private static final Pattern RUN = Pattern.compile("[一-龠々]+|[ァ-ヶー]{2,}|[A-Za-z]{2,}");
    private static final Pattern SENTENCE = Pattern.compile("[^。？！]*[。？！]+[」』）]*|[^。？！]+$");
    private static final Pattern PROSE = Pattern.compile("[ぁ-んァ-ヶ一-龠]");
    private static final Pattern SKIP = Pattern.compile("^[ \\t　]*(\\[|!\\[|https?:|[|<>`・■□●○◆◇※①-⑳]|\\d+[.)．、] ?|[-*+#] )|https?://|\\]\\(");
    // はっきり話を切り替える言い方の前は、モデルの点が低くても切る
    private static final Pattern TURN = Pattern.compile("^(ところで|それはそうと|それはそれとして|話は?変わ|結論)");
    private final float[] w = new float[SIZE + 1];

    public Breaks(InputStream in) throws IOException {
        ByteBuffer.wrap(in.readAllBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(w);
    }

    private static int fnv(String s) {
        int h = 0x811c9dc5;
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) h = (h ^ (b & 255)) * 0x01000193;
        return h & (SIZE - 1);
    }

    private static Set<String> runs(List<String> s, int from, int to) {
        Set<String> out = new HashSet<>();
        Matcher m = RUN.matcher(String.join("", s.subList(Math.max(0, from), Math.min(s.size(), to))));
        while (m.find()) out.add(m.group());
        return out;
    }

    /** i 文目の前が段落の切れ目らしい度合い（0〜1） */
    double score(List<String> s, int i) {
        String before = s.get(i - 1), next = s.get(i), prev = before;
        while (!prev.isEmpty() && "。？！?!」』） ".indexOf(prev.charAt(prev.length() - 1)) >= 0) prev = prev.substring(0, prev.length() - 1);
        Set<Integer> f = new HashSet<>();
        for (int k = 1; k <= 6; k++) f.add(fnv("n" + k + "=" + next.substring(0, Math.min(k, next.length()))));
        for (int k = 1; k <= 5; k++) f.add(fnv("p" + k + "=" + prev.substring(Math.max(0, prev.length() - k))));
        for (int j = 0; j < Math.min(next.length(), 16) - 1; j++) f.add(fnv("nb=" + next.substring(j, j + 2)));
        f.add(fnv("end=" + before.substring(before.length() - 1)));
        Set<String> a = runs(s, i - 2, i);
        a.retainAll(runs(s, i, i + 2));
        f.add(fnv("ov=" + Math.min(a.size(), 3)));
        f.add(fnv("lp=" + Math.min(before.length() / 15, 6)));
        f.add(fnv("ln=" + Math.min(next.length() / 15, 6)));
        double z = w[0];
        for (int j : f) z += w[j + 1];
        return 1 / (1 + Math.exp(-z));
    }

    /** 目安の字数の近くで、意味の切れ目らしい所に空行を入れる。pc/redraft.py の paragraphs と同じ */
    public String add(String text, int target) {
        String[] lines = text.split("\n", -1);
        for (int k = 0; k < lines.length; k++) {
            if (!PROSE.matcher(lines[k]).find() || SKIP.matcher(lines[k]).find()) continue;
            List<String> s = new ArrayList<>();
            Matcher m = SENTENCE.matcher(lines[k]);
            while (m.find()) s.add(m.group());
            int n = s.size();
            if (n < 2) continue;
            double[] p = new double[n], best = new double[n + 1];
            int[] back = new int[n + 1];
            for (int i = 1; i < n; i++) p[i] = TURN.matcher(s.get(i)).find() ? 1 : score(s, i);
            for (int j = 1; j <= n; j++) {
                int size = 0;
                best[j] = Double.MAX_VALUE;
                for (int i = j - 1; i >= 0; i--) {
                    size += s.get(i).length();
                    double over = Math.max(0, size - target) / (double) target;
                    double under = Math.max(0, target / 2.0 - size) / (target / 2.0);
                    double cost = best[i] + 2 * over * over + under * under + (i > 0 ? 0.5 - p[i] : 0);
                    if (cost < best[j]) { best[j] = cost; back[j] = i; }
                }
            }
            boolean[] cut = new boolean[n + 1];
            for (int j = n; j > 0; j = back[j]) cut[back[j]] = true;
            StringBuilder out = new StringBuilder(s.get(0));
            for (int i = 1; i < n; i++) out.append(cut[i] ? "\n\n" : "").append(s.get(i));
            lines[k] = out.toString();
        }
        return String.join("\n", lines);
    }

    /** 前に入れた空行を外す（別の長さを選び直せるように）。文の終わりで切れた所だけ */
    static String unbreak(String text) {
        return text.replaceAll("([。？！][」』）]*)\n[ \t]*\n(?=[ \t]*[ぁ-んァ-ヶ一-龠])", "$1");
    }
}
