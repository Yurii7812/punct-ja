#!/usr/bin/env python3
"""FineWeb-2 の日本語から、段落の切れ目の手本を集める(1行 = 段落の配列)。使い方: fetch_breaks.py 出力.jsonl 件数"""
import json, re, sys, time, random, urllib.request
from concurrent.futures import ThreadPoolExecutor

URL = ("https://datasets-server.huggingface.co/rows?dataset=HuggingFaceFW%2Ffineweb-2"
       "&config=jpn_Jpan&split=train&offset={}&length=100")
CASUAL = re.compile(r"(思う|思った|思います|かな[。\n]|だけど|んだ|ですね|でした|した。|よね)")

def blocks(text):
    """文章らしい続きを、段落(文のリスト)の並びにして返す。"""
    run = []
    for line in text.split("\n"):
        line = line.strip()
        if not line:
            continue
        sents = [s.strip() for s in re.findall(r"[^。？！]*[。？！]+[」』）]*", line)]
        prose = sents and "".join(sents) == line.replace("。 ", "。") and len(line) / len(sents) < 120
        if prose:
            run.append(sents)
        else:
            if run: yield run
            run = []
    if run: yield run

def usable(run):
    n = sum(map(len, run))
    # 1文ごとに改行する書き方は手本にしない
    return len(run) >= 3 and n >= 8 and 2.0 <= n / len(run) <= 7

def page(offset):
    for wait in (0, 5, 15, 40, 90):
        time.sleep(wait)
        try:
            with urllib.request.urlopen(urllib.request.Request(URL.format(offset), headers={"User-Agent": "dataset-client"}), timeout=60) as r:
                return [x["row"]["text"] for x in json.load(r)["rows"]]
        except Exception as e:
            err = e
    print("失敗", offset, err, file=sys.stderr)
    return []

def main():
    out, want = sys.argv[1], int(sys.argv[2])
    random.seed(1)
    offsets = random.sample(range(0, 3_000_000, 100), 6000)
    got = asked = 0
    start = time.time()
    with open(out, "w") as f, ThreadPoolExecutor(3) as pool:
        for i in range(0, len(offsets), 30):
            for texts in pool.map(page, offsets[i:i + 30]):
                for t in texts:
                    if not CASUAL.search(t): continue
                    for run in blocks(t):
                        if usable(run):
                            f.write(json.dumps(run, ensure_ascii=False) + "\n")
                            got += sum(map(len, run))
            f.flush()
            asked += 30
            print(f"{asked}ページ {got}文 {time.time()-start:.0f}秒", flush=True)
            if got >= want or time.time() - start > 1500: break

main()
