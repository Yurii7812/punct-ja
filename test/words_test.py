import os, sys
here = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(here, '..', 'pc'))
import words

def rules(s): return dict(p.split('=') for p in s.split('|') if p)
def show(pairs): return '|'.join(f'{f}={t}' for f, t in pairs)

bad = total = 0
for line in open(os.path.join(here, 'words.tsv'), encoding='utf-8'):
    op, a, b, want = line.rstrip('\n').split('\t')
    if op == 'apply':
        got = words.apply(b, rules(a))[0]
    elif op == 'learn':
        got = show(words.learn(a, [b]))
    elif op == 'merge':  # a・b は「元=先@時刻」。先が空なら消した
        def side(s):
            r, at = {}, {}
            for p in s.split('|'):
                if p:
                    f, v = p.split('=')
                    v, when = v.split('@')
                    if v: r[f] = v
                    if int(when): at[f] = int(when)
            return r, at
        got = show(words.merge(*side(a), *side(b))[0].items())
    elif op == 'register':
        r = rules(a)
        for f, t in rules(b).items():
            words.register(r, f, t)
        got = show(r.items())
    else:
        r = rules(a)
        words.update(r, list(rules(b).items()))
        got = show(r.items())
    total += 1
    if got != want:
        bad += 1
        print(op, a, b, '欲しい', want, '出た', got)
print(f'python: {total} 件中 {bad} 件違う')
sys.exit(1 if bad else 0)
