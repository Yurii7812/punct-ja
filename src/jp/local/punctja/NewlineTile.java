package jp.local.punctja;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** 通知バーのボタン「整える」。押すと、オフ・句読点・句読点と改行 の一覧から選ぶ */
public class NewlineTile extends TileService {
    @Override
    public void onStartListening() { show(); }

    @Override
    public void onClick() { // 3つから選ぶ
        android.app.Dialog d = new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("yuriiredraft")
            .setSingleChoiceItems(Engine.MODES, Engine.mode(this), (dialog, mode) -> {
                Engine.setMode(this, mode);
                show();
                dialog.dismiss();
            })
            .create();
        showDialog(d);
    }

    private void show() {
        Tile t = getQsTile();
        if (t == null) return;
        int mode = Engine.mode(this);
        t.setState(mode == Engine.OFF ? Tile.STATE_INACTIVE : Tile.STATE_ACTIVE);
        t.setLabel("yuriiredraft");
        t.setSubtitle(Engine.MODES[mode]);
        t.updateTile();
    }
}
