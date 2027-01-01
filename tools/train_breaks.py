#!/usr/bin/env python3
"""段落の切れ目らしさを当てる小さいモデル(文字の並びのロジスティック回帰)を作る。
使い方: train_breaks.py 手本.jsonl 出力.bin
特徴の作り方は、Java の Breaks.java と同じでなければならない。"""
import json, re, sys
import numpy as np
from scipy.sparse import csr_matrix
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import roc_auc_score

BITS = 18
RUN = re.compile(r"[一-龠々]+|[ァ-ヶー]{2,}|[A-Za-z]{2,}")

def fnv(s):
    h = 0x811c9dc5
    for b in s.encode():
        h = ((h ^ b) * 0x01000193) & 0xffffffff
    return h & ((1 << BITS) - 1)

def features(sents, i):
    """i 文目の前が切れ目かを判断する材料。"""
    prev, nxt = sents[i - 1].rstrip("。？！?!」』） "), sents[i]
    out = [f"n{k}={nxt[:k]}" for k in range(1, 7)]
    out += [f"p{k}={prev[-k:]}" for k in range(1, 6)]
    out += [f"nb={nxt[j:j+2]}" for j in range(min(len(nxt), 16) - 1)]
    out.append("end=" + sents[i - 1][-1:])
    a, b = set(RUN.findall("".join(sents[max(0, i - 2):i]))), set(RUN.findall("".join(sents[i:i + 2])))
    out.append(f"ov={min(len(a & b), 3)}")
    out.append(f"lp={min(len(sents[i-1]) // 15, 6)}")
    out.append(f"ln={min(len(nxt) // 15, 6)}")
    return {fnv(f) for f in out}

def main():
    X_idx, ptr, y, docs = [], [0], [], []
    with open(sys.argv[1]) as f:
        for d, line in enumerate(f):
            run = json.loads(line)
            sents, starts = [], set()
            for para in run:
                starts.add(len(sents))
                sents += para
            for i in range(1, len(sents)):
                X_idx.extend(features(sents, i))
                ptr.append(len(X_idx))
                y.append(i in starts)
                docs.append(d)
    X = csr_matrix((np.ones(len(X_idx), np.float32), X_idx, ptr), shape=(len(y), 1 << BITS))
    y, docs = np.array(y), np.array(docs)
    test = docs % 10 == 0
    m = LogisticRegression(C=0.15, max_iter=200).fit(X[~test], y[~test])
    p = m.predict_proba(X[test])[:, 1]
    print(f"手本 {len(y)} 切れ目の割合 {y.mean():.2f}  当たり具合(AUC) {roc_auc_score(y[test], p):.3f}")
    for q in (0.9, 0.8, 0.65):
        t = np.quantile(p, q)
        print(f"  上位{(1-q):.0%}を切ると、本当に切れ目だった割合 {y[test][p >= t].mean():.2f}  境目の点 {t:.3f}")
    np.concatenate([[m.intercept_[0]], m.coef_[0]]).astype("<f4").tofile(sys.argv[2])

if __name__ == "__main__":
    main()
