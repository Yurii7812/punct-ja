#!/usr/bin/python3
"""登録した「この並びは、こう書く」と、打ち直しから並びを見つける所。Words.java と同じ動き。
words.py voice : 標準入力の音声入力の文に、登録を当てて出し、元の文として控える"""
import json, os, re, sys, time

RULES = os.path.expanduser('~/.config/yuriiredraft/words.json')
AT = os.path.expanduser('~/.config/yuriiredraft/words-at.json')  # 登録を変えた（消した）時刻
VOICE = os.path.expanduser('~/.local/state/yuriiredraft-voice.json')  # 直近の音声入力の文（この PC の中だけ）
STRONG = '！!？?♪〜～…'          # 文末に足す登録ができる記号
ENDS = '。．.\n' + STRONG
PLAIN = '。、．，,. \t\r\n　'     # 句読点と空白だけの違いは、覚えない
KEEP = 20                          # 控える音声入力の数

def apply(text, rules):
    """(直した文, 直した数)。長い並びが先。文末の記号を足す登録は、文の終わりだけ"""
    froms = sorted((f for f in rules if f), key=len, reverse=True)
    out, n, i = [], 0, 0
    while i < len(text):
        for f in froms:
            if not text.startswith(f, i):
                continue
            t = rules[f]
            if t != f and t.startswith(f) and text.startswith(t, i):  # もうその形
                out.append(t)
                i += len(t)
                break
            end = i + len(f)
            nxt = text[end:end + 1]
            if t.startswith(f) and len(t) > len(f) and all(c in STRONG for c in t[len(f):]):
                if nxt and nxt not in ENDS:
                    continue
                if nxt and nxt in STRONG:
                    out.append(f)
                    i = end
                    break
                if nxt in ('。', '．'):
                    end += 1
                out.append(t)
                n += 1
                i = end
                break
            out.append(t)
            n += t != f
            i = end
            break
        else:
            out.append(text[i])
            i += 1
    return ''.join(out), n

def kind(c):
    if '一' <= c <= '鿿' or c == '々':
        return 'k'
    if 'ァ' <= c <= 'ヶ' or c == 'ー':
        return 'a'
    if c.isascii() and c.isalnum() or '０' <= c <= 'ｚ' and c.isalnum():
        return 'l'
    return None

def align(s, o):
    """s を o のどこかに当てる。(違いの数, [(o の始め, 終わり, s の始め, 終わり)])"""
    m, n = len(s), len(o)
    d = [[0] * (n + 1)]
    for i in range(1, m + 1):
        row, up, c = [i], d[i - 1], s[i - 1]
        for j in range(1, n + 1):
            row.append(min(up[j - 1] + (c != o[j - 1]), up[j] + 1, row[j - 1] + 1))
        d.append(row)
    j = max(range(n + 1), key=lambda k: (-d[m][k], k))
    cost, i, hunks, open_ = d[m][j], m, [], None
    while i > 0:
        if j > 0 and d[i][j] == d[i - 1][j - 1] + (s[i - 1] != o[j - 1]):
            same = s[i - 1] == o[j - 1]
            ni, nj = i - 1, j - 1
        elif d[i][j] == d[i - 1][j] + 1:
            same, ni, nj = False, i - 1, j
        else:
            same, ni, nj = False, i, j - 1
        if same:
            if open_:
                hunks.append(open_)
                open_ = None
        elif open_:
            open_ = (nj, open_[1], ni, open_[3])
        else:
            open_ = (nj, j, ni, i)
        i, j = ni, nj
    if open_:
        hunks.append(open_)
    return cost, hunks[::-1]

def squeeze(text):
    """空白を詰める。英数字の間の空白は、単語の区切りなので1つ残す"""
    return re.sub(r'(?<=[A-Za-z0-9]) (?=[A-Za-z0-9])|( )', lambda m: '' if m[1] else ' ', ' '.join(text.split()))

def learn(selected, originals):
    """打ち直した文と、音声入力で入った文（新しい順）を比べて、[(元の並び, 直した並び)]"""
    s = squeeze(selected)[:1500]
    if len(s) < 2:
        return []
    best = None
    for original in originals:
        o = squeeze(original)[:3000]
        cost, hunks = align(s, o)
        if len(s) - cost >= 4 and cost <= max(2, len(s) * 35 // 100) and (best is None or cost < best[0]):
            best = (cost, hunks, o)
        if best and best[0] == 0:
            break
    if not best:
        return []
    _, hunks, o = best
    for i in range(len(hunks) - 1, 0, -1):  # 英単語の中の違いは、分けずに1つにまとめる
        (a0, a1, b0, b1), (c0, c1, d0, d1) = hunks[i - 1], hunks[i]
        if all(kind(c) == 'l' for c in o[a1:c0]):
            hunks[i - 1:i + 1] = [(a0, c1, b0, d1)]
    pairs = []
    for a0, a1, b0, b1 in hunks:
        old, new = o[a0:a1], s[b0:b1]
        if all(c in PLAIN + STRONG for c in old + new):
            if not any(c in STRONG for c in old + new):
                continue
            start = a0
            while start > 0 and o[start - 1] not in ENDS + '、' and a0 - start < 30:
                start -= 1
            phrase = o[start:a0]
            if len(phrase) >= 2:
                pairs.append((phrase, phrase + new))
            continue
        if not new.strip(PLAIN) or any(c in ENDS + '、' for c in old + new):
            continue
        left = {kind(c) for c in old[:1] + new[:1]} - {None}
        while a0 > 0 and b0 > 0 and o[a0 - 1] == s[b0 - 1] and kind(o[a0 - 1]) in left:
            a0, b0 = a0 - 1, b0 - 1
        right = {kind(c) for c in old[-1:] + new[-1:]} - {None}
        while a1 < len(o) and b1 < len(s) and o[a1] == s[b1] and kind(o[a1]) in right:
            a1, b1 = a1 + 1, b1 + 1
        pair = (o[a0:a1], s[b0:b1])
        if 2 <= len(pair[0]) <= 20 and len(pair[1]) <= 20 and pair not in pairs:
            pairs.append(pair)
    return pairs if len(pairs) <= 5 else []

def update(rules, pairs):
    """打ち直しから覚える。元に戻した時は、その登録を消す。rules を書き換える"""
    for f, t in pairs:
        if t.startswith(f) and t[len(f):] in ('', '。'):  # 文末の記号をやめた
            rules.pop(f, None)
            continue
        made = [k for k, v in rules.items() if v == f and k != f]
        if not made:
            rules[f] = t
        for k in made:
            if k == t:
                del rules[k]
            else:
                rules[k] = t

def read(path, empty):
    try:
        with open(path, encoding='utf-8') as f:
            return json.load(f)
    except (OSError, ValueError):
        return empty

def write(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(os.open(path + '.new', os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), 'w', encoding='utf-8') as f:
        json.dump(data, f, ensure_ascii=False, indent=1)
    os.replace(path + '.new', path)

def save(rules):
    """登録を保存する。変えた（消した）言葉の時刻も残す"""
    old, at, now = read(RULES, {}), read(AT, {}), int(time.time() * 1000)
    for k in set(old) | set(rules):
        if old.get(k) != rules.get(k):
            at[k] = now
    write(AT, at)
    write(RULES, rules)

def merge(a, a_at, b, b_at):
    """二つの登録を合わせる。言葉ごとに、時刻が新しい方。同じなら a、ある方。(登録, 時刻)"""
    rules, at = {}, {}
    for k in dict.fromkeys([*a, *b, *a_at, *b_at]):
        ta, tb = a_at.get(k, 0), b_at.get(k, 0)
        v = a.get(k) if ta > tb else b.get(k) if tb > ta else a[k] if k in a else b.get(k)
        if v is not None:
            rules[k] = v
        if max(ta, tb):
            at[k] = max(ta, tb)
    return rules, at

if __name__ == '__main__':
    if sys.argv[1:] == ['voice']:
        text = sys.stdin.buffer.read().decode('utf-8', 'replace')
        text = apply(text, read(RULES, {}))[0]
        write(VOICE, ([text] + read(VOICE, []))[:KEEP])
        sys.stdout.write(text)
