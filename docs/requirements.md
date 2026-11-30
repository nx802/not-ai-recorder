# 要件

Zenchord Buds（通話音声を BLE で送るイヤホン）から録音データを受け取り、Android 端末の中だけにステレオで保存するアプリ。
BLE の手順と音声の形式は [protocol.md](protocol.md)、構成は [design.md](design.md)。

`NEEDS CLARIFICATION:` が付いた項目は未決。決まるまで、その項目に依存する部分は作らない。

## 作るもの

- Android ネイティブのアプリ
- 最小要件は次の4つ
  1. イヤホンへ接続する
  2. 録音を始める
  3. 録音を止める
  4. 端末の中へステレオで保存する

## 作らないもの

- 文字起こし・要約などの音声の処理
- クラウドへの送信・同期・アカウント
- 解析・広告・クラッシュ報告の SDK
- 端末のマイクや OS の通話音声からの録音（音声はイヤホンから BLE で受け取るものだけ）

## 要件

### R1 接続と切断

- 近くの Zenchord Buds を探して接続する。接続・切断を手で操作するボタンは置かない。接続は下の自動接続で始め、切断はアプリを閉じることで行う
- 画面を開いたとき（裏から前に戻したときを含む）、スマホの Bluetooth の通話・音声の接続（ヘッドセット・A2DP のプロファイル）に Zenchord があれば、操作なしで接続を始める（design.md「画面を開いたときの自動接続」）
  - 一致は名前で見る。名前が `Zenchord` で始まる機器を Zenchord とする。通話・音声の接続での名前（`Zenchord One`）と BLE での名前（`Zenchord Buds`）は違い、アドレスも別のため
  - 接続を始めるのは、接続できる状態（未接続・切断・中断・失敗）のときだけ。すでに接続中・録音中なら何もしない（録音を妨げない）
  - 通話・音声の接続に Zenchord が無ければ接続を始めず、「Zenchord isn't connected to your phone」と表示する
  - 画面を開いている間に通話・音声の接続に Zenchord がつながったら、そのとき接続を始める
  - 接続に要る権限が無ければ権限を求め、許可されたら上の確かめから始める。拒否されたら権限が要ることを表示する
  - 自動で接続を始めるのは、画面が前に出たとき（画面が作られたとき・裏から前に戻したとき）と、前に出ている間に Zenchord がつながったときだけ
  - 接続を始めたあとに BLE が切断・中断しても、画面を前に出したままなら自動では接続し直さない（R5）。いったん裏に回して戻すか、閉じて開き直すと上の確かめをする
- アプリを閉じたとき（Android のアプリ一覧からスワイプして閉じたとき）、録音中でなければ BLE の接続を切り、フォアグラウンドサービスを止める（design.md「アプリが閉じられたとき」）。切れば、イヤホンをほかのアプリから接続できる
  - 録音中（開始待ち・録音中・停止待ち）なら、閉じても切断しない。録音を続け、通知から停止できる（R7）
- 接続の状態（接続中・接続済み・切断・失敗）が画面の文字で分かる
- 機器は接続のたびに探す。見つかったのが1台ならそれに接続する。前回の機器を覚えての自動接続・Companion Device Manager での関連付けはしない（design.md「機器の選び方」）

### R2 録音の開始と停止

- 画面の操作で録音を始め、止める
- 開始・停止のコマンドを送り、イヤホンからの応答で状態を確かめる（protocol.md「録音の手順」）
- 録音中は経過時間と、音声を受け取っていることが画面で分かる

### R3 ステレオのまま保存する

- イヤホンが送るステレオの左右を入れ替えず、混ぜずに保存する（観測では 左 = 自分の声、右 = 相手側の音声）
- 保存形式は Ogg Opus（拡張子 `.opus`）。受け取った Opus パケットを復号・再圧縮せずにそのまま格納する（WAV との比較は design.md「保存形式」）
- ファイル名は録音開始の端末のローカル時刻で `yyyyMMdd-HHmmss.opus`。同じ秒に重なったら `-2` を付ける（`yyyyMMdd-HHmmss-2.opus`）

### R4 保存先

- 端末の共有領域の `Recordings/Zenchord/` に保存する。アプリをアンインストールしても録音は消えない
- 保存先は MediaStore の音声のコレクションで、Android 10 以降は自分が作ったファイルの書き込みにストレージの権限は要らない（[Access your own media files](https://developer.android.com/training/data-storage/shared/media#storage-permission)）。`Recordings/` は Android 12（API 31）以降で使える（[Environment.DIRECTORY_RECORDINGS](https://developer.android.com/reference/android/os/Environment#DIRECTORY_RECORDINGS)）
- 端末の外へは送らない
- アプリの中に過去の録音の一覧・再生は出さない。録音は端末のファイルアプリなどで開く。出すと、再インストール後は以前の録音が前のインストールのものと扱われ、読むのに読み取りの権限が要る（同ページ）

### R5 切断・失敗が分かり、受け取った分を失わない

- 録音中の切断・コマンドの応答なし・書き込みの失敗が、画面（と通知）で分かる。何が起きたかを利用者に分かる言葉で出す
- 切断・失敗で録音が終わっても、それまでに受け取った音声は保存先のファイルに残り、再生できる
- アプリのプロセスが強制終了されても、それまでに書き込んだ分は再生できる形で残る
- プロセスが強制終了されたときに失ってよいのは直近 1 秒分まで。1 秒ごとに記憶装置へ同期する（design.md「書き込みと同期」）
- 録音中に切断したら、自動で再接続しない。そのファイルを閉じて「中断」と表示する。利用者が録音をやり直すと新しいファイルになる

### R6 権限は最小限で、インターネットに出ない

- `INTERNET` 権限を持たない。依存ライブラリが持ち込む権限も含めて、マージ後のマニフェストに載る権限を下の表に限る
- 権限とその理由:

| 権限 | 何のために要るか | 出典 |
|---|---|---|
| `BLUETOOTH_SCAN`（`neverForLocation` 付き） | 近くの Zenchord Buds を探す。スキャン結果から位置を求めないので、位置情報の権限は要らない | [Bluetooth permissions](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions) |
| `BLUETOOTH_CONNECT` | GATT 接続・コマンドの書き込み・通知の購読 | 同上・[requestMtu](https://developer.android.com/reference/android/bluetooth/BluetoothGatt#requestMtu(int)) |
| `FOREGROUND_SERVICE` | 画面を離れても録音を続けるフォアグラウンドサービス | [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types) |
| `FOREGROUND_SERVICE_CONNECTED_DEVICE` | サービスの種類 `connectedDevice`（外部機器との Bluetooth 接続）。実行時の前提として `BLUETOOTH_CONNECT` などの許可が要る | 同上「Connected device」 |
| `POST_NOTIFICATIONS` | 録音中・切断・失敗を通知に出す。許可が無くてもフォアグラウンドサービスは動くが、通知はドロワーに出ずタスクマネージャーにだけ出る | [Notification runtime permission](https://developer.android.com/develop/ui/views/notifications/notification-permission) |

- 要らない権限とその理由:

| 権限 | 要らない理由 |
|---|---|
| `RECORD_AUDIO` | 端末のマイクや音声入力を使わない。音声はイヤホンが符号化したデータとして BLE の通知で届き、アプリはそれを受け取って保存するだけ。フォアグラウンドサービスの種類も `microphone` ではない |
| `INTERNET`・`ACCESS_NETWORK_STATE` | 通信しない |
| `ACCESS_LOCAL_NETWORK` | Android 17 で LAN の機器との通信に要るようになった権限（[Behavior changes: Android 17](https://developer.android.com/about/versions/17/behavior-changes-17#local-network-protection-permission)）。LAN を使わない |
| `ACCESS_FINE_LOCATION` | スキャン結果から位置を求めない（`neverForLocation`） |
| `READ_MEDIA_AUDIO`・`WRITE_EXTERNAL_STORAGE` | 自分が作る録音の書き込みには要らない（R4） |
| `CAPTURE_AUDIO_OUTPUT`・ユーザー補助 | OS の通話音声を取り込まない |
| `WAKE_LOCK` | 初期は持たない。画面消灯中に受信が止まると実機確認で分かったら、そのとき追加を判断する |

- `neverForLocation` を付けると一部の BLE ビーコンがスキャン結果から除かれる（上記出典）。Zenchord Buds が除かれないかは未確認

### R7 画面消灯・アプリ切り替え・着信中も録音を続ける

- 録音中に次のことが起きても、録音は止まらず、受け取った音声は保存される
  - 画面が消える・ロックされる
  - 別のアプリ（電話・LINE など）に切り替える
  - 着信がある・通話を始める・終える
- 録音中は通知が出て、そこから停止できる
- フォアグラウンドサービス（種類 `connectedDevice`）で続ける

### R8 対象の Android

- 実機確認の対象は Android 17（API 37）
- `minSdk` は 31（`Recordings/` が使える最初の版）、`targetSdk` は 37
- `applicationId` は `io.github.nx802.zenchordrecorder`

## 受け入れ条件

JVM の単体テストで判定するものと、実機でしか判定できないものを分ける。実機のものはテストにせず、実機確認で見る。

### 単体テストで判定する

```
R1
Given 通話・音声の接続に `Zenchord One` があり、接続していない
When  画面を開く
Then  接続が始まる

Given 通話・音声の接続に Zenchord が無い（別の機器だけ・一つも無い）
When  画面を開く
Then  接続が始まらず、「Zenchord がスマホに接続されていません」と表示される

Given 通話・音声の接続に `Zenchord One` があり、状態が中断
When  画面が前に戻る
Then  接続が始まる

Given 録音中・接続済み
When  接続の要求が来る
Then  状態は変わらず、スキャン・切断は起きず、書き込み中のファイルも閉じられない

Given 接続済み、または録音を保存したあと接続したまま
When  アプリが閉じられる
Then  BLE が切断され、状態が未接続になる

Given 録音中
When  アプリが閉じられる
Then  状態は録音中のままで、切断は起きず、書き込み中のファイルも閉じられない

Given 停止待ち
When  アプリが閉じられる
Then  切断は起きず、停止の応答のあと保存済みになる

R2
Given 接続済みでイヤホンが応答する
When  録音開始を操作する
Then  コマンド `*APP#record#1#1#1#` が送られ、開始の応答を受けたあと状態が録音中になる

Given 録音中
When  録音停止を操作する
Then  コマンド `*APP#record#0#1#1#` が送られ、停止の応答を受けたあとファイルが閉じられ、状態が保存済みになる

Given 接続済みでイヤホンが応答しない
When  録音開始を操作し、応答の待ち時間が過ぎる
Then  状態が失敗になり、失敗の理由が「応答なし」になる

R3
Given 末尾が 0x23（`#`）の 80 バイトの Opus パケットを含む音声の通知
When  通知を分解する
Then  80 バイトのパケットがそのまま取り出される

Given 左右で異なる合成音を符号化したパケットの列
When  保存し、保存したファイルを復号する
Then  左には左の合成音、右には右の合成音が入っている

Given 50 個の音声パケット
When  保存する
Then  ファイルの長さは 1.00 秒（48000 サンプル/チャンネル）になる

R5
Given 録音中に 120 個のパケットを受け取った
When  接続が切れる
Then  状態が中断になり、ファイルが閉じられ、120 個のパケットが再生できる形で残る

Given 録音中にファイルへの書き込みが失敗する
When  次のパケットを受け取る
Then  状態が失敗になり、失敗の理由が「保存できない」になり、それまでに書けた分が残る

Given 録音中にパケットを受け取り続けている
When  直近の同期から 1 秒分のパケットを受け取る
Then  そこまでの内容が記憶装置へ同期される

Given 未知の名前の通知・機器の識別値を含む通知
When  録音中に受け取る
Then  録音は続き、ファイルにも診断ログにも通知の中身は書かれない

R6
Given リリース用のビルド
When  マージ後のマニフェストの権限を読む
Then  権限は R6 の表の5つだけである
```

### 実機で判定する

```
R1
Given Zenchord を耳に付け、スマホと通話・音声で接続している
When  アプリを開く
Then  何も操作せずに接続済みまで進む

Given Zenchord をケースにしまっている
When  アプリを開き、そのまま耳に付ける
Then  開いたときは「Zenchord がスマホに接続されていません」と出て、耳に付けると接続が始まる

Given 録音中
When  アプリを閉じて開き直す
Then  録音は止まらない

Given 接続済み
When  アプリ一覧からスワイプしてアプリを閉じる
Then  通知が消え、ほかのアプリからイヤホンに接続できる

Given 録音中
When  アプリ一覧からスワイプしてアプリを閉じる
Then  録音が続き、通知から停止でき、ファイルが保存される

Given BLE が切れていて、Zenchord をスマホと通話・音声で接続している
When  アプリを裏から前に戻す
Then  何も操作せずに接続済みまで進む

Given 画面を前に出したまま、接続済みから BLE が切れた
When  そのまま待つ
Then  接続し直さない

R3・R4
Given 接続済み
When  録音を始め、話しながら端末で音を流し、1 分後に止める
Then  Recordings/Zenchord/ に 1 分前後のファイルができ、端末の標準の手段で再生でき、左に自分の声、右に流した音が入っている

Given 録音したファイルがある
When  アプリをアンインストールする
Then  ファイルは残っている

R5
Given 録音中
When  イヤホンをケースに戻して切断させる
Then  画面と通知に中断と出て、それまでの録音が再生できる

R7（実現性の確認を兼ねる）
Given 録音中
When  画面を消して 5 分待ち、画面を点けて止める
Then  5 分前後のファイルができ、途中に途切れが無い

Given 録音中
When  電話で通話し、通話を終えてから止める
Then  通話中の自分の声が左、相手の声が右に入っている

Given 録音中
When  着信を受けて通話し、終えてから止める
Then  録音が着信の前後で途切れていない
```
