#!/usr/bin/env bash
# 開発用ビルドの見本の画面（docs/design.md「見本の画面」）を順に開いて撮り、PC 側のフォルダへ保存する。
# ImageMagick の montage があれば、並べた一覧画像 all.png も作る。
#
# 使い方: tools/capture-demo-screens.sh <adb の接続先> <保存先のフォルダ>
#   <adb の接続先>  adb -s に渡す値（adb devices に出るシリアル、または ホスト:ポート）
# 端末には開発用ビルドを入れておく。最後に --es demo off で開き直し、ふだんの表示に戻す。
set -euo pipefail

if [ $# -ne 2 ]; then
  echo "使い方: $0 <adb の接続先> <保存先のフォルダ>" >&2
  exit 2
fi
target=$1
out=$2

component=io.github.nx802.zenchordrecorder/.ui.MainActivity
# 並びは app/src/debug の DemoScreens の一覧と同じにする
demos=(
  idle idle_not_on_phone idle_permission connecting
  ready ready_low starting recording
  stopping saved rename disconnected
  interrupted failed_not_found failed_cannot_save failed_bluetooth_off
)
# 開いてから描き終わるまで待つ秒数
wait_seconds=${WAIT_SECONDS:-2}

adb_() { adb -s "$target" "$@"; }

open_demo() {
  # 画面がすでに開いていても追加情報が届くよう、タスクを作り直して開く
  adb_ shell am start --activity-clear-task -n "$component" --es demo "$1" >/dev/null
}

mkdir -p "$out"
files=()
for name in "${demos[@]}"; do
  open_demo "$name"
  sleep "$wait_seconds"
  adb_ exec-out screencap -p >"$out/$name.png"
  files+=("$out/$name.png")
  echo "保存しました: $out/$name.png"
done

open_demo off

if command -v montage >/dev/null 2>&1; then
  montage -label '%t' -pointsize 28 "${files[@]}" -tile 4x -geometry 360x+8+8 -background '#202020' -fill white "$out/all.png"
  echo "一覧を保存しました: $out/all.png"
else
  echo "montage（ImageMagick）が無いため、一覧画像は作りません。"
fi
