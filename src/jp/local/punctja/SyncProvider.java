package jp.local.punctja;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.util.Base64;
import java.nio.charset.StandardCharsets;

/** PC が USB ごしに呼ぶ。受け取った登録と合わせて、合わせた結果を返す（pc/sync.py） */
public class SyncProvider extends ContentProvider {
    @Override public Bundle call(String method, String arg, Bundle extras) {
        int uid = Binder.getCallingUid(); // call() には権限の指定が効かないので、ここで確かめる
        if (uid != 2000 && uid != 0) throw new SecurityException("adb only");
        if (!"sync".equals(method) || arg == null) return null;
        try {
            String out = Engine.sync(getContext(), new String(Base64.decode(arg, Base64.NO_WRAP), StandardCharsets.UTF_8));
            Bundle b = new Bundle();
            b.putString("data", Base64.encodeToString(out.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
            return b;
        } catch (org.json.JSONException e) {
            android.util.Log.e("PunctJa", "sync", e);
            return null;
        }
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
