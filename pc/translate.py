#!/usr/bin/env python3
"""日本語を英語・ロシア語にする。端末の中だけで動く。標準入力の文を訳して標準出力へ返す。
使い方: translate.py モデルの場所 en|ru
英語は FuguMT（staka/fugumt-ja-en、CC BY-SA 4.0）、ロシア語は NLLB-200 1.3B（Meta、CC BY-NC 4.0・非商用）。"""
import os, re, sys
import ctranslate2, sentencepiece

def translate(text, models, lang):
    d = os.path.join(models, 'ja-' + lang)
    load = lambda name: sentencepiece.SentencePieceProcessor(model_file=os.path.join(d, name))
    model = ctranslate2.Translator(d, compute_type='int8', intra_threads=min(8, os.cpu_count() or 4))
    if lang == 'en':
        source, target, head, prefix = load('source.spm'), load('target.spm'), [], None
    else:
        source = target = load('sentencepiece.bpe.model')
        head, prefix = ['jpn_Jpan'], ['rus_Cyrl']
    # 改行は残し、1文ずつ訳す（まとめて渡すと、後ろの文が落ちることがある）
    lines = [re.findall(r'[^。！？!?]*[。！？!?]+[」』）]*|[^。！？!?]+$', l.strip()) for l in text.split('\n')]
    sentences = [s for l in lines for s in l if s.strip()]
    if not sentences:
        return text
    batch = [head + source.encode(s, out_type=str) + ['</s>'] for s in sentences]
    got = model.translate_batch(batch, target_prefix=[prefix] * len(batch) if prefix else None,
                                beam_size=4, max_decoding_length=400)
    out = iter(target.decode([t for t in r.hypotheses[0] if t not in ('</s>', 'rus_Cyrl')]) for r in got)
    return '\n'.join(' '.join(next(out) for s in l if s.strip()) for l in lines)

if __name__ == '__main__':
    sys.stdout.buffer.write(translate(sys.stdin.buffer.read().decode('utf-8'), sys.argv[1], sys.argv[2]).encode('utf-8'))
