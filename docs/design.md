# 設計

要件は [requirements.md](requirements.md)、BLE の契約は [protocol.md](protocol.md)。
`NEEDS CLARIFICATION:` は未決の項目。

## 方針

- 受信データの処理（通知の分解・ファイルへの書き込み・録音の状態遷移）は Android に依存しない Kotlin のモジュールに置き、JVM の単体テストで確かめる
- BLE は差し替え可能な境界の向こうに置く。テストでは偽物の BLE を使い、通知の列・切断・応答なしを好きな順で起こす
- Android の部品（BLE・サービス・MediaStore・画面）は、境界の実装と配線だけにして薄く保つ。ここは実機で確かめる

## モジュール

```
core/   Kotlin/JVM。Android の API を使わない
  protocol    コマンドの組み立て、通知の分解（protocol.md）
  recording   録音の状態機械（入力: 操作・BLE のイベント・時計、出力: 送るコマンド・書き込み・表示の状態）
  container   保存形式の書き出し（Ogg Opus のページの組み立て・CRC・granule position）
  diag        診断の出来事の型と集計（毎秒の受信数など）。書き出し先は外から渡す
app/    Android
  ble         境界 ZenchordLink の実装（BluetoothGatt）
  service     フォアグラウンドサービス。状態機械を持ち、BLE と書き込み先を配線する
  storage     MediaStore への書き込み先の実装
  ui          画面と通知
  diag        開発用ビルドだけの診断ログのファイル書き出し
```

core の境界（名前は仮）:

```kotlin
interface ZenchordLink {           // BLE の境界。app/ble が実装し、テストは偽物を使う
    fun connect()
    fun write(command: ByteArray)  // Write Without Response
    fun disconnect()
    // 出来事は LinkEvent として順に届く:
    // Ready(mtu) / Notification(bytes) / Disconnected(reason) / Failed(reason)
}

interface RecordingSink {          // 書き込み先。app/storage が MediaStore で実装し、テストはメモリで実装する
    fun write(bytes: ByteArray)
    fun sync()                     // 記憶装置まで書き出す（FileDescriptor.sync 相当）
    fun close()
}

interface Clock { fun nowMillis(): Long }  // 応答待ち・同期の間隔・経過時間。テストは手で進める
```

- BLE のコールバックは Binder のスレッドから来る。app/ble は受けた出来事を1本のキュー（単一スレッドのディスパッチャー）へ積み、状態機械はそのキューの上だけで動かす。状態機械にロックを持ち込まない
- ファイルの書き込みも同じキューの上で行う。1パケット 80 バイト・毎秒約 50 個なので、同期の時だけ待ちが出る。待ちが受信を遅らせると診断ログで分かったら、書き込みを別のキューへ分ける

## 録音の状態遷移

状態名は設計上の仮の名前で、画面の文言は別に決める。

```
待機 ──接続──▶ 接続中 ──Ready──▶ 接続済み ──録音開始──▶ 開始待ち ──開始の応答──▶ 録音中
                 │                    ▲                     │                        │
                 │失敗/切断            │保存済み・中断から     │応答なし(待ち時間)       │録音停止
                 ▼                    │                     ▼                        ▼
               失敗                    └──────────────── 失敗                      停止待ち ──停止の応答/待ち時間──▶ 保存済み
                                                                                     │
                     録音中・停止待ちで 切断 ──▶ 中断（ファイルを閉じる）                │切断 ──▶ 保存済み
                     録音中で 書き込み失敗 ──▶ 失敗（書けた分を閉じる）
```

- 接続中は、機器を探している間（スキャン）と GATT の接続を進めている間を分けて表示する（requirements.md R1 の「探している」と「接続中」）
- 開始待ちで `record#1` の応答が来たら録音中へ。応答より先に音声の通知が来た場合も録音中へ進め、その事実を診断ログに残す（protocol.md では順序を確かめていない）
- 開始の応答の待ち時間は 3 秒（観測では送ってから約 0.03 秒で応答した）。停止の応答の待ち時間も同じ 3 秒にする
- 停止待ちで応答が来なくても、待ち時間が過ぎたらファイルを閉じて保存済みにする。停止を操作した時点で利用者の意図は止めることなので、応答の有無で録音を失わない
- 停止待ちのあいだに届いた音声もファイルに入れる
- 書き込みが失敗したら、ファイルを閉じたうえで停止のコマンドを送る（イヤホンに送り続けさせない）
- 中断・失敗のときもファイルは必ず閉じる（閉じる前に同期する）。「受け取った分を失わない」は、閉じ忘れの経路が無いことを状態機械のテストで確かめる
- 中断・失敗・保存済みのあとは接続済み（切断していれば待機）へ戻り、次の録音は新しいファイルになる
- アプリが閉じられたとき、開始待ち・録音中・停止待ちでなければ切断して待機へ戻る（「アプリが閉じられたとき」）
- 自動の再接続はしない（requirements.md R5）

### 接続直後のハンドシェイク

接続から約 60 秒でイヤホン側が切断する事象（protocol.md「接続の維持」）を避けるため、接続済みになった時点（Ready）で一度だけ `*APP#authsn#`、`*APP#sdkkey#<16 バイト>#` の順に送る。

- 16 バイトは接続のたびに作る乱数（app は `SecureRandom`）で確定とする。機器は内容を検証せず、乱数で接続を維持できる（protocol.md「接続の維持」）。公式アプリの値を再現しないので、認証値・鍵をアプリにもリポジトリにも持たない
- 作り方は core の外から渡す（テストは固定の値を渡す）
- 応答 `*DEV#authsn#…`・`*DEV#sdkkey#…` は、ほかの通知と同じく名前だけを診断ログに残す（値は識別値を含むため書かない）
- 応答を待たずに次へ進む。応答が来なくても録音の操作は止めない

### 電池の問い合わせ

接続しているあいだ、イヤホンの左右の電池残量を画面の上段に出す。問い合わせ `*APP#battery#` は次のときに1回ずつ送り、定期的には送らない。

- 接続済みになった直後（ハンドシェイクのあと）
- 接続したまま画面が前に戻ったとき（サービスが動いたまま、画面を開き直した・裏から前に戻した場合）

接続の維持は接続直後のハンドシェイクで足りる（protocol.md「接続の維持」）ので、定期の問い合わせは要らない。

- 問い合わせていないときに届いた `*DEV#battery#…` でも表示を更新する。イヤホンは耳の付け外しで、問い合わせなしに値を送ってくる（protocol.md「応答と通知」）
- 表示は左右の残量（「画面」の「電池の絵」）。値が 0 の耳は無いとみなし `--` を出す。3つ目の値は使わない
- 接続していないときは残量を出さない。切断したら消し、古い値を残さない
- 応答 `*DEV#battery#…` は、ほかの通知と同じく名前だけを診断ログに残す（値は書かない）
- 診断ログには、イヤホン側から切断されたとき（Ready の後の切断・接続の失敗）に、Ready からの経過時間を残す

## 保存形式

Ogg Opus にする（requirements.md R3）。WAV との比較:

| | WAV（PCM 16 bit・48 kHz・2 ch） | Ogg Opus（受け取ったパケットをそのまま格納） |
|---|---|---|
| 1 時間の大きさ | 約 691 MB（192,000 B/s） | 約 15 MB（パケット 4,000 B/s + Ogg の枠） |
| 音質 | 復号した PCM。これ以上は劣化しない | イヤホンが送った符号そのもの。再圧縮しないので劣化しない |
| アプリでの復号 | 要る（下の「Opus の復号」） | 要らない |
| 途中で止まったとき | ヘッダーの長さの欄を最後に書き直す形式なので、強制終了すると長さが 0 のまま残る。次の起動で直す処理が要る | ページ単位で自己完結する。最後の完全なページまで再生できる（[RFC 7845 §3](https://www.rfc-editor.org/rfc/rfc7845#section-3) は「終わりの印の無いストリーム」への対応を復号側に求めている） |
| 欠落の扱い | 無音や補間で埋めて時間を合わせられる | 欠落を埋めるには補間を求めるパケットを入れる必要がある。granule position は格納したパケットのサンプル数しか進められない（RFC 7845 §4.1） |
| 再生できる場所 | ほぼどこでも | Android は Ogg・Opus に対応（[Supported media formats](https://developer.android.com/media/platform/supported-formats)）。PC 側の再生ソフトは未確認 |
| 実装の量 | 書き出しは簡単。復号が重い | Ogg のページ・CRC・ヘッダー（OpusHead・OpusTags）を自前で書く。数百行の見込みで、JVM でテストできる |

**決定: Ogg Opus（拡張子 `.opus`、MIME `audio/ogg`。RFC 7845 §9 の推奨）。**
理由は、復号をアプリの保存経路から外せること（実機依存の部品が減る）、強制終了に強いこと、1 時間で約 15 MB に収まること。
MediaMuxer にも Ogg の出力はあるが、`stop()` まで中身の正しさが保証されず、JVM でテストできないので使わない。

Ogg Opus の決め事:

- OpusHead: version 1、チャンネル数 2、チャンネルマッピング 0、入力サンプルレート 0（不明。RFC 7845 §5.1 で「指定なし」）、出力ゲイン 0
- pre-skip は 0 にする。イヤホンの符号器の遅延は分からず、0 でも冒頭の数ミリ秒に符号器の遅延分が残るだけで、音は失わない
- OpusTags: vendor 文字列はアプリ名だけ。機器の識別値・端末名を入れない
  - コメントは `TITLE=<曲名>` と `ZRPAD=<埋め草>` の2つ。曲名はファイル名から拡張子を除いたもの（「ファイル名」）
  - OpusTags のページは固定の大きさにする。曲名と埋め草を合わせて UTF-8 で 1024 バイトにし、曲名が長い分だけ埋め草を縮める。改名のとき、ページのバイト長を変えずに曲名を書き直すため（音声のページを動かさずに済む）
  - 曲名が 1024 バイトを超えるときは、UTF-8 の文字の境目で切る
- 1ページに 1 秒分（48000 サンプル/チャンネル。観測の形式では 50 パケット）を入れる。ページを閉じるたびに同期する（「書き込みと同期」）
- granule position は格納したパケットの数 × 960 で進める（パケットの長さを TOC から求める。protocol.md の観測では常に 20 ms）
- パケットの長さが 80 以外・TOC が観測と違うものも、そのまま格納し、診断ログに数を残す。中身の正しさをアプリが判断しない

## Opus の復号

保存は Ogg Opus なので、復号は要らない。将来、受信中の音量の表示などで復号が要る場合に備えて比べる。

| | MediaCodec（Android の復号器） | libopus を同梱（NDK・JNI） |
|---|---|---|
| 入手 | OS に入っている。Opus の復号は Android 5.0 以降（[Supported media formats](https://developer.android.com/media/platform/supported-formats)） | ソースを取り込み、CMake で各 ABI 向けにビルドする |
| 入力の準備 | csd-0 に OpusHead、csd-1 に pre-skip、csd-2 に seek pre-roll（ナノ秒）を渡す（[MediaCodec の Codec-specific data](https://developer.android.com/reference/android/media/MediaCodec#CSD)） | パケットを `opus_decode` に順に渡すだけ。研究用コードで同じ手順の復号を確かめた |
| JVM のテスト | できない（Android の実機・エミュレーターが要る） | 手元の環境向けにも libopus をビルドすれば JVM から呼べるが、ビルドが二重になる |
| 結果の再現性 | 端末の復号器の実装による | 同じライブラリならどこでも同じ |
| 費用 | APK は増えない | NDK が要る。APK が ABI ごとに増える（大きさは未測定）。Android 17 を対象にすると、`System.load()` で読み込むネイティブファイルは読み取り専用でなければならない（[Safer Native DCL](https://developer.android.com/about/versions/17/behavior-changes-17#safer-dcl)） |

**決定: 復号が要るときは MediaCodec を使う。** ビルドを Kotlin だけに保てるため。今の Ogg Opus の保存では復号しない。
復号の部分は `OpusDecoder` という境界の向こうに置き、core の単体テストでは復号を通さない（パケットの格納と順序を確かめる）。
左右の合成音の受け入れ条件（requirements.md R3）は、手元で保存したファイルを ffmpeg で復号して確かめるテストにする。アプリと同じ作りの読み手で確かめると、書き手と読み手が同じ誤りをしたときに気づけないため。

## 書き込みと同期

- 保存先は MediaStore の `MediaStore.Audio.Media`、`RELATIVE_PATH` は `Recordings/NotAIRecorder/`
- 録音を始めたときにエントリーを作り、そのまま書き続ける。`IS_PENDING` は使わない
  - `IS_PENDING` を付けると書いている間ほかのアプリから見えなくなるが、プロセスが落ちると付いたまま残る。保留中の項目には期限（`DATE_EXPIRES`）が付きうる（[MediaStore.MediaColumns](https://developer.android.com/reference/android/provider/MediaStore.MediaColumns#DATE_EXPIRES)）。期限で消える時期は確かめていない。受け取った分を失わないことを優先し、付けない
  - 代わりに、書いている途中のファイルがほかのアプリから見える。Ogg Opus なら途中の状態でも最後の完全なページまで再生できる
- 1 ページ（1 秒分）を書くたびに `RecordingSink.sync()` で記憶装置まで書き出す。強制終了で失うのは最大で直近 1 秒分と BLE のスタックに残っている分（requirements.md R5 の許容損失）
- 空き容量が足りず書けないときは失敗として止め、書けた分を閉じる
- アプリをアンインストールしても MediaStore のファイルは残る（[Access media files from shared storage](https://developer.android.com/training/data-storage/shared/media)）

## ファイル名

requirements.md R3。

- 録音中は既定の名前（録音開始の時刻）で書く。入力した名前は、保存が終わったあとの改名として MediaStore の表示名（`DISPLAY_NAME`）を変えて付ける。録音の途中で切れても、そこまでの分を既定の名前で残すため
  - 改名では表示名と曲名の両方を変える。音声プレイヤーは表示名ではなく曲名（MediaStore の `TITLE`）を出すので、表示名だけ変えると改名前の名前が出る。曲名は、作るときも改名のときも、表示名から拡張子を除いたもの（`20261130-110830_キラキラ星.opus` なら `20261130-110830_キラキラ星`）
  - MediaStore の `TITLE` はファイルの中のタグ（OpusTags の `TITLE`）から決まり、外から `update` しても変わらない。再スキャンさせても、タグが無ければ最初に付いた名前のまま。そこで曲名はファイルに書く
  - 改名では、ファイルの先頭の OpusTags のページだけを新しい曲名で書き直す（ページの CRC も計算し直す）。ページのバイト長は変えず、音声のページには触れない（「保存形式」）。書き直したら MediaStore にそのファイルを読み直させる
  - 曲名を書き直せなくても（OpusTags が固定の大きさでない古いファイルなど）、改名は失敗にしない。表示名はもう変わっていて、曲名が古いまま残るだけで録音は失われない
  - 改名するのは自分が作ったファイルなので、権限は増やさない（requirements.md R4・R6）
  - 改名は画面の側で行い、サービス（状態機械）を通さない。ダイアログを出している間に接続が切れると、サービスは止まるため
- 入力から名前を決める処理（空白・使えない文字・拡張子・同じ名前）は core に置く。同じ名前を探すのは録音を作るときと同じく、このアプリから見えるものだけ（読み取りの権限を持たないため）。既定の名前のまま保存するときは改名しない
- MediaStore が実際に付けた名前を読み直す（見えないファイルと名前が重なると MediaStore が名前を変えることがある）。曲名はその読み直した名前から決める
- 改名に失敗しても録音は既定の名前で残り、保存済みのまま。失敗は「Couldn't rename the file」と短く出す
- ダイアログを出すのは、画面の録音ボタンで止めて保存済みになったときだけ。止める操作を画面が覚え、保存済みになったら出す。中断・失敗になったら覚えたことを捨てる。通知から止めたときは画面が止める操作をしていないので出ない
  - 覚えたことは画面の作り直し（回転など）では残し、アプリを閉じたら捨てる。閉じたら既定の名前のまま

## BLE の実装（app/ble）

- protocol.md の手順に従う: `connectGatt` → サービス探索 → UUID の確認 → `requestMtu(517)` → `onMtuChanged` で 101 以上を確かめる → CCCD を書いて通知を購読 → Ready
- 通知は API 33 以降の `onCharacteristicChanged(gatt, characteristic, value)` と、API 31・32 向けの旧形 `onCharacteristicChanged(gatt, characteristic)`（値は `characteristic.getValue()`）の両方を受け、値を写してから同じ処理へ流す（`minSdk` が 31 のため）。API 33 以降は新しい形だけが呼ばれ、旧形は呼ばれないので、二重には届かない
- CCCD とコマンドの書き込みも、API 33 以降は値を引数で渡す形、API 31・32 は旧形を使う
- コマンドの書き込みは1件ずつ。前の書き込みの完了を待ってから次を送る
- `BluetoothDevice` や `BluetoothGatt` を文字列にしてログへ出さない（アドレスが入る）
- Android 17 の Bluetooth の変更のうち、この設計に関わるものは見当たらない（[Behavior changes: all apps](https://developer.android.com/about/versions/17/behavior-changes-all) の Connectivity はボンド喪失時の自動再ペアリング、[apps targeting 17](https://developer.android.com/about/versions/17/behavior-changes-17) の Connectivity は RFCOMM ソケットの `read()`。どちらも GATT の通知には触れていない）

### 機器の選び方

接続のたびに `BLUETOOTH_SCAN` で 3 秒スキャンし、名前に `Zenchord` を含み主サービスを持つ機器が1台ならそれに接続する（requirements.md R1。研究用コードと同じ手順）。
見つからないとき・2台以上見つかったときは接続せず失敗とし、どちらだったかを画面に出す。
Companion Device Manager（CDM）は、関連付けの画面を OS が出し、位置情報の権限が要らず、関連付けた機器があればバックグラウンドからフォアグラウンドサービスを始められる
（[Bluetooth permissions](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions)・[Restrictions on starting a foreground service from the background](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start#background-start-restriction-exemptions)）。
通話が始まったら自動で録音する、のような機能を将来入れるなら CDM が候補になる。今は使わない。

### 画面を開いたときの自動接続

requirements.md R1。画面が前に出るたび（`onStart`。画面が作られたときと、裏から前に戻したとき）に確かめる。BLE のスキャンを始める前に、`BluetoothAdapter.getProfileProxy` でヘッドセットと A2DP のプロファイルの接続中の機器を取り、その名前の一覧で接続を始めるかを決める。
機器の名前を読むのに要る権限は `BLUETOOTH_CONNECT` で、接続に要る権限と同じ。新しい権限は要らない。

- 判定（名前の一覧と状態から、接続を始める・Zenchord が無いと表示する・何もしない、のどれにするか）は core に置く。app は Android の API から名前の一覧を取って渡すだけにする
- 画面を開いている間は、ヘッドセットと A2DP の接続の状態が変わった知らせ（`ACTION_CONNECTION_STATE_CHANGED`）を受け、つながった機器の名前で同じ判定をする。受けるのは画面が見えている間だけ。バックグラウンドからはフォアグラウンドサービスを始められないため（「フォアグラウンドサービス」）
- 名前の一覧は非同期に返る。返った時点で画面が前に無ければ（ライフサイクルが `STARTED` 未満なら）、接続を始めず何もしない。次に画面が前に出たときに確かめ直す。バックグラウンドからはフォアグラウンドサービスを始められないため（「フォアグラウンドサービス」）
- 判定に使う状態はサービスの最後の状態。サービスが動いたまま画面が前に戻ったときは接続中・録音中なので、接続を始めない。代わりに電池を問い合わせる（「電池の問い合わせ」）
- 確かめるのを画面が作られたときに限らないのは、BLE が切れるのは画面が裏に回っている間とみられ、裏から前に戻しただけで画面が作り直されない場合も、手で接続し直すボタンを置かずにつながるようにするため
- 画面が前に出ている間に BLE が切れても確かめ直さない（自動の再接続はしない。requirements.md R5）

## 画面（app/ui）

見た目は UI 画像 [design/ui-mockup.png](../design/ui-mockup.png) に合わせる。1 画面を上・中央・最下段の3段に分ける。配色は Material 3 標準のダーク。

- 上: イヤホンのアイコンに接続の印のドットを重ね、その右に接続状態、さらに右に左右の電池（「L [電池の絵] 70%  R [電池の絵] 80%」）を出す。上段はどの状態でも出し、接続していないあいだは電池だけを出さない（「電池の問い合わせ」）
- ドットは、接続済みで緑の点灯、接続中（探している・接続している）で緑の点滅、未接続・失敗で赤
- イヤホンのアイコンは [design/earphone-icon-full.svg](../design/earphone-icon-full.svg) の台座とイヤホンから作ったベクター（ドットを除く）で、ドットは SVG と同じ位置・大きさに画面で重ねる。色と点滅を接続状態で変えるため
- 接続・切断のボタンは置かない。接続は自動接続（「画面を開いたときの自動接続」）で、切断はアプリを閉じること（「アプリが閉じられたとき」）で足りるため。接続済みのときに出していた切断用のアイコン（斜線つきの Bluetooth）は、つながっていないと読み違えられた
- 中央: 経過時間を大きく `HH:MM:SS`（時も2桁）で出す。進むのは録音中・停止待ちだけで、ほかは `00:00:00`。その下に録音状態を出す。録音状態はどの状態でも短い1語にし、説明は補助の文字に出す。録音状態は1行に限り（折り返さず、はみ出すなら末尾を省略する）、上端を固定の高さに置く。折り返すと上へも伸びて経過時間に重なるため。録音中は赤い丸を付けて赤で出す
- 経過時間は、状態にかかわらず画面の上下の中央に固定する。ほかの要素（上段・録音状態・補助の文字）の有無や行の数で動かさない。録音状態と補助の文字は経過時間を基準に下へ並べる。状態が変わるたびに大きな数字が上下に跳ねると、目で追いにくいため
- 録音に関わる状態（録音中・停止待ち・保存済み・中断）では、録音状態の下に受信したパケットの数（`Packets: 1234`）を出す。音声を受け取っていることを示すため（requirements.md R2）。ファイル名は出さない
- 録音状態の下に出す補助の文字（失敗の理由・書きかけを保存したこと・受信数・未接続の理由）は、録音状態の文字の 3/4 の大きさにする。録音状態より目立たせないため。補助の文字は録音状態のすぐ下から下へ並べ、何行になっても経過時間は動かさない
- 最下段: 録音の開始と停止を切り替える大きな丸いボタンを中央に1つ置き、その下に保存先 `Recordings/NotAIRecorder/` を小さく出す。片手の親指で押せるようにするため。開始と停止を同じ位置にするのは、押し直すだけで止められるようにするため
- 保存先の表示はタップでき、タップするとそのフォルダをファイル管理アプリで開く。開くアプリは Android の標準の選び方に任せる（応えるアプリが複数あれば、Android が「常に」「1回のみ」を選べる選択画面を出す）。Android には「フォルダを開く」の決まった形が無く、アプリごとに受け付ける形が違うため、フォルダの URI（`DocumentsContract` で組み立てた `content://com.android.externalstorage.documents/document/primary:Recordings/NotAIRecorder`）を `ACTION_VIEW` で次の順に試す:
  1. 種類 `resource/folder`（ファイル管理アプリの多くが応える形）
  2. 1 に応えるアプリが無ければ、種類 `vnd.android.document/directory`（端末標準の「ファイル」が応える形）
  3. どちらにも応えるアプリが無ければ「Couldn't open the folder」と出す
- アプリが出す選択画面（`createChooser`）は使わない。その画面には「常に」が無く、毎回選ぶことになるため。そのため、フォルダを開けないのに受け付ける形を広く登録しているアプリも候補から外せない（外す指定 `EXTRA_EXCLUDE_COMPONENTS` は `createChooser` でしか効かない）
- フォルダがまだ無い（一度も録音していない）ときも、開く前に作らない。開けなければ 3 の表示になる
- 録音ボタンは、録音を始められるときは赤い丸にマイク、録音中は灰色の丸に四角、押せないときは薄い色にする。赤は配色ではなく録音の記号として使う
- 録音ボタンを押せるのは、録音を始められる状態（`connected`）と録音中だけ
- 画面の録音ボタンで止めて保存済みになったら、ファイル名のダイアログを出す（「ファイル名」）。入力欄が1つと「Save」「Cancel」。戻る操作は Cancel と同じ。ダイアログの外を触っても閉じない（入力した名前を誤って失わないため）。ダイアログが出ている間は録音ボタンを押せない
- アイコンだけのボタンには、読み上げ用に操作の名前（`Start recording`・`Stop recording`）を付ける
- 文言は英語にする

画面の配置に使う余白はステータスバー・ナビゲーションバー・切り欠きだけで、キーボードの高さを含めない。キーボードが出ても（ファイル名のダイアログなど）、経過時間・録音ボタン・保存先は動かさない。含めると画面の高さが縮み、比で置いた要素が上へ動くため。

上段は、ステータスバーのすぐ下に 8dp の余白をあけて置く。UI 画像から測った比はステータスバーを含めた上端からの値で、システムバーを除いた高さに掛けると下にずれるため。

ほかの要素の位置は UI 画像から測った比で決める。高さはシステムバーを除いた画面の高さ、縦は各要素の中心の位置（録音状態は、1行のときの中心の位置。上端はそこから1行の高さの半分だけ上に固定する）:

| 要素 | 縦の位置 |
|---|---|
| 経過時間 | 0.489 |
| 録音状態 | 0.542 |
| 録音ボタンの中心 | 0.835（直径は画面の幅の 0.156） |
| 保存先 | 0.915 |

状態ごとの割り当て:

| 内部の状態 | 上段（ドット・接続状態・電池） | 中央の録音状態 | 補助の文字 | 録音ボタン |
|---|---|---|---|---|
| 待機 | 赤・Disconnected・電池なし | Not connected | （スマホに未接続なら）Zenchord isn't connected to your phone ／（権限なしなら）Nearby devices permission is needed to connect | 押せない |
| 探している・接続している | 緑の点滅・Connecting…・電池なし | Connecting… | なし | 押せない |
| 接続済み | 緑・Connected・電池 | Ready | なし | マイク |
| 開始待ち | 緑・Connected・電池 | Starting… | なし | 押せない |
| 録音中 | 緑・Connected・電池 | ● Recording | Packets: N | 四角 |
| 停止待ち | 緑・Connected・電池 | Stopping… | Packets: N | 押せない |
| 切断（録音していないとき） | 赤・Disconnected・電池なし | Disconnected | なし | 押せない |
| 保存済み（接続したまま） | 緑・Connected・電池 | Saved | Packets: N | マイク |
| 保存済み（切断後） | 赤・Disconnected・電池なし | Saved | Packets: N | 押せない |
| 中断 | 赤・Disconnected・電池なし | Interrupted | Your recording so far has been saved.、Packets: N | 押せない |
| 失敗（接続したまま） | 緑・Connected・電池 | Recording failed | 失敗の理由。録音が残っていれば Your recording so far has been saved. | マイク |
| 失敗（未接続） | 赤・Connection failed・電池なし | Connection failed | 失敗の理由。録音が残っていれば Your recording so far has been saved. | 押せない |

- 補助の文字が複数あるときは、上の表の順に縦に並べる

失敗の理由の文言:

| 内部 | 文言 |
|---|---|
| NO_RESPONSE | No response from the earphones |
| CANNOT_SAVE | Can't save the recording. Check the free space on your phone. |
| BLUETOOTH_OFF | Bluetooth is off |
| PERMISSION_DENIED | Bluetooth permission isn't granted |
| DEVICE_NOT_FOUND | Zenchord Buds not found. Take them out of the case. |
| MULTIPLE_DEVICES | More than one Zenchord Buds found. Put the ones you aren't using back in the case. |
| CONNECT_FAILED | Couldn't connect to the Zenchord Buds |
| SERVICE_MISSING | The device found doesn't support recording |
| SUBSCRIBE_FAILED | Couldn't start receiving audio |
| MTU_TOO_SMALL | This phone can't receive the audio (MTU too small) |

### 電池の絵

残量で3段階に描き分ける。段を決める関数は core に置き、画面はその段で絵を選ぶだけにする。

| 残量 | 絵 |
|---|---|
| 90% 以上 | 満タン |
| 30〜89% | 中くらい |
| 1〜29% | 20% くらいの位置まで、赤 |
| 0・無い耳 | 絵を出さず `--` |

## フォアグラウンドサービス（app/service）

- 種類は `connectedDevice`（requirements.md R6）。`microphone` は使わない
- 画面が自動で接続を始めたとき（「画面を開いたときの自動接続」）に、画面が見えている状態から始める。Android 12 以降はバックグラウンドからフォアグラウンドサービスを始められないため（[Restrictions on starting a foreground service from the background](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)）
- 通知に状態・経過時間・停止の操作を出す。通知の停止は画面の停止と同じ経路を通る
- 状態機械はサービスが持ち、画面はサービスの状態を表示するだけにする。画面を閉じても録音は続く
- Android 17 の「バックグラウンドの音声の制限」は再生・オーディオフォーカス・音量の API が対象（[Background audio hardening](https://developer.android.com/about/versions/17/behavior-changes-17#bg-audio)）。このアプリはそれらを使わないので当たらない
- Android 17 はアプリごとのメモリの上限を設ける（[App memory limits](https://developer.android.com/about/versions/17/behavior-changes-all#app-memory-limits)）。受け取った音声をメモリに溜めず、1 ページずつ書き出す

### アプリが閉じられたとき

requirements.md R1。Android は、アプリ一覧からスワイプして閉じられると、動いているサービスに `onTaskRemoved` を知らせる。サービスはこれを状態機械へ渡す。

- 切断するかの判定は core（状態機械）に置き、サービスはその結果の状態に従うだけにする。開始待ち・録音中・停止待ちなら何もしない。それ以外なら切断して待機にし、サービスは待機になったので前面から降りて止まる
- 録音中に閉じられても録音を続けるのは、取り直しの利かない通話を、閉じる操作で失わないため。停止は通知から行う

## 診断ログ（開発用ビルドだけ）

- debug のビルドだけが診断ログをファイルへ書く。release のビルドでは書き出し先が何もしない実装になる（ビルドの種類で差し替える。release に書き出しの経路を残さない）
- 置き場はアプリ専用の内部領域（`files/diag/`）。録音1回ごとに1ファイル。取り出しは debuggable なビルドで `adb shell run-as <applicationId>` を使う（取り出しは運用担当）
- 書くもの（時刻は端末の起動からの経過ミリ秒と壁時計の両方）:
  - 状態の遷移と、その理由
  - BLE のコールバック（接続状態・GATT のステータスコード・確定した MTU・購読の結果）
  - 届いた通知の名前（`record`・`battery` など）。値は書かない
  - イヤホン側から切断されたときの、接続済みになってからの経過時間
  - 毎秒の音声パケットの受信数、通知の受信間隔の最大値、200 ms を超えた間隔の回数
  - パケットの長さ・TOC が観測と違ったものの数
  - 書き込み・同期にかかった時間の最大値、書き込みの失敗
  - 例外の型とメッセージ（メッセージに機器の識別値が入らないよう、BLE の部品を文字列にしない）
- 書かないもの: 音声、通知の中身、機器のアドレス・名前の識別部分、認証値

## 見本の画面（開発用ビルドだけ）

失敗・中断などの画面は実機で狙って出しにくいので、debug のビルドだけ、外から名前を指定した見本の状態の画面を出せるようにする。全状態の画面を実機で並べて確かめるため。

- 入口は画面を開く intent の追加情報 `demo`（文字列）。例: `adb shell am start --activity-clear-task -n io.github.nx802.notairecorder/.ui.MainActivity --es demo failed_not_found`
- `--activity-clear-task` を付けるのは、画面がすでに開いていると、付けない `am start` は今の画面を前に出すだけで、追加情報が画面に届かないため。サービスは止めないので、録音中でも録音は続く
- 一覧にある名前を指定すると、画面はサービスの状態の代わりに見本の状態を表示する。BLE の接続・録音・自動接続・権限の要求はしない。ボタン（録音ボタン・保存先・ダイアログの Save と Cancel）を押しても何も起きない
- `--es demo off`、一覧に無い名前、または指定なしで開き直すと、ふだんの表示に戻る
- 見本の一覧と入口は debug のソースセットに置く。release のソースセットには何も表示しない実装だけを置き、`demo` を付けて開いてもふだんの表示になる（release に見本の名前の一覧と見本の画面の経路を残さない）
- 全見本を順に開いて画面を撮るスクリプトは `tools/capture-demo-screens.sh`（adb の接続先と保存先のフォルダを引数で受け取る）

| 名前 | 表示する状態 |
|---|---|
| idle | 未接続 |
| idle_not_on_phone | 未接続＋Zenchord isn't connected to your phone |
| idle_permission | 未接続＋権限が必要 |
| connecting | 接続中 |
| ready | 接続済み、電池 L80 R80 |
| ready_low | 接続済み、電池 L25 R--（低い・片耳なし） |
| starting | 開始待ち |
| recording | 録音中、経過 00:02:38、受信 7900 |
| stopping | 停止待ち |
| saved | 保存済み（接続したまま） |
| rename | 保存済み＋ファイル名のダイアログ（初期値 20261130-105411） |
| disconnected | 切断 |
| interrupted | 中断、受信 120 |
| failed_not_found | 失敗（見つからない、未接続） |
| failed_cannot_save | 失敗（保存できない、接続したまま、録音あり） |
| failed_bluetooth_off | 失敗（Bluetooth オフ、未接続） |

- 見本の一覧は、録音の状態（「録音の状態遷移」）のすべての種類を1つ以上含める（探している・接続しているは、画面の表示が同じなのでどちらか一方でよい）。状態の種類が増えたら見本も足す

## 署名とビルド

- アプリ専用の署名鍵を1つ作り、実機に入れるビルドは debug・release とも同じ鍵で署名する。どこでビルドしても上書きインストールを続けられるようにするため
- 鍵はリポジトリに入れない。鍵は次の環境変数で渡す

| 環境変数 | 中身 |
|---|---|
| `ZR_KEYSTORE` | キーストアのファイルのパス |
| `ZR_KEYSTORE_PASSWORD` | キーストアのパスワード |
| `ZR_KEY_ALIAS` | 鍵の別名 |
| `ZR_KEY_PASSWORD` | 鍵のパスワード |

- 4つがそろっていれば、debug・release ともその鍵で署名する
- 1つも無ければ、debug・release とも Android の既定の debug 鍵で署名する。鍵を持たない環境でもビルドとテストが通るようにするため。この APK は、専用の鍵で署名したものの上には上書きインストールできない
- 一部だけがあるときはビルドを失敗させる（設定の漏れで、気づかずに既定の鍵で署名しないため）
- debug と release は同じ `applicationId` にする（同じ鍵なので入れ替えて上書きできる）
- 言語は Kotlin、ビルドは Gradle（Kotlin DSL）。画面は Jetpack Compose
- 依存はネットワークや解析の機能を持たないものに限る。マージ後のマニフェストの権限を確かめるテストを置く（requirements.md R6 の受け入れ条件）

## テスト

- core: JVM の単体テスト。偽物の `ZenchordLink`・メモリの `RecordingSink`・手で進める `Clock` を使う
- 音声のテストデータは合成したものだけを使う（左右で周波数の違う正弦波を、観測と同じ形式の Opus パケット（先頭バイト 0xBC: CELT・広帯域・20 ms・ステレオ・80 バイト）に符号化したもの）。合成はテストの中で行い、その手順もリポジトリに置く。実機で録った受信データはリポジトリに入れない
- 合成の符号化には Java だけで書かれた Opus の実装（Concentus）を、テストの依存としてだけ使う。アプリには入らない
- 保存したファイルの確かめには ffmpeg を使う（「Opus の復号」）。テストを動かす環境に ffmpeg が要る
- app: 権限のテスト・経過時間の表し方のテスト・見本の一覧のテストのほかは実機で確かめる（requirements.md「実機で判定する」）

## 最初の実機確認の構成

確かめたいのは、作り方の前提が崩れないか。

1. Android から認証のやり取りなしで録音できるか
2. 通常の電話や LINE の通話の最中も、イヤホンが BLE で音声を送り続け、右に相手の声が入るか

最小構成は、初期実装の最初の区切りとして作る。別の試作アプリは作らない（前提が確かめられたら、そのまま育てる）。

- 入れるもの: core の全部（通知の分解・状態機械・保存形式の書き出し）、app/ble、MediaStore への保存、1 画面（接続・録音開始・停止・状態・受信パケット数・経過時間）、フォアグラウンドサービスと通知、診断ログ
- 入れないもの: 機器を覚える・自動接続・録音の一覧・設定画面

確認の順序（判定は診断ログの毎秒の受信数と、保存したファイルを聞いて行う）:

| 順 | 操作 | 見るもの |
|---|---|---|
| A | 通話なし・アプリを前面・画面点灯で 1 分録音 | Android から録音できるか。毎秒の受信数が約 50 か |
| B | 電話の通話を始めてからアプリを開き、前面のまま 1 分録音 | 通話中も受信数が落ちないか。左に自分、右に相手の声が入るか |
| C | B を LINE の通話で | 同上 |
| D | 録音を始めてから電話アプリへ切り替えて発信・通話・終話 | アプリ切り替えと通話の開始・終了で途切れないか |
| E | 録音中に画面を消して 5 分 | 画面消灯中も受信が続くか |
| F | 録音中に着信を受けて通話 | 着信で途切れないか |

- A が通らなければ、Android からの手順（protocol.md の未確認事項）を調べ直す。実装は進めない
- B・C が通らなければ（通話中は BLE で音声が来ない、右に相手の声が入らない）、アプリの前提が崩れる。報告して要件を見直す
- D〜F が通らなければ、R7 の実現方法（`WAKE_LOCK`・省電力の除外・CDM など）を検討する。権限が増えるものは要件の変更として扱う
