#!/bin/sh
# PC版を入れる。キーは Ctrl+Alt+.（KDE のシステム設定 → ショートカット で変えられる）
set -e
src=$(cd "$(dirname "$0")" && pwd)
dst="$HOME/.local/share/yuriiredraft"
mkdir -p "$dst" "$HOME/.local/share/applications"
cp "$src/trigger.py" "$src/menu.py" "$src/translate.py" "$src/redraft.py" "$src/words.py" "$src/sync.py" "$src/../assets/breaks.bin" "$dst/"
cat > "$HOME/.local/share/applications/yuriiredraft.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=yuriiredraft
Comment=選んだ文章に句読点と改行
Exec=/bin/true
NoDisplay=true
StartupNotify=false
X-KDE-Shortcuts=Ctrl+Alt+.
EOF
kwriteconfig6 --file kglobalshortcutsrc --group services --group yuriiredraft.desktop --key _launch 'Ctrl+Alt+.'
kbuildsycoca6 >/dev/null 2>&1

# 一覧は常駐させる（押すたびに読み込むと、出るのが遅い）
mkdir -p "$HOME/.config/systemd/user"
cat > "$HOME/.config/systemd/user/yuriiredraft.service" <<EOF
[Unit]
Description=yuriiredraft の一覧
PartOf=graphical-session.target
After=graphical-session.target

[Service]
ExecStart=/usr/bin/python3 -B $dst/menu.py --serve
Restart=always
RestartSec=2

[Install]
WantedBy=graphical-session.target
EOF
systemctl --user daemon-reload
systemctl --user enable yuriiredraft.service >/dev/null 2>&1
systemctl --user restart yuriiredraft.service

# 登録した言葉を、USB でつないだスマホと合わせる
cat > "$HOME/.config/systemd/user/yuriiredraft-sync.service" <<EOF
[Unit]
Description=yuriiredraft の登録の同期（USB）

[Service]
ExecStart=/usr/bin/python3 -B $dst/sync.py
Restart=always
RestartSec=10

[Install]
WantedBy=default.target
EOF
systemctl --user daemon-reload
systemctl --user enable yuriiredraft-sync.service >/dev/null 2>&1
systemctl --user restart yuriiredraft-sync.service
