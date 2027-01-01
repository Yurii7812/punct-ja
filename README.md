# 句読点

**はじめての方へ：[画面つきの手順（Whisperian の設定から、このアプリを入れて使うまで）](https://yurii7812.github.io/homepage/#/ja/punct-ja/guide.md)**

APK は[リリースのページ](https://github.com/Yurii7812/yuriiredraft/releases/latest)からダウンロードできます。

Android の音声入力の文に、端末の中だけで「、。？」と改行・空行を足すアプリ。通信しない（INTERNET 権限なし）。元の文は書き換えない（日本語の直後の半角 ? は ？ にする）。

- 「ユーザー補助」で「句読点の自動追加」をオンにすると、入力欄に入った文章に足す
- 通知バーの「yuriiredraft」ボタン（またはアプリの画面）で、「オフ」「句読点」「句読点・改行」を選ぶ（通知バーは押すと一覧が出る）。音声入力の文と、まとまって貼った文が対象
- 文章を選んで、メニューの「yuriiredraft」でも使える

Android 12 以上・arm64。

## ビルド

    sh fetch.sh
    sh build.sh   # out/punctja.apk。Android SDK（build-tools 34）と JDK が ~/Android にある前提

## 借りているもの

- モデル: [oboroge0/hayamimi-punct-ja-4class](https://huggingface.co/oboroge0/hayamimi-punct-ja-4class)（MIT）。学習データ FineWeb-2（ODC-By 1.0）
- [ONNX Runtime](https://github.com/microsoft/onnxruntime)（MIT）

## 修正（よく間違う言葉を直す）

- 文の1か所を打ち直して、直したい範囲を選び「修正」を押す。範囲の中の残りも直り、「この並びは、こう書く」と登録される。次の音声入力からは自動で直る
- 元の言葉に打ち直して「修正」を押すと、登録は消える
- 長押し（PC は右クリック）で、今回だけ・一覧（消せる）
- 長い並びが先。文末の「！」などを足す登録は、文の終わりにだけ当たる
- 比べる「前の形」は、音声入力で入った文。APK は、入力欄の打ち直す前の中身も見る。PC は、ほかのアプリの中の打ち直しが見えないので、音声入力の文だけ
- 打ち直しと比べる文は、APK はメモリの中だけ、PC は `~/.local/state/yuriiredraft-voice.json`（直近20件）に控える

## PC

文章を選ぶと、画面の右端に「適用・改行・翻訳・修正」が出る（ドラッグで動かせる）。Ctrl+Alt+. を押すと、数字 1〜4 で選べる。Shift+数字か右クリックで選び直し。`sh pc/install.sh` で入れる。

## 翻訳（選んで「翻訳」）

選んだ文は訳に置き換える。置き換えられない時は、クリップボードにコピーする。

端末の中だけで訳す。日→英は FuguMT（staka/fugumt-ja-en、CC BY-SA 4.0）、ロシア語は英語にしてから opus-mt-en-ru（Helsinki-NLP、Apache 2.0）。
モデルは git に入れない。`tools/mt.sh` で `assets/mt/` に置いてから `sh build.sh`。

## 登録の同期

スマホを PC に USB でつなぐ（USB デバッグをオン）と、「修正」で登録した言葉が両方で同じになります。言葉ごとに、後で変えた方が勝ち、消した言葉はもう片方からも消えます。送るのは登録だけで、アプリは通信の権限を持ちません。PC 版を `sh pc/install.sh` で入れると動きます。
