# Not-AI Recorder

Zenchord Buds で「クラウドに流さずスマホの中だけに」「ワンステップで」録音する Android アプリです。
公式アプリと同じく、PCなど別のデバイスから流れてくる音声も自分の声も録音できます。ただし、データはスマホの外へ送りません。
すぐに録音を開始できて、クラウドへ送られない、いわばAI機能を抜いたアプリです。

<p>
  <img src="docs/images/ready.png" width="240" alt="接続済みの画面">
  <img src="docs/images/recording.png" width="240" alt="録音中の画面">
  <img src="docs/images/saved.png" width="240" alt="保存済みの画面">
</p>

## 作った動機

**AI機能なしのAIイヤホンがほしくなった**
Zenchord／Nottaアプリは、パソコンの音声もスマホで録音やリアルタイム文字起こし／翻訳できるすばらしい製品ですが、
AI機能のために録音がクラウドへ送られる設計なので、機密性の高い会話では使いにくいです。
また、リアルタイム文字起こし（これはこれで素晴らしい機能）のために、録音を始める前に言語などの設定項目が多く、急に始まった会話に対応しにくい弱点もあります。
そこで、すぐに録音を開始できて、クラウドへ送られない、いわばAI機能を抜いたアプリがほしくて作りました。

## 非公式のアプリです

このアプリは個人が作った非公式のアプリで、Zenchord・Notta の開発元とは関係がありません。公式の SDK も使っていません。
イヤホンとのやり取りは、通信を観測して分かったことをもとに作っています（[docs/protocol.md](docs/protocol.md)）。イヤホンのファームウェアが変わると、使えなくなることがあります。

Zenchord・Notta などの製品名は、各社の商標または登録商標です。

## 通話の録音と法律について

通話や会話の録音について、相手の同意が要るかどうかなどは、国や地域の法律・規則によって異なります。
このアプリを使って録音するときは、その場所で適用される法律・規則を守ってください。

## 特徴

- **クラウドへ送りません。** アプリは `INTERNET` 権限を持たず、通信をしません。解析・広告・クラッシュ報告の SDK も入っていません
- **開いたら自動で接続します。** スマホと Bluetooth でつながっている Zenchord があれば、操作なしで接続を始めます
- **ワンタップで録音します。** 画面の下の丸いボタンで録音を始め、もう一度押すと止まります
- **ステレオの Ogg Opus で保存します。** イヤホンから届いた音声をそのまま、`Recordings/NotAIRecorder/` に `.opus` のファイルとして保存します。1時間でおよそ 15 MB です
- **録音中に電話がかかってきても、通話しても録音は続きます。** 画面を消したり、ほかのアプリに切り替えたりしても続きます。録音中は通知が出て、通知からも止められます
- **アプリを閉じると切断します。** アプリの一覧からスワイプして閉じると、イヤホンとの接続を切ります。録音中に閉じたときは録音を続け、通知から止められます

## 対応環境

- Android 12 以上
- Zenchord Buds（Zenchord 1）
- イヤホンがスマホと Bluetooth（通話・音楽）でつながっていること

## 入れ方

1. [Releases](https://github.com/nx802/not-ai-recorder/releases) から APK（`v0.1.0` など）をスマホにダウンロードします
2. ダウンロードした APK を開いて入れます。Google Play 以外から入れるため、途中で「提供元不明のアプリ」のインストールの許可を求められたら、許可してください

Releases の APK は専用の鍵で署名しています。ソースから自分でビルドした APK（既定の debug 鍵で署名したもの）は、Releases の APK の上に上書きして入れられません。入れ替えるときは、いったんアンインストールしてください（録音したファイルは消えません）。

## 使い方

1. Zenchord がスマホと Bluetooth でつながった状態にします
2. アプリを開きます。初めて開いたときは「付近のデバイス」の許可（Android 13 以上では通知の許可も）を求められるので、許可してください
3. 自動で接続し、上の段に「Connected」と左右の電池残量が出て、中央に「Ready」と出ます（左の画面）
4. 下の赤い丸のボタンを押すと録音が始まります。中央に経過時間と「● Recording」、受け取ったパケットの数が出ます（中央の画面）
5. もう一度ボタン（灰色の丸に四角）を押すと録音が止まり、保存が終わると「Saved」と出ます（右の画面）
6. 続けてファイル名を入力するダイアログが出ます。「Save」で入力した名前に変え、「Cancel」で日時の名前のままにします。次の録音は新しいファイルになります

録音は端末の `Recordings/NotAIRecorder/` に保存されます。アプリの中には録音の一覧や再生の機能はありません。画面の下の `Recordings/NotAIRecorder/` を押すとファイル管理アプリでフォルダを開くので、そこから再生してください。

アプリを開いたときに Zenchord がスマホにつながっていなければ「Zenchord isn't connected to your phone」と出ます。画面を開いたままイヤホンを耳に付けてスマホにつながると、接続を始めます。

## 権限とプライバシー

アプリが使う権限は次の5つです。

| 権限 | 用途 |
|---|---|
| `BLUETOOTH_SCAN`（`neverForLocation` 付き） | 近くの Zenchord Buds を探します。位置情報には使いません |
| `BLUETOOTH_CONNECT` | イヤホンに接続し、録音の開始・停止を送り、音声を受け取ります |
| `FOREGROUND_SERVICE` | 画面を離れても録音を続けます |
| `FOREGROUND_SERVICE_CONNECTED_DEVICE` | 上のサービスを、外部機器（Bluetooth）との接続の種類として動かします |
| `POST_NOTIFICATIONS` | 録音中・切断・失敗を通知に出します |

- `INTERNET` 権限を持たないので、録音・設定・利用状況のどれもスマホの外へ送れません
- マイクの権限（`RECORD_AUDIO`）も持ちません。スマホのマイクは使わず、イヤホンから Bluetooth で届いた音声だけを保存します
- 録音は端末の共有領域（`Recordings/NotAIRecorder/`）にだけ保存します。アプリをアンインストールしても録音は残ります
- 権限を選んだ理由と、持たない権限の一覧は [docs/requirements.md](docs/requirements.md)「R6」にあります

## 仕組み

Zenchord Buds は、録音中の音声を Opus で符号化したパケットとして BLE の通知で送ってきます。
このアプリはそのパケットを復号・再圧縮せずに、そのまま Ogg Opus のファイルへ格納します。
ファイルは1秒分ごとに記憶装置へ書き出すので、途中で接続が切れたりアプリが強制終了されたりしても、それまでの分は再生できる形で残ります。

- BLE の手順と音声の形式: [docs/protocol.md](docs/protocol.md)
- 構成・保存形式・画面・状態遷移: [docs/design.md](docs/design.md)
- 要件と受け入れ条件: [docs/requirements.md](docs/requirements.md)

## 既知の制約

- 左右の割り当て（左 = 自分の声、右 = 聞こえている音）は、パソコンの音声を流した試験で確かめたものです。電話・LINE などの通話中に、どの音声経路でも相手の声が右に入るかは確かめていません
- 録音中に接続が切れると、その録音は「Interrupted」で終わります（それまでの分は保存されます）。自動では接続し直しません。アプリをいったん裏に回して戻すか、閉じて開き直すと接続し直します。続きの録音は新しいファイルになります
- アプリが強制終了されたときは、直近の1秒分ほどが失われることがあります
- アプリが強制終了されたあとに接続できないときは、イヤホンをケースに戻してから出し直してください
- 近くに Zenchord Buds が2台以上あると接続しません。使わないほうをケースに戻してください
- イヤホンから届く音声には連番が無く、届かなかったパケットがあっても検出できません。欠けた分は埋めずに詰めて保存します
- 録音中のファイルは、書いている途中からほかのアプリにも見えます
- 画面の文言は英語だけです

## ソースからのビルドとテスト

### 必要なもの

- JDK 21
- Android SDK: `platforms;android-37.0`・`build-tools;37.0.0`
- ffmpeg（テストで、保存したファイルを復号して確かめるのに使います）

SDK の場所は、git 管理外の `local.properties` に書きます。

```
sdk.dir=/path/to/android-sdk
```

### ビルド

```
./gradlew :app:assembleDebug
```

APK は `app/build/outputs/apk/debug/app-debug.apk` にできます。

署名の鍵は環境変数で渡します（[docs/design.md](docs/design.md)「署名とビルド」）。渡さなければ、Android の既定の debug 鍵で署名します。

### テスト

```
./gradlew test
```

core の単体テストと、release のマージ後のマニフェストに載る権限のテストが動きます。テストの音声データは、テストの中で合成したものだけを使います。

### 開発用の見本の画面

開発用（debug）のビルドでは、画面を開く intent に見本の名前を付けると、接続や録音をせずにその状態の画面を出せます（[docs/design.md](docs/design.md)「見本の画面」）。

```
adb shell am start --activity-clear-task -n io.github.nx802.notairecorder/.ui.MainActivity --es demo failed_not_found
```

全部の見本を順に開いて撮るには、次のスクリプトを使います。ImageMagick があれば、並べた一覧画像も作ります。

```
tools/capture-demo-screens.sh <adb の接続先> <保存先のフォルダ>
```

## コントリビュート

issue・PR の出し方と、このプロジェクトで守ることは [CONTRIBUTING.md](CONTRIBUTING.md) にあります。PR は `prototype` ブランチへ出してください。

## ライセンス

[MIT License](LICENSE)

### 謝辞

- 録音ボタンのマイクのアイコン（`app/src/main/res/drawable/ic_mic.xml`）は、Google の [Material Icons](https://github.com/google/material-design-icons) の `mic` を使っています。Apache License 2.0 で提供されています
- アプリは AndroidX・Jetpack Compose・Kotlin Coroutines（いずれも Apache License 2.0）を使っています
- テストでは、合成音の符号化に Concentus（Opus の Java 実装）を使っています。アプリには入りません
