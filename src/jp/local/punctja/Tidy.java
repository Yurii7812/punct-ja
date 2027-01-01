package jp.local.punctja;

import android.content.Context;

/** 手で呼んだ時の整え方（メニュー・浮かぶボタン・コピーした文）。Engine.HANDLER の上で呼ぶ */
final class Tidy {
    static String byHand(Context c, String in) throws Exception {
        return byHand(c, in, Engine.handMode(c)); // オフでも手で呼べば整える
    }

    static String byHand(Context c, String in, int mode) throws Exception {
        String out = Punctuator.alone(in);
        if (out != null) return out;
        boolean lines = mode >= Engine.LINES;
        out = Engine.get(c.getApplicationContext()).restore(lines ? Punctuator.joinLines(Breaks.unbreak(in)) : in);
        return lines ? Engine.breakUp(c, out, mode) : out;
    }
}
