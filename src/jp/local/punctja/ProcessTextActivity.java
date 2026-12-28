package jp.local.punctja;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

public class ProcessTextActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        CharSequence in = getIntent().getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        if (in == null) { finish(); return; }
        boolean readOnly = getIntent().getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false);
        Engine.HANDLER.post(() -> {
            String out = null;
            try {
                boolean lines = Engine.mode(this) != Engine.MARKS; // 手で呼んだ時は、オフでも句読点と改行
                out = Punctuator.alone(in.toString());
                if (out == null) {
                    out = Engine.get(getApplicationContext()).restore(lines ? Punctuator.joinLines(in.toString()) : in.toString());
                    if (lines) out = Punctuator.addBlanks(out);
                } }
            catch (Exception e) { Log.e("PunctJa", "process", e); }
            final String result = out;
            runOnUiThread(() -> {
                if (result == null) {
                    Toast.makeText(this, "句読点を追加できませんでした", Toast.LENGTH_SHORT).show();
                } else if (readOnly) {
                    getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("句読点", result));
                    Toast.makeText(this, "句読点を追加してコピーしました", Toast.LENGTH_SHORT).show();
                } else {
                    setResult(RESULT_OK, new Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, result));
                }
                finish();
            });
        });
    }
}
