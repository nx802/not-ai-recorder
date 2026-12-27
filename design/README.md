# design

アプリの見た目の元絵を置く。

## アプリアイコン（v3）

- 正は `app-icon-v3.svg`（viewBox 1200x1200）。`app-icon-master.png` はこれを 1200x1200 に書き出したもの
- 書体は Parkside Regular（Adobe Fonts）。文字はアウトライン化済みの path なので、フォントファイルは要らず、同梱しない
- 背景 `#302E2F`、文字「not」は `#FFFFFF`、「ai」は `#FF6B6B`
- アダプティブアイコンは、SVG の 1200x1200 全体を 108dp キャンバスの中央 72dp（見える範囲）に置く。前景は文字の path をそのまま移した VectorDrawable（`app/src/main/res/drawable/ic_launcher_foreground.xml`、72/1200 倍・18dp ずらし）、背景は色 `ic_launcher_background`
