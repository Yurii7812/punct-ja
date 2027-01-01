#!/usr/bin/python3
"""スマホが USB でつながっている間、登録した言葉を合わせる。送るのは登録だけ。"""
import base64, json, os, re, shutil, subprocess, time
import words

ADB = shutil.which('adb') or os.path.expanduser('~/Android/Sdk/platform-tools/adb')
LOG = os.path.expanduser('~/.local/state/yuriiredraft.log')
EVERY = 30  # スマホの側で変えた分を取りに行く間隔（秒）

def adb(*args):
    try:
        return subprocess.run([ADB, *args], capture_output=True, text=True, timeout=30).stdout
    except (OSError, subprocess.TimeoutExpired):
        return ''

def devices():
    emulator = os.environ.get('YURIIREDRAFT_SYNC_EMULATOR')  # 試験の時だけ
    found = [line.split('\t')[0] for line in adb('devices').splitlines() if line.endswith('\tdevice')]
    return [s for s in found if bool(emulator) == s.startswith('emulator-')]

def sync(serial):
    data = {'rules': words.read(words.RULES, {}), 'at': words.read(words.AT, {})}
    arg = base64.b64encode(json.dumps(data, ensure_ascii=False).encode()).decode()
    out = adb('-s', serial, 'shell', 'content', 'call', '--uri', 'content://jp.local.punctja.sync',
              '--method', 'sync', '--arg', arg)
    m = re.search(r'data=([A-Za-z0-9+/=]+)', out)
    if not m:  # 入っていない・古い版
        return False
    phone = json.loads(base64.b64decode(m[1]))
    rules, at = words.read(words.RULES, {}), words.read(words.AT, {})  # 待つ間に変わったかもしれない
    new_rules, new_at = words.merge(rules, at, phone['rules'], phone['at'])
    if (new_rules, new_at) != (rules, at):
        words.write(words.AT, new_at)
        words.write(words.RULES, new_rules)
        log(f'同期した（登録 {len(new_rules)} 件）')
    return True

def log(what):
    os.makedirs(os.path.dirname(LOG), exist_ok=True)
    with open(LOG, 'a', encoding='utf-8') as f:
        f.write(time.strftime('%m-%d %H:%M:%S ') + what + '\n')

def changed():
    try:
        return os.stat(words.RULES).st_mtime_ns
    except OSError:
        return 0

def main():
    done = {}  # スマホ -> (その時の登録の更新時刻, 合わせた時)
    while True:
        now = devices()
        done = {s: v for s, v in done.items() if s in now}
        for s in now:
            if s not in done or done[s][0] != changed() or time.time() - done[s][1] > EVERY:
                try:
                    sync(s)
                except (ValueError, KeyError) as e:
                    log(f'同期できなかった: {type(e).__name__}')
                done[s] = (changed(), time.time())
        time.sleep(5)

if __name__ == '__main__':
    main()
