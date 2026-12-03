# 白紙の地図 (WhiteMap)

**地図アプリなのに、真っ白。** 歩いたところだけが道になり、あなただけの地図ができていく Android アプリです。

| はじめは真っ白 | 歩いた道が地図になる（よく通る道ほど濃い） |
|---|---|
| <img src="docs/screenshot-empty.png" width="280"> | <img src="docs/screenshot-roads.png" width="280"> |

| 日記：日ごとの記録と一言メモ | 日記：その日の道 |
|---|---|
| <img src="docs/screenshot-diary.png" width="280"> | <img src="docs/screenshot-day.png" width="280"> |

## できること

- **道をつくる**: ボタンを押して出かけると、通ったところに黒い線で道が描かれます。画面を消していても記録を続けます（通知から停止も可能）。
- **よく通る道ほど濃く**: 同じ道を何度も歩くと、その道はだんだん濃く・少し太くなります（1回 → 濃いグレー、4回以上 → 真っ黒）。
- **目印を書きこむ**: 地図を長押しすると、その場所に名前つきの目印を置けます。目印をタップすると名前の変更・削除ができます。
- **地図を眺める**: 2本指で拡大・縮小／移動、2本指をひねると回転、ダブルタップで拡大。回したときは右上の矢印を押すと北が上に戻ります。右下のボタンで現在地に戻って追従します。
- **日記**: 右上の本のボタンで、記録のある日の一覧（その日の道の形・距離・時間）が開きます。日を選ぶと、その日に歩いた道だけが黒く表示され、ほかの日の道は薄く残ります（白丸が出発、黒丸が到着）。「‹ ›」で前後の日へ。日付は端末のタイムゾーンで区切り、日付をまたいだ旅は両方の日に分かれます。
- **一言メモ**: 日記で日を開いたとき、カードの下の「一言メモを書く」を押すと、その日にひとこと（80 文字まで）残せます。メモは日記の一覧にも出ます。空にして保存すると消えます。GPX の書き出し・読みこみにもメモが含まれます。
- **記録のまとめ**: これまでに描いた道の総延長、旅の回数、目印の数を表示します。
- **書き出し・読みこみ**: メニューから GPX ファイルとして保存でき（他の地図アプリや GIS ソフトで開けます）、GPX ファイルから道と目印を読みこむこともできます。機種変更や入れ直しのときの控えになります。同じファイルを 2 回読みこんでも二重にはなりません。
- **すべて端末内**: 地図タイルも外部サービスも使いません。ネット接続・API キー・Google Play 開発者サービス不要で、記録は端末の中だけに保存されます。

## APK の入手方法

### ダウンロード（Android Studio 不要）
スマホのブラウザで次のリンクを開くと、最新の APK がそのままダウンロードされます（GitHub へのログインは不要です）。

**https://github.com/ki02yosehu-stack/whitemap/releases/latest/download/whitemap.apk**

ダウンロードした `whitemap.apk` を開いてインストールします（「提供元不明のアプリ」の許可が必要です）。過去のビルドは [Releases](https://github.com/ki02yosehu-stack/whitemap/releases) にあります。

### 更新のしかた
上のリンクから新しい `whitemap.apk` をそのままインストールすれば上書き更新され、記録は残ります（0.2.0 以降どうし）。0.4.0 では日記のメモを入れる場所が増えましたが、更新した最初の起動でいまの記録はそのまま新しい形式に引き継がれます。念のため、更新の前にメニューの「GPXで書き出す」で控えを取っておくと安心です。

> **バージョン 0.1.0 から更新するときだけ**は上書きできません（当時はビルドのたびに署名が変わっていたため）。記録を残すには次の順で:
> 1. いまのアプリで、メニュー →「GPXで書き出す」でファイルを保存する
> 2. アプリをアンインストールする
> 3. 新しい APK をインストールする
> 4. メニュー →「GPXから読みこむ」で 1. のファイルを選ぶ
>
> バージョンはメニュー →「使いかた」の一番下で確認できます（表示がなければ 0.1.0 です）。

> 署名の鍵（`app/whitemap.keystore`）は、どこでビルドしても同じ署名になるようリポジトリに入れてあり、公開されています。Google Play などで配布する場合は、非公開の鍵を作って `app/build.gradle.kts` の `signingConfigs` を差し替えてください。

### 手元でビルド
Android Studio でこのフォルダを開いて実行するか、Android SDK を入れた環境で:

```sh
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug         # 接続中の端末へインストール
./gradlew testDebugUnitTest    # テスト（app/build/outputs/render/ に画面のPNGも出力）
```

## Google Play 版

Google Play でも公開する準備をしています（公開の手順は [docs/play/README.md](docs/play/README.md)）。

- Play 版はパッケージ名が `com.ki02yosehu.whitemap`、署名も GitHub 版とは別なので、**別のアプリとして入ります**。GitHub 版の上から Play 版で上書きすることはできません。
- GitHub 版の配布（上のリンクの `whitemap.apk`、上書き更新）は、これまでどおり続けます。
- [プライバシーポリシー](https://ki02yosehu-stack.github.io/whitemap/privacy-policy.html)（`docs/privacy-policy.html`）

### GitHub 版から Play 版に移るとき
署名がちがうので上書きはできませんが、次の順にすると道・目印・日記のメモを引き継げます。
1. GitHub 版で、メニュー →「GPXで書き出す」でファイルを保存する
2. GitHub 版をアンインストールする
3. Google Play から「白紙の地図」を入れる
4. Play 版で、メニュー →「GPXから読みこむ」で 1. のファイルを選ぶ

### ビルドの分け方（開発者向け）
ビルドは GitHub 版（`github`）と Play 版（`play`）の 2 つに分かれています。

```sh
./gradlew assembleGithubRelease     # GitHub 版 APK: app/build/outputs/apk/github/release/app-github-release.apk
./gradlew bundlePlayRelease         # Play 版 AAB:   app/build/outputs/bundle/playRelease/app-play-release.aab
./gradlew installGithubDebug        # 接続中の端末へインストール（GitHub 版）
./gradlew testGithubDebugUnitTest   # テスト（app/build/outputs/render/ と store-screenshots/ に画面の PNG も出力）
```

上の「手元でビルド」の `assembleDebug` は両方の版を作り、APK は `app/build/outputs/apk/github/debug/` と `.../play/debug/` に出ます（`installDebug` は `installGithubDebug` に変わりました）。
Play 版の署名に使うアップロード鍵はリポジトリに入れず、環境変数か GitHub Secrets から読みます。鍵がない環境では、Play 版だけ署名なしで作られます。

## しくみ

| 部分 | ファイル |
|---|---|
| 位置情報の記録（フォアグラウンドサービス） | `location/TrackingService.kt` |
| 記録する位置の選別（誤差の大きい点・跳びを除去） | `location/LocationFilter.kt` |
| 位置情報の取得（`LocationManager` を直接使用、Play 開発者サービス非依存） | `location/LocationUpdates.kt` |
| 保存（Room: 旅 / 地点 / 目印 / 日記のメモ。保存形式を変えるときは自動移行で記録を引き継ぐ） | `data/` |
| 緯度経度 → 局所平面座標（メートル）への変換、道の区切り判定 | `util/Geo.kt`, `util/TrackGeometry.kt` |
| 白い地図の描画（Compose Canvas。黒の単線、通った回数ごとに濃さ・太さを変える） | `ui/WhiteMapCanvas.kt` |
| 描画を軽くする工夫（縮尺に応じた間引き・区画ごとの描画） | `util/RoadLayers.kt` |
| 画面（ボタン、目印ダイアログ、権限、GPX 書き出し） | `ui/MapScreen.kt` |
| 日記（日ごとのまとめ / 一覧画面） | `util/Diary.kt`, `ui/DiaryScreen.kt` |
| 地図の視点（移動・拡大・回転）とジェスチャー | `ui/MapCamera.kt`, `ui/MapGestures.kt` |

- 道は黒の単線で、拡大・縮小しても画面上の太さは変わりません。色と太さは `ui/WhiteMapCanvas.kt` の `RoadStyle` で変えられます。
- 「何回通ったか」は、地図を 8m のマス目に区切り、道の向きごとに数えています（`util/TrackGeometry.kt`）。
  - GPS は毎回数 m ずれるので、通った点のまわりのマスにも印をつけ、少しずれても同じ道として数えます。
  - 道の向きも見るので、交差点で横切っただけの道は濃くなりません。
  - 別の旅で来たとき、または同じ旅でもいったん離れて 90 秒以上たってから戻ってきたとき（行って帰ってきた道など）に 1 回と数えます。立ち止まっていたり GPS がふらついたりしても回数は増えません。
  - 何度も通った道は、毎回のずれを平均して 1 本の線にまとめて描きます。
- 電車や車でも記録できます。
  - 続けて取れた 2 点は、300m 以内か、2 分以内に取れていれば線でつなぎます。速く動いていると数秒で数百 m 進むので、距離だけでは区切りません。2 分より長く位置が取れなかった区間は、まっすぐ結ばずに空けておきます。
  - 位置の誤差は、ふだんは 40m まで、時速 18km 以上で動いているときは 120m まで受け入れます（車内は GPS の電波が弱く、誤差が大きくなりやすいため）。
  - 時速 430km 相当を超える跳びは GPS の誤りとして捨てます。

- 動作を軽くするために:
  - 記録中に点が増えても、地図の組み立て直しは 5 秒に 1 回までにまとめます（裏のスレッドで行います）。
  - 道は 250m〜の区画に分けておき、画面に入っている区画だけを描きます。縮小しているときは、画面上で 1px に満たない曲がりを省いた線を描きます（`util/RoadLayers.kt`）。
  - 1 か月分（7 万点）の記録で、道の組み立てが約 160ms → 約 80ms、縮小表示で 1 フレームに描く点が 8.7 万 → 0.6〜1.5 万になりました（PC 上の計測。`bench/MonthBenchmark.kt`）。

## 動作環境
- Android 8.0 (API 26) 以上
- 権限: 位置情報（正確な位置）、通知（記録中の表示）

## 今後のアイデア
- 歩いた範囲を「霧が晴れる」ように塗る表示
- 目印にメモや写真を添付
- 地図の画像書き出し・共有
- 自転車・電車など移動手段ごとの記録
