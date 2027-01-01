#!/usr/bin/env python3
"""yuriiredraft の PC 版の中身。標準入力の文を整えて標準出力へ返す。
使い方: redraft.py モデルの場所 1|2|3|4  (1=句読点だけ 2=長 3=中 4=短)
段落の分け方はアプリの Breaks.java、特徴の作り方は tools/train_breaks.py と同じにする。"""
import math, os, re, sys, unicodedata
from array import array

MARKS = '。、！？!?…,.，．'
JA = re.compile('[ぁ-んァ-ヶ一-龠]')
SKIP = re.compile(r'^[ \t　]*(\[|!\[|https?:|[|<>`・■□●○◆◇※①-⑳]|\d+[.)．、] ?|[-*+#] )|https?://|\]\(')
CUT = {'2': 220, '3': 110, '4': 55}  # 段落の目安の字数（長・中・短）
TURN = re.compile('(ところで|それはそうと|それはそれとして|話は?変わ|結論)')

def prose(l):
    return bool(JA.search(l)) and not SKIP.search(l)

CONT = re.compile('([てでがをにはともへやのしばず、]|から|ので|けど|のに|たら|なら|って)$')
NOUN = re.compile('(こと|もの|かも)$')
NEXT = re.compile('^(けど|だけど|ので|のに|って|んだ|んで|です|ます)')

def continues(last, nxt):
    if last[-1] in '。？！':
        return False
    if last[-1] == '、' or NEXT.match(nxt):
        return True
    return len(last) >= 6 and bool(CONT.search(last)) and not NOUN.search(last)

def join_lines(s):
    """すでにある改行は残し、文の途中で切れた所だけつなぐ"""
    out = []
    for l in s.split('\n'):
        if out and l.strip() and prose(l):
            i = len(out) - 1
            while i >= 0 and not out[i].strip():
                i -= 1
            if i >= 0 and prose(out[i]) and continues(out[i].strip(), l.strip()):
                out[i:] = [out[i].rstrip() + l.strip()]
                continue
        out.append(l)
    return '\n'.join(out)

def alone(text):
    t = text.strip()
    body = re.sub('[。．]+$', '', t)
    if '\n' in body or not prose(body) or re.search('[。、！？!?]', body):
        return None
    greet = ('おはようございます', 'ありがとうございます', 'ありがとうございました', 'おやすみなさい', 'お疲れ様でした', 'お疲れさまでした',
             'よろしくお願いします', 'よろしくお願いいたします', 'お疲れ様', 'お疲れさま', 'お疲れ様です', 'お疲れさまです', 'お願いします', 'よろしくです', '了解です', '了解しました')
    word = re.fullmatch('[ァ-ヶー一-龠々A-Za-z0-9Ａ-Ｚａ-ｚ０-９]{1,10}|[ぁ-んー〜～]{1,6}', body)
    return text.replace(t, body) if word or body in greet else None

def full_width(s):
    return re.sub(r'(?<=[^\s?])\?+(?=$|\s|[ぁ-んァ-ヶ一-龠」』）])', lambda m: '？' * len(m.group()), s)

def restore(text, tokenizer, session):
    import numpy as np
    start = len(text) - len(text.lstrip())
    body, ends, at, norm = text.strip(), [], start, ''
    for c in re.findall(r'[\s\S][ﾞﾟ]*', body):
        at += len(c)
        n = ' ' if c.isspace() else unicodedata.normalize('NFKC', c)
        norm += n
        ends += [at] * len(n)
    if not norm:
        return text
    enc = tokenizer.encode(norm)
    ids = np.array([enc.ids], dtype=np.int64)
    logits = session.run(['logits'], {'input_ids': ids, 'attention_mask': np.ones_like(ids)})[0][0]
    mark = {}
    for l, (a, b) in zip(logits, enc.offsets):
        if b <= a:
            continue
        p = np.exp(l - l.max())
        top = 0  # ！は使わない。、は確かな時だけ
        for k in (1, 2, 3):
            if not (k == 1 and p[1] / p.sum() < 0.5) and l[k] > l[top]:
                top = k
        if top:
            mark[ends[b - 1]] = ['', '、', '。', '。'][top]
    out = ''
    for i, c in enumerate(text):
        out += c
        m = mark.get(i + 1)
        if m and c not in MARKS and not (i + 1 < len(text) and text[i + 1] in MARKS):
            out += m
    return out

# ---- 段落 ----
def fnv(s):
    h = 0x811c9dc5
    for b in s.encode():
        h = ((h ^ b) * 0x01000193) & 0xffffffff
    return h & ((1 << 18) - 1)

def score(w, sents, i):
    before, nxt = sents[i - 1], sents[i]
    prev = before.rstrip('。？！?!」』） ')
    f = [f'n{k}={nxt[:k]}' for k in range(1, 7)] + [f'p{k}={prev[-k:]}' for k in range(1, 6)]
    f += [f'nb={nxt[j:j+2]}' for j in range(min(len(nxt), 16) - 1)]
    run = re.compile(r'[一-龠々]+|[ァ-ヶー]{2,}|[A-Za-z]{2,}')
    a, b = set(run.findall(''.join(sents[max(0, i - 2):i]))), set(run.findall(''.join(sents[i:i + 2])))
    f += ['end=' + before[-1:], f'ov={min(len(a & b), 3)}', f'lp={min(len(before) // 15, 6)}', f'ln={min(len(nxt) // 15, 6)}']
    return 1 / (1 + math.exp(-(w[0] + sum(w[1 + j] for j in {fnv(x) for x in f}))))

def paragraphs(line, w, target):
    """目安の字数の近くで、意味の切れ目らしい所を選ぶ。目安より長い・半分より短い段落ほど損、点の高い所で切るほど得"""
    s = re.findall(r'[^。？！]*[。？！]+[」』）]*|[^。？！]+$', line)
    n = len(s)
    if n < 2:
        return line
    p = [0] + [1 if TURN.match(s[i]) else score(w, s, i) for i in range(1, n)]
    best, back = [0.0] + [None] * n, [0] * (n + 1)
    for j in range(1, n + 1):
        size = 0
        for i in range(j - 1, -1, -1):
            size += len(s[i])
            over, under = max(0, size - target) / target, max(0, target / 2 - size) / (target / 2)
            cost = best[i] + 2 * over * over + under * under + (0.5 - p[i] if i else 0)
            if best[j] is None or cost < best[j]:
                best[j], back[j] = cost, i
    cuts, j = set(), n
    while j:
        j = back[j]
        cuts.add(j)
    return ''.join(('\n\n' if i and i in cuts else '') + t for i, t in enumerate(s))

def unbreak(text):
    """前に入れた空行を外す（別の長さを選び直せるように）。文の終わりで切れた所だけ"""
    return re.sub(r'([。？！][」』）]*)\n[ \t]*\n(?=[ \t]*[ぁ-んァ-ヶ一-龠])', r'\1', text)

def redraft(text, models, mode):
    one = alone(text)
    if one is not None:
        return one
    if mode in CUT:
        text = join_lines(unbreak(text))
    import onnxruntime as ort
    from tokenizers import Tokenizer
    tokenizer = Tokenizer.from_file(os.path.join(models, 'tokenizer.json'))
    session = ort.InferenceSession(os.path.join(models, 'model.onnx'), providers=['CPUExecutionProvider'])
    lines = text.split('\n')
    for i, l in enumerate(lines):
        if prose(l):
            lines[i] = full_width(''.join(restore(l[j:j + 400], tokenizer, session) for j in range(0, len(l), 400)))
    if mode in CUT:
        w = array('f')
        with open(os.path.join(os.path.dirname(os.path.realpath(__file__)), 'breaks.bin'), 'rb') as f:
            w.frombytes(f.read())
        lines = [paragraphs(l, w, CUT[mode]) if prose(l) else l for l in lines]
    return '\n'.join(lines)

if __name__ == '__main__':
    sys.stdout.buffer.write(redraft(sys.stdin.buffer.read().decode('utf-8'), sys.argv[1], sys.argv[2]).encode('utf-8'))
