import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
public class Cli {
    public static void main(String[] a) throws Exception {
        var p = new jp.local.punctja.Punctuator(Files.readAllBytes(Path.of("assets/model.onnx")), new FileInputStream("assets/vocab.tsv"));
        var r = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        var out = new PrintStream(System.out, true, "UTF-8");
        for (String s; (s = r.readLine()) != null; ) out.println(p.restore(s));
    }
}
