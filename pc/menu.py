#!/usr/bin/python3
"""文章を選ぶと右端に出る4つ（適用・前回の長さ・前回の言葉・修正）。クリックか、Ctrl+Alt+. を押してから数字。
右クリック（キーボードは Shift+番号）で、適用の設定・長さ・言葉を選ぶ。修正は、今回だけ・登録・一覧。"""
import os, re, signal, socket, subprocess, sys, tempfile, time
import evdev
from evdev import ecodes
sys.path.insert(0, os.path.dirname(os.path.realpath(__file__)))
import words

def keyboards_now():
    out = []
    for path in evdev.list_devices():
        d = evdev.InputDevice(path)
        keys_of = d.capabilities().get(ecodes.EV_KEY, [])
        if ecodes.KEY_1 in keys_of and ecodes.KEY_A in keys_of and 'ydotool' not in d.name:
            out.append(d)
    return out

def grab_keyboards():
    """番号が元の窓に打たれないように、キーボードを一時的に受け持つ。ショートカットのキーを離してから"""
    boards = keyboards_now()
    until = time.time() + 3
    while any(d.active_keys() for d in boards):  # 押したまま受け持つと、離したことが元の窓に伝わらない
        if time.time() > until:
            return []
        time.sleep(0.005)
    for d in boards:
        d.grab()
    for d in boards:  # 受け持つ前に押されたキーは、元の窓に届いているので捨てる
        try:
            list(d.read())
        except BlockingIOError:
            pass
    return boards

from PyQt6.QtCore import Qt, QEventLoop, QProcess, QSocketNotifier, QTimer
from PyQt6.QtWidgets import QApplication, QHBoxLayout, QPushButton, QWidget

HERE = os.path.dirname(os.path.realpath(__file__))
MODELS = os.path.expanduser('~/.local/share/almanote-punct')
SAVED = os.path.expanduser('~/.config/yuriiredraft/length')
POS = os.path.expanduser('~/.config/yuriiredraft/pos')  # ドラッグで置いた場所
LANGS = [('A', '英語'), ('Я', 'ロシア語')]
LENGTHS = [('☰', '長'), ('☷', '中'), ('⁞', '短')]
FIXES = [('✎', '今回だけ'), ('＋', '登録'), ('☰', '一覧')]  # 「修正」の右クリック

def length():  # redraft.py の番号。2=長 3=中 4=短
    try:
        with open(SAVED) as f:
            saved = f.read().strip()
    except OSError:
        saved = ''
    return saved if saved in ('2', '3', '4') else '3'

def remember(mode):
    os.makedirs(os.path.dirname(SAVED), exist_ok=True)
    with open(SAVED, 'w') as f:
        f.write(mode)

LOG = os.path.expanduser('~/.local/state/yuriiredraft.log')

def log(what):  # うまく動かない時に見る。文章の中身は書かない
    os.makedirs(os.path.dirname(LOG), exist_ok=True)
    with open(LOG, 'a') as f:
        f.write(time.strftime('%m-%d %H:%M:%S ') + what + '\n')

def say(message):
    log(message)
    subprocess.run(['notify-send', '-a', 'yuriiredraft', '-t', '4000', 'yuriiredraft', message])

LANG = os.path.expanduser('~/.config/yuriiredraft/lang')

def language():  # 'en' か 'ru'。初めは英語
    try:
        with open(LANG) as f:
            return 'ru' if f.read().strip() == 'ru' else 'en'
    except OSError:
        return 'en'

APPLY = os.path.expanduser('~/.config/yuriiredraft/apply')

def setting():  # 「適用」の整え方。長・中・短のボタンとは別。1=句読点だけ 2=長 3=中 4=短（初めは中）
    try:
        with open(APPLY) as f:
            saved = f.read().strip()
    except OSError:
        saved = ''
    return saved if saved in ('1', '2', '3', '4') else '3'

SETTINGS = [('、', '句読点だけ'), ('☰', '長'), ('☷', '中'), ('⁞', '短')]  # 「適用」の設定。並びは redraft.py の 1〜4

def main_items():  # タップすると何になるかを、そのまま名前にする
    return [('✓', '適用'), ('¶', LENGTHS[int(length()) - 2][1]), ('A/あ', LANGS[('en', 'ru').index(language())][1]),
            ('✎', '修正')]

def clipboard():
    return subprocess.run(['wl-paste', '-n', '-t', 'text'], capture_output=True, timeout=5).stdout.decode('utf-8', 'replace')

def selection():  # 範囲選択している文（Linux の「選ぶだけでコピー」の方）。一覧を出す前に取る
    done = subprocess.run(['wl-paste', '-p', '-n', '-t', 'text'], capture_output=True, timeout=5)
    return done.stdout.decode('utf-8', 'replace') if done.returncode == 0 else ''

TERMINALS = ('konsole', 'terminal', 'kitty', 'alacritty', 'wezterm', 'foot', 'xterm', 'yakuake', 'ghostty')

def window_class():  # 今の窓の種類。KWin に聞く。分からなければ ''
    try:
        script = tempfile.NamedTemporaryFile('w', suffix='.js', delete=False)
        mark = f'YRWIN{time.time_ns()}'
        script.write(f'print("{mark} " + (workspace.activeWindow ? workspace.activeWindow.resourceClass : ""));')
        script.close()
        kwin = ['qdbus6', 'org.kde.KWin', '/Scripting']
        for command in (['loadScript', script.name, mark], ['start'], ['unloadScript', mark]):
            subprocess.run(kwin + ['org.kde.kwin.Scripting.' + command[0]] + command[1:], capture_output=True, timeout=3)
            if command[0] == 'start':
                time.sleep(0.2)
        os.unlink(script.name)
        got = subprocess.run(['journalctl', '--user', '--since', '-5 sec', '-o', 'cat', '--no-pager'], capture_output=True, timeout=3)
        found = re.findall(mark + r' (\S+)', got.stdout.decode('utf-8', 'replace'))
        return found[-1].lower() if found else ''
    except Exception as e:
        log(f'窓の種類が分からない {type(e).__name__}')
        return ''

def copy():  # 選んでいる文をアプリにコピーさせる（選択はそのまま）。できなければ ''
    old = clipboard()
    mark = f'yuriiredraft-{time.time_ns()}'
    set_clipboard(mark)
    keys(29, 46)  # Ctrl+C
    for _ in range(20):
        time.sleep(0.05)
        text = clipboard()
        if text != mark:
            return text
    set_clipboard(old)
    return ''

def paste(text):
    set_clipboard(text)
    time.sleep(0.1)
    keys(29, 47)  # Ctrl+V
    time.sleep(1.5)  # すぐ終わると、クリップボードを持つ wl-copy も一緒に止められ、貼る中身が消えることがある

def set_clipboard(text):
    subprocess.run(['wl-copy'], input=text.encode('utf-8'), timeout=5)

def keys(*codes):  # ydotool のキー番号。押して逆の順に離す
    subprocess.run(['ydotool', 'key'] + [f'{c}:1' for c in codes] + [f'{c}:0' for c in reversed(codes)], timeout=5)

def convert(mode, text):  # (結果, できなかった時の知らせ)
    if mode in ('en', 'ru'):
        if not re.search('[ぁ-んァ-ヶ一-龠]', text):
            return None, '翻訳できるのは、日本語の文です'
        say('訳しています…')
        command = [os.path.join(HERE, 'venv/bin/python'), '-B', os.path.join(HERE, 'translate.py'), os.path.join(HERE, 'models'), mode]
    else:
        command = [os.path.join(MODELS, 'venv/bin/python'), '-B', os.path.join(HERE, 'redraft.py'), MODELS, mode]
    done = subprocess.run(command, input=text.encode('utf-8'), capture_output=True, timeout=180)
    result = done.stdout.decode('utf-8')
    if done.returncode or not result:
        print(done.stderr.decode('utf-8', 'replace'), file=sys.stderr)
        return None, '翻訳できませんでした' if mode in ('en', 'ru') else '整えられませんでした'
    if result == text:
        return None, '直す所はありません'
    return result, ''

def run(mode, text, window):
    """選択はそのままなので、貼れば上書きになる。端末では貼らずにコピーだけ"""
    log('選んだ操作 ' + mode)
    if not any(t in window for t in TERMINALS):  # 端末の Ctrl+C は中断になるので、選ぶだけで取れる方を使う
        text = copy()
        log(f'コピーできた字数 {len(text)}')
    if not text.strip():
        return say('文章を選んでから押してください')
    try:
        result, why = convert(mode, text)
    except Exception as e:
        result, why = None, f'失敗しました（{type(e).__name__}）'
    if why:
        say(why)
    elif any(t in window for t in TERMINALS):
        set_clipboard(result)
        say('端末では上書きできないので、コピーしました')
        time.sleep(1.5)
    else:
        paste(result)
        log('貼り付けた')

def paste_or_copy(result, window):
    if any(t in window for t in TERMINALS):
        set_clipboard(result)
        say('端末では上書きできないので、コピーしました')
        time.sleep(1.5)
    else:
        paste(result)

def dialog(*args):  # kdialog。やめた時は None。待っている間は、固まった時の見張りを止める
    signal.alarm(0)
    done = subprocess.run(['kdialog', '--title', 'yuriiredraft'] + list(args), capture_output=True)
    signal.alarm(200)
    time.sleep(0.3)  # 元の窓に戻るのを待つ
    return done.stdout.decode('utf-8').rstrip('\n') if done.returncode == 0 else None

def show_list():
    rules = words.read(words.RULES, {})
    if not rules:
        return say('登録した言葉はありません')
    keys_ = list(rules)
    args = ['--separate-output', '--checklist', '消すものにチェックして OK']
    for i, f in enumerate(keys_):
        args += [str(i), f'{f} → {rules[f]}', 'off']
    chosen = dialog(*args)
    if chosen:
        rules = words.read(words.RULES, {})
        for i in chosen.split():
            rules.pop(keys_[int(i)], None)
        words.save(rules)
        say(f'{len(chosen.split())}件消しました')

def register(text, window, save):
    short = text.strip() if len(text.strip()) <= 30 and '\n' not in text.strip() else ''
    source = dialog('--inputbox', '直す前の言葉', short)
    if not source:
        return
    target = dialog('--inputbox', f'「{source}」は、こう書く（同じままなら、直さない登録）', source)
    if not target:
        return
    if save:
        rules = words.read(words.RULES, {})
        words.register(rules, source, target)
        words.save(rules)
    result, n = words.apply(text, {source: target})
    if n:
        paste_or_copy(result, window)
    say(f'{source} → {target}' + ('を登録しました' if save else f'（{n}か所直しました）'))

def fix(choice, text, window):
    """修正: 打ち直した所と音声入力の文を比べて、残りも直す。そのまま登録（今回だけ の時は覚えない）"""
    if choice == 'fix-list':
        return show_list()
    if not any(t in window for t in TERMINALS):
        text = copy()
    if not text.strip():
        return say('文章を選んでから押してください')
    if choice == 'fix-add':
        return register(text, window, True)
    save = choice == 'fix'
    rules = words.read(words.RULES, {})
    pairs = words.learn(text, words.read(words.VOICE, []))
    if pairs:
        now = {}
        for f, t in pairs:
            if t == f + '。':  # 文末の記号をやめた
                now.update({f + c: t for c in words.STRONG})
            else:
                now[f] = t
        result, n = words.apply(text, now)
        if save:
            words.update(rules, pairs)
            words.save(rules)
        if result != text:
            paste_or_copy(result, window)
        return say('、'.join(f'{f} → {t}' for f, t in pairs) + f'：ほかに{n}か所直し' + ('、覚えました' if save else 'ました'))
    result, n = words.apply(text, rules)
    if n:
        paste_or_copy(result, window)
        return say(f'登録した言葉を{n}か所直しました')
    register(text, window, save)

DIGITS = {ecodes.KEY_1: 1, ecodes.KEY_2: 2, ecodes.KEY_3: 3, ecodes.KEY_4: 4,
          ecodes.KEY_KP1: 1, ecodes.KEY_KP2: 2, ecodes.KEY_KP3: 3, ecodes.KEY_KP4: 4}
SHIFTS = (ecodes.KEY_LEFTSHIFT, ecodes.KEY_RIGHTSHIFT)
QUIET_KEYS = SHIFTS + tuple(getattr(ecodes, 'KEY_' + k) for k in
    ('LEFTCTRL', 'RIGHTCTRL', 'LEFTALT', 'RIGHTALT', 'LEFTMETA', 'UP', 'DOWN', 'LEFT', 'RIGHT', 'HOME', 'END', 'PAGEUP', 'PAGEDOWN'))  # 選ぶのに使うキー

class Button(QPushButton):
    """左クリックで実行、右クリックで選び直し、つかんで動かせば移動"""
    def __init__(self, text, menu, n):
        super().__init__(text)
        self.menu, self.n, self.start, self.dragged = menu, n, None, False

    def mousePressEvent(self, e):
        if e.button() == Qt.MouseButton.RightButton:
            return QTimer.singleShot(0, lambda: self.menu.hold(self.n))
        self.start, self.dragged = (e.globalPosition().toPoint(), self.menu.pos()), False
        super().mousePressEvent(e)

    def mouseMoveEvent(self, e):
        if not self.start:
            return
        moved = e.globalPosition().toPoint() - self.start[0]
        if self.dragged or moved.manhattanLength() > 8:
            self.dragged = True
            self.menu.move(self.start[1] + moved)

    def mouseReleaseEvent(self, e):
        self.start = None
        if self.dragged:
            self.setDown(False)
            return self.menu.save_pos()
        super().mouseReleaseEvent(e)

class Menu(QWidget):
    """選択を奪わないように、フォーカスを取らない窓（ウィンドウ管理を通さない X11 の窓）"""
    def __init__(self):
        super().__init__()
        self.choice = None  # redraft.py の番号か 'en'・'ru'・'fix…'
        self.sub = None  # 'setting'・'lengths'・'langs'・'fix'
        self.loop = None  # キーボードで操作している時
        self.picked = None  # 自動で出した時の、閉じた後の呼び先
        self.setWindowFlags(Qt.WindowType.FramelessWindowHint | Qt.WindowType.WindowStaysOnTopHint
                            | Qt.WindowType.X11BypassWindowManagerHint | Qt.WindowType.WindowDoesNotAcceptFocus)
        self.setAttribute(Qt.WidgetAttribute.WA_ShowWithoutActivating)
        self.row = QHBoxLayout(self)
        self.show_items(main_items())

    def show_items(self, items):
        while self.row.count():
            self.row.takeAt(0).widget().setParent(None)
        for n, (icon, name) in enumerate(items, 1):
            b = Button(f'{icon}\n{n}  {name}', self, n)
            b.setStyleSheet('font-size: 13pt; min-width: 4.5em; padding: 10px 6px;')
            b.setFocusPolicy(Qt.FocusPolicy.NoFocus)
            b.clicked.connect(lambda _, n=n: self.pick(n))
            self.row.addWidget(b)
        self.adjustSize()
        self.place()

    def place(self):  # 置いた場所。初めは右端の中ほど
        if not self.screen():
            return
        area = self.screen().availableGeometry()
        try:
            with open(POS) as f:
                x, y = map(int, f.read().split())
        except (OSError, ValueError):
            x, y = area.right(), area.center().y() - self.height() // 2
        self.move(max(area.left(), min(x, area.right() - self.width() + 1)),
                  max(area.top(), min(y, area.bottom() - self.height() + 1)))

    def save_pos(self):
        os.makedirs(os.path.dirname(POS), exist_ok=True)
        with open(POS, 'w') as f:
            f.write(f'{self.x()} {self.y()}')

    def hold(self, n):  # 適用の設定・長さ・言葉・修正のやり方を選ぶ（右クリックか Shift+番号）
        if self.sub or n not in (1, 2, 3, 4):
            return
        self.sub = ('setting', 'lengths', 'langs', 'fix')[n - 1]
        self.show_items((SETTINGS, LENGTHS, LANGS, FIXES)[n - 1])

    def pick(self, n):
        if self.sub == 'setting':
            if n > len(SETTINGS):
                return
            self.choice = str(n)
            os.makedirs(os.path.dirname(APPLY), exist_ok=True)
            with open(APPLY, 'w') as f:
                f.write(self.choice)
        elif self.sub == 'langs':
            if n > len(LANGS):
                return
            self.choice = ('en', 'ru')[n - 1]
            os.makedirs(os.path.dirname(LANG), exist_ok=True)
            with open(LANG, 'w') as f:
                f.write(self.choice)
        elif self.sub == 'lengths':
            if n > len(LENGTHS):
                return
            self.choice = str(n + 1)
            remember(self.choice)
        elif self.sub == 'fix':
            if n > len(FIXES):
                return
            self.choice = ('fix-once', 'fix-add', 'fix-list')[n - 1]
        elif n == 1:
            self.choice = setting()
        elif n == 2:
            self.choice = length()
        elif n == 3:
            self.choice = language()
        elif n == 4:
            self.choice = 'fix'
        else:
            return
        self.done()

    def key(self, code, shift=False):  # 番号で選ぶ。Shift を押していれば選び直し。ほかのキーはやめる
        if code in DIGITS:
            (self.hold if shift and not self.sub else self.pick)(DIGITS[code])
        else:
            self.done()

    def done(self):
        self.close()
        if self.loop:
            self.loop.quit()
        elif self.picked:
            picked, self.picked = self.picked, None
            picked(self)

SOCKET = os.path.join(os.environ.get('XDG_RUNTIME_DIR') or '/tmp', 'yuriiredraft.sock')

def choose(menu, boards):
    """boards を受け持ったまま、番号かクリックを待つ。終わったら必ず手放す"""
    pressed = {}  # 押したキー → その時 Shift を押していたか。離されてから動く（離す前に手放すと、元の窓に半端なキーが届く）
    shifts = set()

    def read(d):
        for e in d.read():
            if e.type != ecodes.EV_KEY:
                continue
            if e.code in SHIFTS:
                (shifts.add if e.value else shifts.discard)(e.code)
            elif e.value == 1:
                pressed[e.code] = bool(shifts)
            elif e.value == 0 and e.code in pressed:
                menu.key(e.code, pressed.pop(e.code))

    watchers = []
    loop = menu.loop = QEventLoop()
    timeout = QTimer(singleShot=True)
    timeout.timeout.connect(menu.done)
    try:
        for d in boards:
            w = QSocketNotifier(d.fd, QSocketNotifier.Type.Read)
            w.activated.connect(lambda *_, d=d: read(d))
            watchers.append(w)
        timeout.start(15000)
        loop.exec()
    finally:
        timeout.stop()
        for w in watchers:
            w.setEnabled(False)
        for d in boards:
            d.ungrab()
            d.close()

def open_menu(app):
    signal.alarm(20)  # 固まったら終わって、キーボードを手放す（常駐は systemd が起こし直す）
    start = time.time()
    menu = Menu()
    menu.show()  # 先に出す。キーボードは、ショートカットのキーを離してから受け持つ
    app.processEvents()
    log(f'一覧を出した（{(time.time() - start) * 1000:.0f}ms）')
    boards = grab_keyboards()
    if not boards:
        signal.alarm(0)
        menu.close()
        return say('キーボードを読めませんでした。キーを離して、もう一度押してください')
    text = selection()
    choose(menu, boards)
    log(f'一覧を閉じた（選んだ番号 {menu.choice}）')
    signal.alarm(200)
    app.processEvents()
    act(menu.choice, text)

def act(choice, text):
    if choice:
        signal.alarm(200)
        window = window_class()  # 番号の後で調べる（窓が早く出るように）
        log(f'窓 {window or "?"}、選んでいた字数 {len(text)}')
        if choice.startswith('fix'):
            fix(choice, text, window)
        else:
            run(choice, text, window)
    signal.alarm(0)

def serve():
    """画面の部品を読み込んだまま待つ。ショートカット（trigger.py）がつなぎに来たら、一覧を出す"""
    os.environ['QT_QPA_PLATFORM'] = 'xcb'  # フォーカスを取らない窓は X11 で作る
    app = QApplication(sys.argv)
    app.setQuitOnLastWindowClosed(False)
    Menu().deleteLater()  # 字の読み込みなどを先に済ませる
    try:
        os.unlink(SOCKET)
    except FileNotFoundError:
        pass
    server = socket.socket(socket.AF_UNIX)
    server.bind(SOCKET)
    server.listen()
    busy = [False]

    def ask():  # trigger.py から（KDE の一覧などで起動した時）
        server.accept()[0].close()
        run_menu()

    def run_menu():
        if busy[0]:
            return
        busy[0] = True
        try:
            open_menu(app)
        except Exception as e:
            signal.alarm(0)
            say(f'失敗しました（{type(e).__name__}）')
        busy[0] = False

    popup = [None]  # 自動で出している一覧
    quiet = [time.time() + 1.5]  # これより前の選択の知らせは無視する（起動の時・自分が貼った直後）
    down = set()  # 押しているマウスのボタン

    def hide():
        if popup[0]:
            popup[0].picked = None
            popup[0].close()
            popup[0] = None
        gone.stop()

    def chosen(menu):
        popup[0] = None
        gone.stop()
        if not menu.choice or busy[0]:
            return
        busy[0] = True
        try:
            text = selection()
            app.processEvents()
            act(menu.choice, text)
        except Exception as e:
            signal.alarm(0)
            say(f'失敗しました（{type(e).__name__}）')
        busy[0] = False
        quiet[0] = time.time() + 1.5

    def appear():  # 選び終わったら出す
        if busy[0] or time.time() < quiet[0]:
            return
        if down:
            return later.start(300)
        try:
            text = selection()
        except Exception:
            return
        if not text.strip():
            return hide()
        hide()
        popup[0] = Menu()
        popup[0].picked = chosen
        popup[0].show()
        log(f'選択で出した（右端 {popup[0].x()},{popup[0].y()}）')
        gone.start(8000)

    def fade():
        if popup[0] and popup[0].underMouse():
            return gone.start(3000)
        hide()

    later, gone = QTimer(singleShot=True), QTimer(singleShot=True)
    later.timeout.connect(appear)
    gone.timeout.connect(fade)
    selected = QProcess()  # 選んだ文が変わるたびに1行出る
    selected.readyReadStandardOutput.connect(lambda: (selected.readAllStandardOutput(), time.time() >= quiet[0] and later.start(500)))
    selected.finished.connect(lambda *_: sys.exit(1))  # 起こし直す
    selected.start('wl-paste', ['-p', '--watch', 'sh', '-c', 'cat >/dev/null; echo'])

    def clicked(d):
        try:
            events = list(d.read())
        except BlockingIOError:
            return
        except OSError:
            sys.exit(1)
        for e in events:
            if e.type != ecodes.EV_KEY or e.code not in (ecodes.BTN_LEFT, ecodes.BTN_RIGHT):
                continue
            if e.value:
                down.add(e.code)
                if popup[0] and not popup[0].underMouse():
                    hide()
            else:
                down.discard(e.code)

    watcher = QSocketNotifier(server.fileno(), QSocketNotifier.Type.Read)
    watcher.activated.connect(lambda *_: ask())
    # Ctrl+Alt+. は KDE を通さず、ここで直接受ける（起動の待ちが無い）。KDE の割り当ては、キーがアプリに届かないようにするだけ
    keyboards, listeners = keyboards_now(), []
    ctrl, alt = {ecodes.KEY_LEFTCTRL, ecodes.KEY_RIGHTCTRL}, {ecodes.KEY_LEFTALT, ecodes.KEY_RIGHTALT}

    def heard(d):
        try:
            events = list(d.read())
        except BlockingIOError:
            return
        except OSError:  # キーボードが抜かれた。起こし直して、つなぎ直す
            sys.exit(1)
        if busy[0]:
            return
        for e in events:
            if e.type != ecodes.EV_KEY or e.value != 1:
                continue
            held = set(d.active_keys())
            if e.code == ecodes.KEY_DOT and held & ctrl and held & alt:
                hide()
                run_menu()
                quiet[0] = time.time() + 1.5
                return
            if e.code not in QUIET_KEYS and not held & ctrl:  # 打ち始めたら、しまう
                hide()

    for d in keyboards:
        n = QSocketNotifier(d.fd, QSocketNotifier.Type.Read)
        n.activated.connect(lambda *_, d=d: heard(d))
        listeners.append(n)
    for path in evdev.list_devices():
        d = evdev.InputDevice(path)
        if ecodes.BTN_LEFT in d.capabilities().get(ecodes.EV_KEY, []) and 'ydotool' not in d.name:
            n = QSocketNotifier(d.fd, QSocketNotifier.Type.Read)
            n.activated.connect(lambda *_, d=d: clicked(d))
            listeners.append(n)
    app.exec()

if __name__ == '__main__':
    if '--serve' in sys.argv:  # 常駐（systemd が起動する）
        serve()
    else:  # ショートカットから直接呼ばれた（KDE が前の指定を覚えている時）。待っている方につなぐだけ
        os.execv('/usr/bin/python3', ['python3', '-S', os.path.join(HERE, 'trigger.py')])
