import java.nio.file.*;
import java.util.*;
import jp.local.punctja.Words;

public class WordsTest {
    static Map<String, String> rules(String s) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String p : s.split("\\|")) if (!p.isEmpty()) m.put(p.split("=")[0], p.split("=")[1]);
        return m;
    }

    static void side(String s, Map<String, String> r, Map<String, Long> at) {
        for (String p : s.split("\\|")) {
            if (p.isEmpty()) continue;
            String[] kv = p.split("=", 2), vt = kv[1].split("@");
            if (!vt[0].isEmpty()) r.put(kv[0], vt[0]);
            if (!vt[1].equals("0")) at.put(kv[0], Long.parseLong(vt[1]));
        }
    }

    public static void main(String[] args) throws Exception {
        int bad = 0, total = 0;
        for (String line : Files.readAllLines(Paths.get(args[0]))) {
            String[] c = line.split("\t", -1);
            String got;
            if (c[0].equals("apply")) got = Words.apply(c[2], rules(c[1]));
            else if (c[0].equals("merge")) {
                Map<String, String> a = new LinkedHashMap<>(), b = new LinkedHashMap<>(), r = new LinkedHashMap<>();
                Map<String, Long> aAt = new HashMap<>(), bAt = new HashMap<>();
                side(c[1], a, aAt);
                side(c[2], b, bAt);
                Words.merge(a, aAt, b, bAt, r, new HashMap<>());
                List<String> out = new ArrayList<>();
                r.forEach((f, t) -> out.add(f + "=" + t));
                got = String.join("|", out);
            } else {
                List<String> out = new ArrayList<>();
                if (c[0].equals("learn")) {
                    for (String[] p : Words.learn(c[1], Arrays.asList(c[2]))) out.add(p[0] + "=" + p[1]);
                } else if (c[0].equals("register")) {
                    Map<String, String> r = rules(c[1]);
                    rules(c[2]).forEach((f, t) -> Words.register(r, f, t));
                    r.forEach((f, t) -> out.add(f + "=" + t));
                } else {
                    Map<String, String> r = rules(c[1]);
                    List<String[]> pairs = new ArrayList<>();
                    rules(c[2]).forEach((f, t) -> pairs.add(new String[] {f, t}));
                    Words.update(r, pairs);
                    r.forEach((f, t) -> out.add(f + "=" + t));
                }
                got = String.join("|", out);
            }
            total++;
            if (!got.equals(c[3])) { bad++; System.out.println(line + " → " + got); }
        }
        System.out.println("java: " + total + " 件中 " + bad + " 件違う");
        System.exit(bad == 0 ? 0 : 1);
    }
}
