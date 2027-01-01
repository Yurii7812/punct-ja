#!/bin/sh
# 翻訳モデルを assets/mt/ に置く。引数は、ONNX にした日→英（FuguMT）と英→露（Xenova/opus-mt-en-ru）の場所
#   日→英: optimum-cli export onnx --model staka/fugumt-ja-en --task text2text-generation-with-past のあと int8 に量子化
set -eu
cd "$(dirname "$0")/.."
for pair in "ja-en:$1" "en-ru:$2"; do
    d=assets/mt/${pair%%:*}; s=${pair#*:}; mkdir -p "$d"
    cp "$s/encoder_model_quantized.onnx" "$d/encoder.onnx"
    cp "$s/decoder_model_merged_quantized.onnx" "$d/decoder.onnx"
    cp "$s/source.spm" "$d/"
    python3 -I -c 'import json,sys; v=json.load(open(sys.argv[1],encoding="utf-8")); t=sorted(v,key=v.get); assert [v[x] for x in t]==list(range(len(t))) and not any("\n" in x or "\r" in x for x in t); open(sys.argv[2],"w",encoding="utf-8").write("".join(x+"\n" for x in t))' "$s/vocab.json" "$d/vocab.tsv"
done
