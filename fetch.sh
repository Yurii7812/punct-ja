#!/bin/sh
# ビルドに要る大きいファイルを取ってくる（モデル約37MB、ONNX Runtime 約28MB）。リポジトリには入れていない
set -eu
cd "$(dirname "$0")"; mkdir -p assets lib dl
base=https://huggingface.co/oboroge0/hayamimi-punct-ja-4class/resolve/main
curl -fL "$base/quantized_ort/punct_4class.int8.onnx" -o assets/model.onnx
curl -fL "$base/hf/tokenizer.json" -o dl/tokenizer.json
curl -fL https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.22.0/onnxruntime-android-1.22.0.aar -o lib/ort-android.aar
python3 -I -c 'import json
t = json.load(open("dl/tokenizer.json", encoding="utf-8"))
open("assets/vocab.tsv", "w", encoding="utf-8", newline="").write("".join(f"{w}\t{s}\n" for w, s in t["model"]["vocab"]))'
sha256sum -c <<'S'
8295f79d0e6c9b2ea8dd2276813a6e5fe121799aaf9a80def45456f28be41461  assets/model.onnx
5f4df73aae37f9e330d028fc48f3a3574189d9699b043fca8859c610b3e107ed  assets/vocab.tsv
04a4617a9c797cf49225595e45b5546081cb34c86ac817581141577d3b7dbfe2  lib/ort-android.aar
S
