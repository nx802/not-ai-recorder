# ZenchordRecorder

Zenchord Buds（BLE で通話音声を送るイヤホン）から録音データを受け取り、Android 端末の中だけに保存する Android アプリ。
相手の声と自分の声を左右のチャンネルに分けたステレオで保存する。文字起こし・クラウド送信は行わない。

開発中。仕様は `docs/` に置く。

## セットアップ

- JDK 21
- Android SDK: `platforms;android-37.0`・`build-tools;37.0.0`
- ffmpeg（テストで保存したファイルを復号して確かめる）

SDK の場所は git 管理外の `local.properties` に書く。

```
sdk.dir=/path/to/android-sdk
```

署名の鍵は環境変数で渡す（[docs/design.md](docs/design.md)「署名とビルド」）。無ければ既定の debug 鍵で署名する。

## ビルド

```
./gradlew :app:assembleDebug
```

APK は `app/build/outputs/apk/debug/app-debug.apk` に出る。

## テスト

```
./gradlew test
```

core の単体テストと、release のマージ後のマニフェストの権限のテストが動く。

開発用ビルドの見本の画面（[docs/design.md](docs/design.md)「見本の画面」）は `tools/capture-demo-screens.sh <adb の接続先> <保存先のフォルダ>` で全部を撮れる。

## docs

- [docs/requirements.md](docs/requirements.md) 要件と受け入れ条件
- [docs/protocol.md](docs/protocol.md) BLE の手順と音声ストリームの形式
- [docs/design.md](docs/design.md) 構成・保存形式・状態遷移・診断ログ・署名
