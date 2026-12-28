# 句読点

**はじめての方へ：[画面つきの手順（Whisperian の設定から、このアプリを入れて使うまで）](https://yurii7812.github.io/homepage/#/ja/punct-ja/guide.md)**

APK は[リリースのページ](https://github.com/Yurii7812/punct-ja/releases/latest)からダウンロードできます。

Android の音声入力の文に、端末の中だけで「、。？」と改行・空行を足すアプリ。通信しない（INTERNET 権限なし）。元の文は書き換えない（日本語の直後の半角 ? は ？ にする）。

- 「ユーザー補助」で「句読点の自動追加」をオンにすると、入力欄に入った文章に足す
- 通知バーの「整える」ボタン（またはアプリの画面）で、「オフ」「句読点」「句読点・改行」を選ぶ（通知バーは押すと一覧が出る）。音声入力の文と、まとまって貼った文が対象
- 文章を選んで、メニューの「句読点」でも使える

Android 12 以上・arm64。

## ビルド

    sh fetch.sh
    sh build.sh   # out/punctja.apk。Android SDK（build-tools 34）と JDK が ~/Android にある前提

## 借りているもの

- モデル: [oboroge0/hayamimi-punct-ja-4class](https://huggingface.co/oboroge0/hayamimi-punct-ja-4class)（MIT）。学習データ FineWeb-2（ODC-By 1.0）
- [ONNX Runtime](https://github.com/microsoft/onnxruntime)（MIT）
