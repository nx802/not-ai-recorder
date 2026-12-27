# design

アプリの見た目の元絵を置く。

## アプリアイコン（v3）

- 正は `app-icon-v3.svg`（viewBox 1200x1200）。`app-icon-master.png` はこれを 1200x1200 に書き出したもの
- 書体は Parkside Regular（Adobe Fonts）。文字はアウトライン化済みの path なので、フォントファイルは要らず、同梱しない
- 背景 `#302E2F`、文字「not」は `#FFFFFF`、「ai」は `#FF6B6B`
- ランチャーでは元絵の 1.3 倍（文字幅 63.7dp/108dp、中心から最遠 32.8dp、安全範囲 半径 33dp）
- アダプティブアイコンは、SVG の 1200x1200 全体を 108dp キャンバスの中央 93.6dp に置く（見える範囲の 72dp に対して 1.3 倍）。前景は文字の path をそのまま移した VectorDrawable（`app/src/main/res/drawable/ic_launcher_foreground.xml`、93.6/1200 倍・7.2dp ずらし）、背景は色 `ic_launcher_background`
- レガシーの `ic_launcher.png`・`ic_launcher_round.png` も、文字を中心から 1.3 倍にして各密度で書き出す。背景 `#302E2F` は全面のまま（丸は全径の円で切り抜く）
