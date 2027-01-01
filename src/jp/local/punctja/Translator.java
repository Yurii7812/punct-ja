package jp.local.punctja;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OnnxTensorLike;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Marian の翻訳モデル（encoder.onnx・decoder.onnx・source.spm・vocab.tsv）を1組読んで使う。1文ずつ、端末の中だけ */
public final class Translator implements AutoCloseable {
    /** ファイル名から中身を返す。端末ではアプリの中身をそのまま、試験ではファイルを読む */
    public interface Files { ByteBuffer get(String name) throws IOException; }

    private static final int EOS = 0, UNK = 1, LIMIT = 256, LAYERS = 6, HEADS = 8, DIM = 64;
    // 文の区切り。英語の「.」は、空白の後が小文字でない時だけ（p.m. や 3.5 の途中では切らない）
    private static final Pattern SENTENCE = Pattern.compile("(?:[^。！？!?.]|\\.(?!\\s+[^a-z]|\\s*$))*(?:(?:[。！？!?]|\\.)+[」』）)\"]*|$)");
    private final OrtEnvironment env = OrtEnvironment.getEnvironment();
    private final OrtSession encoder, decoder;
    private final List<String> vocab = new ArrayList<>();
    private final Map<String, Integer> ids = new HashMap<>();
    private final Map<String, Float> pieces = new HashMap<>();
    private int longest = 1;
    private float unknown;

    public Translator(Files files) throws IOException, OrtException {
        byte[] v = new byte[files.get("vocab.tsv").remaining()];
        files.get("vocab.tsv").get(v);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new java.io.ByteArrayInputStream(v), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) { ids.put(line, vocab.size()); vocab.add(line); }
        }
        readPieces(files.get("source.spm"));
        try (OrtSession.SessionOptions o = new OrtSession.SessionOptions()) {
            o.setIntraOpNumThreads(4);
            encoder = env.createSession(files.get("encoder.onnx"), o);
            decoder = env.createSession(files.get("decoder.onnx"), o);
        }
    }

    /** sentencepiece のモデル（protobuf）から、切り分けに使う語と点だけを読む */
    private void readPieces(ByteBuffer b) {
        b = b.slice().order(ByteOrder.LITTLE_ENDIAN);
        float min = 0;
        while (b.hasRemaining()) {
            int key = (int) varint(b);
            if ((key & 7) != 2) { skip(b, key & 7); continue; }
            int size = (int) varint(b), end = b.position() + size;
            if (key >>> 3 == 1) {
                String piece = null;
                float score = 0;
                int type = 1;
                while (b.position() < end) {
                    int k = (int) varint(b);
                    if (k == 0x0a) {
                        byte[] s = new byte[(int) varint(b)];
                        b.get(s);
                        piece = new String(s, StandardCharsets.UTF_8);
                    } else if (k == 0x15) score = b.getFloat();
                    else if (k == 0x18) type = (int) varint(b);
                    else skip(b, k & 7);
                }
                if (type == 1 && piece != null) {
                    pieces.put(piece, score);
                    longest = Math.max(longest, piece.length());
                    min = Math.min(min, score);
                }
            }
            b.position(end);
        }
        unknown = min - 10;
    }

    private static long varint(ByteBuffer b) {
        long v = 0;
        for (int shift = 0; ; shift += 7) {
            byte x = b.get();
            v |= (long) (x & 127) << shift;
            if (x >= 0) return v;
        }
    }

    private static void skip(ByteBuffer b, int wire) {
        if (wire == 0) varint(b);
        else if (wire == 2) { int n = (int) varint(b); b.position(b.position() + n); }
        else b.position(b.position() + (wire == 5 ? 4 : 8));
    }

    /** 一番それらしい切り分け（Viterbi） */
    private long[] encode(String sentence) {
        String s = "▁" + Normalizer.normalize(sentence, Normalizer.Form.NFKC).trim().replaceAll("\\s+", "▁");
        int n = s.length();
        float[] best = new float[n + 1];
        int[] from = new int[n + 1];
        String[] took = new String[n + 1];
        for (int i = 1; i <= n; i++) best[i] = -Float.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            if (best[i] == -Float.MAX_VALUE) continue;
            for (int j = i + 1; j <= Math.min(n, i + longest); j++) {
                String piece = s.substring(i, j);
                Float score = pieces.get(piece);
                if (score != null && best[i] + score > best[j]) { best[j] = best[i] + score; from[j] = i; took[j] = piece; }
            }
            int j = i + Character.charCount(s.codePointAt(i));
            if (best[i] + unknown > best[j]) { best[j] = best[i] + unknown; from[j] = i; took[j] = s.substring(i, j); }
        }
        List<Integer> out = new ArrayList<>();
        for (int i = n; i > 0; i = from[i]) {
            Integer id = ids.get(took[i]);
            out.add(0, id == null ? UNK : id);
        }
        if (out.size() > LIMIT) out = out.subList(0, LIMIT);
        long[] a = new long[out.size() + 1];
        for (int i = 0; i < out.size(); i++) a[i] = out.get(i);
        a[out.size()] = EOS;
        return a;
    }

    private OnnxTensor longs(long[] a) throws OrtException {
        return OnnxTensor.createTensor(env, LongBuffer.wrap(a), new long[] {1, a.length});
    }

    /** 1文を訳す。一番それらしい語を順に選ぶ。同じ3語の並びは繰り返さない */
    private String sentence(String text) throws OrtException {
        long[] in = encode(text), mask = new long[in.length];
        java.util.Arrays.fill(mask, 1);
        int pad = vocab.size() - 1;
        List<Integer> out = new ArrayList<>();
        List<AutoCloseable> open = new ArrayList<>();
        try (OnnxTensor x = longs(in); OnnxTensor m = longs(mask);
             OrtSession.Result encoded = encoder.run(Map.of("input_ids", x, "attention_mask", m))) {
            Map<String, OnnxTensorLike> feed = new HashMap<>();
            feed.put("encoder_attention_mask", m);
            feed.put("encoder_hidden_states", (OnnxTensor) encoded.get(0));
            OnnxTensor empty = OnnxTensor.createTensor(env, FloatBuffer.allocate(0), new long[] {1, HEADS, 0, DIM});
            open.add(empty);
            for (int l = 0; l < LAYERS; l++)
                for (String side : new String[] {"decoder", "encoder"})
                    for (String kv : new String[] {"key", "value"})
                        feed.put("past_key_values." + l + "." + side + "." + kv, empty);
            int last = pad; // 出だしの印は pad と同じ
            for (int step = 0; step < Math.min(LIMIT, in.length * 3 + 20); step++) {
                OnnxTensor y = longs(new long[] {last});
                OnnxTensor cached = OnnxTensor.createTensor(env, new boolean[] {step > 0});
                open.add(y);
                open.add(cached);
                feed.put("input_ids", y);
                feed.put("use_cache_branch", cached);
                OrtSession.Result r = decoder.run(feed);
                open.add(r);
                float[] logits = ((float[][][]) r.get("logits").get().getValue())[0][0];
                logits[pad] = -Float.MAX_VALUE;
                ban(out, logits);
                int pick = 0;
                for (int i = 1; i < logits.length; i++) if (logits[i] > logits[pick]) pick = i;
                if (pick == EOS) break;
                out.add(last = pick);
                for (int l = 0; l < LAYERS; l++)
                    for (String kv : new String[] {"key", "value"}) {
                        String name = l + ".decoder." + kv;
                        feed.put("past_key_values." + name, (OnnxTensor) r.get("present." + name).get());
                        if (step == 0) { // 原文の側は、1回目の物を使い続ける
                            name = l + ".encoder." + kv;
                            feed.put("past_key_values." + name, (OnnxTensor) r.get("present." + name).get());
                        }
                    }
            }
        } finally {
            for (AutoCloseable c : open)
                try { c.close(); } catch (Exception ignored) { }
        }
        StringBuilder s = new StringBuilder();
        for (int id : out) if (id != UNK) s.append(vocab.get(id));
        return s.toString().replace('▁', ' ').trim();
    }

    private static void ban(List<Integer> out, float[] logits) {
        int n = out.size();
        for (int i = 0; i + 2 < n; i++)
            if (out.get(i).equals(out.get(n - 2)) && out.get(i + 1).equals(out.get(n - 1))) logits[out.get(i + 2)] = -Float.MAX_VALUE;
    }

    /** 改行は残し、1文ずつ訳す */
    public String translate(String text) throws OrtException {
        String[] lines = text.split("\n", -1);
        for (int k = 0; k < lines.length; k++) {
            StringBuilder out = new StringBuilder();
            Matcher m = SENTENCE.matcher(lines[k].trim());
            while (m.find()) {
                if (m.group().trim().isEmpty()) continue;
                if (out.length() > 0) out.append(' ');
                out.append(sentence(m.group()));
            }
            lines[k] = out.toString();
        }
        return String.join("\n", lines);
    }

    @Override public void close() throws OrtException {
        encoder.close();
        decoder.close();
    }
}
