package jp.local.punctja;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** 登録した「この並びは、こう書く」と、打ち直しから並びを見つける所。pc/words.py と同じ動き */
public final class Words {
    private static final String STRONG = "！!？?♪〜～…"; // 文末に足す登録ができる記号
    private static final String ENDS = "。．.\n" + STRONG;
    private static final String PLAIN = "。、．，,. \t\r\n　"; // 句読点と空白だけの違いは、覚えない

    /** 直した文を out に足して、直した数を返す。長い並びが先。文末の記号を足す登録は、文の終わりだけ */
    public static int apply(String text, Map<String, String> rules, StringBuilder out) {
        List<String> froms = new ArrayList<>();
        for (String f : rules.keySet()) if (!f.isEmpty()) froms.add(f);
        froms.sort(Comparator.comparingInt(String::length).reversed());
        int n = 0, i = 0;
        outer:
        while (i < text.length()) {
            for (String f : froms) {
                if (!text.startsWith(f, i)) continue;
                String t = rules.get(f);
                if (!t.equals(f) && t.startsWith(f) && text.startsWith(t, i)) { // もうその形
                    out.append(t);
                    i += t.length();
                    continue outer;
                }
                int end = i + f.length();
                char next = end < text.length() ? text.charAt(end) : 0;
                if (t.startsWith(f) && t.length() > f.length() && allIn(t.substring(f.length()), STRONG)) {
                    if (next != 0 && ENDS.indexOf(next) < 0) continue;
                    if (next != 0 && STRONG.indexOf(next) >= 0) {
                        out.append(f);
                        i = end;
                        continue outer;
                    }
                    if (next == '。' || next == '．') end++;
                    out.append(t);
                    n++;
                    i = end;
                    continue outer;
                }
                out.append(t);
                if (!t.equals(f)) n++;
                i = end;
                continue outer;
            }
            out.append(text.charAt(i++));
        }
        return n;
    }

    public static String apply(String text, Map<String, String> rules) {
        StringBuilder out = new StringBuilder();
        apply(text, rules, out);
        return out.toString();
    }

    private static boolean allIn(String s, String set) {
        for (int i = 0; i < s.length(); i++) if (set.indexOf(s.charAt(i)) < 0) return false;
        return true;
    }

    private static boolean noneIn(String s, String set) {
        for (int i = 0; i < s.length(); i++) if (set.indexOf(s.charAt(i)) >= 0) return false;
        return true;
    }

    private static char kind(char c) {
        if ((c >= '一' && c <= '鿿') || c == '々') return 'k';
        if ((c >= 'ァ' && c <= 'ヶ') || c == 'ー') return 'a';
        if ((c < 128 && Character.isLetterOrDigit(c)) || (c >= '０' && c <= 'ｚ' && Character.isLetterOrDigit(c))) return 'l';
        return 0;
    }

    /** 空白を詰める。英数字の間の空白は、単語の区切りなので1つ残す */
    private static String squeeze(String s, int max) {
        StringBuilder b = new StringBuilder();
        boolean space = false;
        for (int i = 0; i < s.length() && b.length() < max; i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) { space = true; continue; }
            if (space && b.length() > 0 && word(b.charAt(b.length() - 1)) && word(c)) b.append(' ');
            b.append(c);
            space = false;
        }
        return b.toString();
    }

    private static boolean word(char c) { return c < 128 && Character.isLetterOrDigit(c); }

    /** s を o のどこかに当てる。違いの所 {o の始め, 終わり, s の始め, 終わり} を hunks に入れて、違いの数を返す */
    private static int align(String s, String o, List<int[]> hunks) {
        int m = s.length(), n = o.length();
        int[][] d = new int[m + 1][n + 1];
        for (int i = 1; i <= m; i++) {
            d[i][0] = i;
            for (int j = 1; j <= n; j++)
                d[i][j] = Math.min(d[i - 1][j - 1] + (s.charAt(i - 1) != o.charAt(j - 1) ? 1 : 0), Math.min(d[i - 1][j], d[i][j - 1]) + 1);
        }
        int j = 0;
        for (int k = 1; k <= n; k++) if (d[m][k] <= d[m][j]) j = k;
        int cost = d[m][j], i = m;
        int[] open = null;
        while (i > 0) {
            boolean same = false;
            int ni = i, nj = j;
            if (j > 0 && d[i][j] == d[i - 1][j - 1] + (s.charAt(i - 1) != o.charAt(j - 1) ? 1 : 0)) {
                same = s.charAt(i - 1) == o.charAt(j - 1);
                ni--;
                nj--;
            } else if (d[i][j] == d[i - 1][j] + 1) ni--;
            else nj--;
            if (same) {
                if (open != null) { hunks.add(0, open); open = null; }
            } else if (open != null) { open[0] = nj; open[2] = ni; }
            else open = new int[] {nj, j, ni, i};
            i = ni;
            j = nj;
        }
        if (open != null) hunks.add(0, open);
        return cost;
    }

    /** 打ち直した文と、音声入力で入った文（新しい順）を比べて、{元の並び, 直した並び} */
    public static List<String[]> learn(String selected, List<String> originals) {
        List<String[]> pairs = new ArrayList<>();
        String s = squeeze(selected, 1500), o = null;
        if (s.length() < 2) return pairs;
        List<int[]> hunks = null;
        int best = Integer.MAX_VALUE;
        for (String original : originals) {
            String candidate = squeeze(original, 3000);
            List<int[]> found = new ArrayList<>();
            int cost = align(s, candidate, found);
            if (s.length() - cost >= 4 && cost <= Math.max(2, s.length() * 35 / 100) && cost < best) { best = cost; hunks = found; o = candidate; }
            if (best == 0) break;
        }
        if (o == null) return pairs;
        // 英単語の中の違いは、分けずに1つにまとめる
        for (int i = hunks.size() - 1; i > 0; i--) {
            int[] a = hunks.get(i - 1), b = hunks.get(i);
            int k = a[1];
            while (k < b[0] && kind(o.charAt(k)) == 'l') k++;
            if (k == b[0]) { a[1] = b[1]; a[3] = b[3]; hunks.remove(i); }
        }
        for (int[] h : hunks) {
            int a0 = h[0], a1 = h[1], b0 = h[2], b1 = h[3];
            String old = o.substring(a0, a1), now = s.substring(b0, b1);
            if (allIn(old + now, PLAIN + STRONG)) {
                if (allIn(old + now, PLAIN)) continue;
                int start = a0;
                while (start > 0 && (ENDS + "、").indexOf(o.charAt(start - 1)) < 0 && a0 - start < 30) start--;
                String phrase = o.substring(start, a0);
                if (phrase.length() >= 2) pairs.add(new String[] {phrase, phrase + now});
                continue;
            }
            if (allIn(now, PLAIN) || !noneIn(old + now, ENDS + "、")) continue;
            char l1 = old.isEmpty() ? 0 : kind(old.charAt(0)), l2 = now.isEmpty() ? 0 : kind(now.charAt(0));
            char r1 = old.isEmpty() ? 0 : kind(old.charAt(old.length() - 1)), r2 = now.isEmpty() ? 0 : kind(now.charAt(now.length() - 1));
            while (a0 > 0 && b0 > 0 && o.charAt(a0 - 1) == s.charAt(b0 - 1)) {
                char k = kind(o.charAt(a0 - 1));
                if (k == 0 || (k != l1 && k != l2)) break;
                a0--;
                b0--;
            }
            while (a1 < o.length() && b1 < s.length() && o.charAt(a1) == s.charAt(b1)) {
                char k = kind(o.charAt(a1));
                if (k == 0 || (k != r1 && k != r2)) break;
                a1++;
                b1++;
            }
            String f = o.substring(a0, a1), t = s.substring(b0, b1);
            if (f.length() >= 2 && f.length() <= 20 && t.length() <= 20
                    && pairs.stream().noneMatch(p -> p[0].equals(f) && p[1].equals(t))) pairs.add(new String[] {f, t});
        }
        if (pairs.size() > 5) pairs.clear();
        return pairs;
    }

    /** 二つの登録を合わせる。言葉ごとに、変えた（消した）時刻が新しい方。同じなら a、ある方 */
    public static void merge(Map<String, String> a, Map<String, Long> aAt, Map<String, String> b, Map<String, Long> bAt,
                             Map<String, String> rules, Map<String, Long> at) {
        java.util.Set<String> keys = new java.util.LinkedHashSet<>(a.keySet());
        keys.addAll(b.keySet());
        keys.addAll(aAt.keySet());
        keys.addAll(bAt.keySet());
        for (String k : keys) {
            long ta = aAt.getOrDefault(k, 0L), tb = bAt.getOrDefault(k, 0L);
            String v = ta > tb ? a.get(k) : tb > ta ? b.get(k) : a.containsKey(k) ? a.get(k) : b.get(k);
            if (v != null) rules.put(k, v);
            if (Math.max(ta, tb) > 0) at.put(k, Math.max(ta, tb));
        }
    }

    /** 打ち直しから覚える。元に戻した時は、その登録を消す */
    public static void update(Map<String, String> rules, List<String[]> pairs) {
        for (String[] p : pairs) {
            String f = p[0], t = p[1];
            if (t.startsWith(f) && (t.length() == f.length() || t.substring(f.length()).equals("。"))) { // 文末の記号をやめた
                rules.remove(f);
                continue;
            }
            List<String> made = new ArrayList<>();
            for (Map.Entry<String, String> e : rules.entrySet())
                if (e.getValue().equals(f) && !e.getKey().equals(f)) made.add(e.getKey());
            if (made.isEmpty()) rules.put(f, t);
            for (String k : made) {
                if (k.equals(t)) rules.remove(k);
                else rules.put(k, t);
            }
        }
    }
}
