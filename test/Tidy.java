// 改行の決まりの確かめ（almanote と同じ例文 test/breaks.txt。モデルは使わない）
public class Tidy {
    public static void main(String[] a) throws Exception {
        String all = java.nio.file.Files.readString(java.nio.file.Path.of("test/breaks.txt"));
        int bad = 0;
        for (String c : all.substring(0, all.length() - 1).split("\n===\n")) {
            String[] p = c.split("\n---\n", -1);
            String got = jp.local.punctja.Punctuator.breakLines(p[0]);
            if (!got.equals(p[1])) { bad++; System.out.println("NG\n--- 出た\n" + got + "\n--- 欲しい\n" + p[1]); }
        }
        for (String[] c : new String[][] {{"こんにちは。", "こんにちは"}, {"こんばんは", "こんばんは"}, {"ありがとうございます。", "ありがとうございます"},
                {"りんご。", "りんご"}, {"今日は雨だった。", null}, {"はい、そうです。", null}, {"明日の会議は三時からです。", null}})
            if (!java.util.Objects.equals(jp.local.punctja.Punctuator.alone(c[0]), c[1])) { bad++; System.out.println("NG " + c[0]); }
        System.out.println(bad == 0 ? "ok" : bad + " 件");
        System.exit(bad);
    }
}
