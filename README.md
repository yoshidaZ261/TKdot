# TKdot

Android 向けのシンプルなドット絵エディタです。

## 機能

- 8×8 / 16×16 / 32×32 / 64×64 のキャンバス
- ペン、消しゴム、塗りつぶし、スポイト
- 1ストローク単位の Undo / Redo（最大100回）
- 標準パレット、透明色、任意の HEX カラー（RGB / ARGB）
- 矩形範囲の選択・コピー・貼り付け（アプリ内クリップボード）
- 1〜8倍のズーム、移動ツール、グリッド切り替え
- 透過PNGを原寸で保存（Android のファイル選択画面を使用）
- 最新のキャンバスを端末内に自動保存

### 使い方

範囲選択ツールでドラッグして矩形を指定し、コピーを押します。範囲未選択の場合はキャンバス全体をコピーします。貼り付けを選んで配置先の左上をタップします。透明ドットもコピーされ、右・下端からはみ出した分は切り取られます。

キャンバスサイズを変更すると左上を基準に内容が保たれます。縮小時に切り取られた絵は Undo で復元できます。Undo / Redo の履歴と選択・クリップボードはアプリ内セッションでのみ保持されます。

64×64 などの細かい描画にはズームと移動ツールを使用してください。PNGの保存サイズはキャンバスと同じです。

## 構成

- Kotlin / Jetpack Compose / Material 3
- single Activity + ViewModel
- Kotlin DSL / Version Catalog / Gradle 9.1 / Android Gradle Plugin 9.0
- 描画操作・履歴管理のコアは Android 非依存
- minSdk 26 / compileSdk 36 / targetSdk 36

## ビルド

JDK 17 と Android SDK 36 を用意し、Android Studio で開くか次を実行します。

```sh
./gradlew testDebugUnitTest assembleDebug
```

GitHub Actions の Android CI では、単体テストと debug APK の生成を行います。成功した run の Artifacts から APK を取得できます。CI のデバッグ署名はランナーごとに変わる可能性があるため、更新インストールには同じ署名鍵が必要です。以下の配布用署名・自動デプロイはSecretsの登録後に有効になります。

## 共通APK配布

配布ページ: https://ai-twitter-dist.pages.dev

- PRでは単体テスト・debug APK・署名なしreleaseビルドを検証。本番ブランチでは配布用Secretsが揃った場合だけ固定署名でrelease APKを作り、署名検証後にR2へアップロードする。
- AppDistributionの手順に従って、このアプリの署名鍵とCloudflare Secretsを登録する。旧版と更新互換性が必要な場合は既存の署名鍵を再利用する。別の鍵で署名すると上書きインストールできない。
- 配布ページはURLを知っている人がアクセスできる。秘密情報や非公開教材などをAPKに同梱しない。
