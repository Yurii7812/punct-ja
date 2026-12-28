public class Br {
    public static void main(String[] a) throws Exception {
        var p = new jp.local.punctja.Punctuator(java.nio.file.Files.readAllBytes(java.nio.file.Path.of("assets/model.onnx")), new java.io.FileInputStream("assets/vocab.tsv"));
        var out = new java.io.PrintStream(System.out, true, "UTF-8");
        for (String s : new String[] {
            "明日の会議は午後三時から始まります資料の準備をお願いしますそれと場所は二階の会議室に変わりましたよろしいですか",
            "今日は朝から雨が降ってたから駅まで歩くのやめてバスに乗ったんだけどかなり混んでて座れなかったでも会社にはそんなに遅れなかったから特に問題なかった",
            "今日は朝から雨が降っていたので駅まで歩くのをやめてバスに乗りましたバスはかなり混んでいて座れませんでした会社には少し遅れて着きましたが特に問題はありませんでした午後は会議が二つあって資料を直すのに時間がかかりました明日は早めに出ようと思います",
        }) out.println(jp.local.punctja.Punctuator.breakLines(p.restore(s)) + "\n-----");
    }
}
