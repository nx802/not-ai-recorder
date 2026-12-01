# コントリビュートのしかた

**English summary:** Thank you for your interest. Please open pull requests against the `prototype` branch, not `main` (`main` is updated only when a version is released). Build and test as described in the README, and make sure CI passes. This app must never send recordings off the device: do not add the `INTERNET` permission, analytics or ad SDKs, or any feature that uploads recordings. Do not attach recordings or device identifiers (serial numbers, MAC addresses) to issues. This is an unofficial app, not affiliated with the makers of Zenchord or Notta.

## PR を出す先

PR は `prototype` ブランチへ出してください。
`main` は公開用のブランチで、版を出すときに `prototype` から更新します。

## ビルドとテスト

必要なものとビルド・テストのしかたは、[README](README.md) の「ソースからのビルドとテスト」にあります。

```
./gradlew test :app:assembleDebug
```

PR を出すと、GitHub Actions（CI）で同じコマンドが動きます。CI が通ることを確かめてください。
イヤホンとのやり取りなど、実機でしか確かめられない変更は、PR に実機で確かめたこと（確かめていなければ、そのこと）を書いてください。

## このプロジェクトで守ること

このアプリは、録音をスマホの外へ送らないことを約束しています（[README](README.md)「権限とプライバシー」）。次の変更は受け付けません。

- `INTERNET` 権限を加える
- 解析・広告・クラッシュ報告の SDK を入れる
- 録音や利用状況をスマホの外へ送る機能を加える

## issue に貼らないもの

issue・PR・コメントは公開されます。次のものは貼らないでください。

- 録音したファイル（音声）
- 機器の識別値（イヤホンやスマホのシリアル番号・MAC アドレス）

ログを貼るときは、これらの値を伏せてください。

## 非公式のアプリです

このアプリは非公式のアプリで、Zenchord・Notta の開発元とは関係がありません。
