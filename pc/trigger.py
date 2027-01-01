#!/usr/bin/python3 -S
# Ctrl+Alt+. で呼ぶ。待っている menu.py につなぐだけ（止まっていれば起こす）
import os, socket, subprocess, time

path = os.path.join(os.environ.get('XDG_RUNTIME_DIR') or '/tmp', 'yuriiredraft.sock')
for attempt in range(30):
    try:
        with socket.socket(socket.AF_UNIX) as s:
            s.connect(path)
        break
    except OSError:
        if not attempt:
            subprocess.run(['systemctl', '--user', 'restart', 'yuriiredraft.service'])
        time.sleep(0.1)
