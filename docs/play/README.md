# Google Play で公開する手順

「白紙の地図」を Google Play で公開するまでに、**あなたがやること**を順番に並べました。
アプリ側の準備（Play 版のビルド、プライバシーポリシー、掲載用の文章と画像、Play Console の答えの下書き）はできています。

> Play の条件は変わることがあります。この手順書の数字は **2026 年 12 月時点の公式ヘルプ** で確かめたものです。
> 進める前に、リンク先の公式ページで最新の条件を確かめてください。

## このフォルダの中身

| ファイル | 中身 |
|---|---|
| `README.md` | この手順書 |
| `listing.md` | ストア掲載の文章（アプリ名・簡単な説明・詳しい説明。日本語と英語） |
| `console-answers.md` | Play Console で答える内容の下書き（データ セーフティ、レーティング、フォアグラウンド サービスの申告など） |
| `icon-512.png` | アプリのアイコン（512×512） |
| `feature-graphic.png` / `feature-graphic-en.png` | フィーチャー グラフィック（1024×500。日本語版と英語版） |
| `screenshots/` | スマホのスクリーンショット 5 枚（1233×2400） |
| `source/` | アイコン・フィーチャー グラフィック・スクリーンショットを作りなおすときの元ファイル（スクリーンショットは `app/src/test/.../ui/StoreScreenshotTests.kt` で撮り、`source/screenshots.py` でコピー） |

## GitHub 版と Play 版のちがい

| | GitHub 版 | Google Play 版 |
|---|---|---|
| パッケージ名 | `com.whitemap.app` | `com.ki02yosehu.whitemap`（**公開後は変えられない**） |
| 署名 | リポジトリの `app/whitemap.keystore`（公開されている鍵） | 非公開の**アップロード鍵**で署名して Play に上げ、Play が自分の鍵で署名しなおして配る（Play アプリ署名） |
| ファイル | `whitemap.apk` | `whitemap-play.aab` |
| 作るコマンド | `./gradlew assembleGithubRelease` | `./gradlew bundlePlayRelease` |

アプリの中身・名前・アイコンは同じです。パッケージ名と署名がちがうので、**2 つは別のアプリとして扱われます**（同じスマホに両方入れることもできます）。

GitHub Actions は、デフォルトのブランチに push するたびに、これまでどおり Releases に `whitemap.apk` を出します。アップロード鍵を Secrets に登録すると、同じリリースに次のファイルも添付されます。

- `whitemap-play.aab` … Play Console に上げるファイル
- `whitemap-play-mapping.txt` … R8 の対応表（Play 版）。AAB の中にも入っているので通常は自動で使われますが、Play Console の「Android Vitals」→「難読化解除ファイル」から手で上げることもできます
- `whitemap-mapping.txt` … GitHub 版の対応表（GitHub 版のクラッシュのログを読むとき用）

---

## 1. アップロード鍵を GitHub Secrets に登録する

Claude から受け取った次のファイルを使います。

- `whitemap-play-upload.jks` … アップロード鍵（鍵ファイル）
- `whitemap-play-upload.jks.base64.txt` … 鍵ファイルを文字にしたもの（Secrets に貼る用）
- `secrets.env` … パスワードと鍵の名前（エイリアス）

**この 3 つはリポジトリに入れないでください。** パスワード管理アプリや、自分だけが見られる場所に保管します。

1. ブラウザで https://github.com/ki02yosehu-stack/whitemap を開く
2. 上の「**Settings**」→ 左の「**Secrets and variables**」→「**Actions**」
3. 「**New repository secret**」を押して、次の 4 つを 1 つずつ登録する

   | Name | Secret に入れるもの |
   |---|---|
   | `PLAY_UPLOAD_KEYSTORE_BASE64` | `whitemap-play-upload.jks.base64.txt` の中身をすべて（1 行の長い文字列） |
   | `PLAY_UPLOAD_KEYSTORE_PASSWORD` | `secrets.env` の `PLAY_UPLOAD_KEYSTORE_PASSWORD=` の右側 |
   | `PLAY_UPLOAD_KEY_ALIAS` | `upload` |
   | `PLAY_UPLOAD_KEY_PASSWORD` | `secrets.env` の `PLAY_UPLOAD_KEY_PASSWORD=` の右側（上のパスワードと同じ） |

4. 次にデフォルトのブランチへ push すると、Releases に `whitemap-play.aab` が付くようになります。
   （Actions のページで「Run workflow」を押して手で動かすこともできますが、Releases に出すのは push のときだけです。手で動かしたときは、その実行の「Artifacts」の `whitemap-play` から落とせます）

> **鍵をなくしたら**：この鍵は「アップロード鍵」で、実際にスマホに配られるアプリの署名は Google が持つ「アプリ署名鍵」で行われます（Play アプリ署名）。
> そのため、アップロード鍵をなくしたり漏れたりしても、Play Console の「アプリの完全性」→「アプリ署名」から**アップロード鍵のリセットをリクエスト**すれば、新しい鍵に替えられます（新しい鍵の証明書を PEM で書き出して送ります。切り替わるまで数日かかります）。
> ただし面倒なので、なくさないように保管してください。

手元のパソコンで Play 版を署名つきで作りたいときは、環境変数を入れてからビルドします。

```bash
export PLAY_UPLOAD_KEYSTORE_FILE=/path/to/whitemap-play-upload.jks
export PLAY_UPLOAD_KEYSTORE_PASSWORD=（パスワード）
export PLAY_UPLOAD_KEY_ALIAS=upload
export PLAY_UPLOAD_KEY_PASSWORD=（パスワード）
./gradlew bundlePlayRelease   # app/build/outputs/bundle/playRelease/app-play-release.aab
```

鍵がない環境では、Play 版は署名なしで作られ、ほかのビルド（GitHub 版など）は普通に通ります。

## 2. プライバシーポリシーを公開する（GitHub Pages）

プライバシーポリシーは `docs/privacy-policy.html` にあります。GitHub Pages で公開すると、Play Console に入れる URL ができます。

1. この作業のブランチを、デフォルトのブランチ（`ccr-9c485ff6-dpr7iq`）にマージしておく（Pages はデフォルトのブランチの `docs/` から公開するため）
2. ブラウザで https://github.com/ki02yosehu-stack/whitemap を開き、「**Settings**」→ 左の「**Pages**」
3. 「Build and deployment」の「Source」で「**Deploy from a branch**」を選ぶ
4. 「Branch」で **`ccr-9c485ff6-dpr7iq`** と **`/docs`** を選んで「**Save**」
5. 1〜2 分待って、次の URL が開けることを確かめる

   **https://ki02yosehu-stack.github.io/whitemap/privacy-policy.html**

> 連絡先のメールアドレスが決まったら、`docs/privacy-policy.html` の「お問い合わせ」（日本語）と「Contact」（英語）の 2 か所の「（未定）」「(to be added)」を書きかえて push してください。Pages も自動で更新されます。

## 3. Google Play の開発者アカウントを作る

1. https://play.google.com/console/signup を開き、Google アカウントでログイン
2. アカウントの種類で「**個人**」を選ぶ（会社として出すなら「組織」。組織は D-U-N-S 番号が必要）
3. 登録料（**25 米ドル、1 回だけ**）を払う
4. 本人確認（氏名・住所・身分証）、電話番号とメールの確認をする
5. 案内が出たら、Android のスマホに「Play Console」アプリを入れて、端末の確認をする

確認が終わるまで、数日かかることがあります。

> 開発者アカウントの「デベロッパーの連絡先メールアドレス」はストアで公開されます。公開してよいアドレスを使ってください（決まったら `listing.md` の表と、プライバシーポリシーにも同じアドレスを入れる）。

## 4. アプリを作って、ストアの情報を入れる

1. Play Console の「**アプリを作成**」
   - アプリ名：`白紙の地図`
   - デフォルトの言語：日本語 – ja-JP
   - アプリ / ゲーム：アプリ
   - 無料 / 有料：無料（**あとから有料には変えられない**）
   - 宣言（デベロッパー プログラム ポリシー、米国輸出法）にチェック
2. 「**ストアでの表示**」→「**メインのストアの掲載情報**」に、`listing.md` の文章と、このフォルダの画像を入れる
   - 英語版は「翻訳を管理」→ 英語 – en-US を追加して、`listing.md` の English の文章と `feature-graphic-en.png` を入れる
3. 「**ストアの設定**」でカテゴリ（アプリ →「地図＆ナビ」）と連絡先メールアドレスを入れる
4. 「**アプリのコンテンツ**」の各項目に、`console-answers.md` のとおり答える
   - プライバシー ポリシー（2. の URL）、アプリへのアクセス、広告、コンテンツのレーティング、ターゲット ユーザー、データ セーフティ、政府のアプリ、金融機能、健康、広告 ID
   - **フォアグラウンド サービスの権限** の申告は、AAB を初めて上げたあとに出てきます。説明文と動画の撮り方は `console-answers.md` にあります。動画は先に撮って、YouTube の限定公開などにしておくと早いです

## 5. クローズド テスト（12 人以上で 14 日間）

公式：[新しい個人デベロッパー アカウントのアプリのテスト要件](https://support.google.com/googleplay/android-developer/answer/14151465)

2023 年 11 月 13 日より後に作った**個人**アカウントは、製品版（だれでも入れられる公開）の前に、**12 人以上のテスターが、14 日間続けてオプトインしているクローズド テスト**が必要です。オープン テストや内部テストは数に入りません。

1. テスターを集める
   - Google グループ（groups.google.com）を 1 つ作ってテスターに入ってもらうか、テスターの Gmail アドレスを集める。**余裕をもって 15 人くらい**いると安心です（途中で抜ける人がいると 14 日が数えなおしになるため）
   - テスターは、Play ストアに使っている Google アカウントで参加する必要があります
2. AAB を用意する
   - Releases の最新版から `whitemap-play.aab` をダウンロードする（1. で Secrets を登録したあとの push で作られたもの）
3. Play Console の「**テストとリリース**」→「**テスト**」→「**クローズド テスト**」→ トラック（「Alpha」など）を開く
   - 「テスター」タブで、1. の Google グループかメールのリストを登録し、「フィードバックの URL かメールアドレス」を入れて保存
   - 「リリースを作成」→ 初回は **Play アプリ署名** の案内が出るので、「Google が生成したアプリ署名鍵を使用」のまま進める
   - `whitemap-play.aab` を上げる → リリース名（例：`0.4.0`）とリリースノートを書いて、審査に送る
4. 審査が通ったら（数時間〜数日）、「テスター」タブの「**ウェブで参加**」のリンクをテスターに送る
   - テスターはリンクを開いて「テスターになる」を押し、Play ストアからインストールする。**14 日間、テスターをやめないでもらう**（アンインストールはしないでもらうのが安全）
5. 14 日たつまで、テスターの感想を聞いて直すところがあれば直す
   - 新しい版を上げるときは、`app/build.gradle.kts` の **`versionCode` を 1 つ以上増やす**必要があります（同じ versionCode の AAB は 2 回上げられません）

## 6. 製品版へのアクセスを申請して、公開する

1. 14 日たち、12 人以上がオプトインしたままなら、Play Console の「ダッシュボード」に「**製品版へのアクセスを申請**」が出る
2. テストについての質問（テスターの集め方、もらった感想、直したところ、アプリの対象ユーザーなど）に答えて送る。審査は通常 7 日以内（もっとかかることもある）
3. 許可が出たら、「**テストとリリース**」→「**製品版**」→「リリースを作成」→ クローズド テストで使った版を「ライブラリから追加」するか、新しい AAB を上げる
4. 「国 / 地域」タブで配る国を選ぶ（例：日本だけ、またはすべての国）
5. 審査に送る → 通ると Play ストアに公開される

公開後に Play の URL は `https://play.google.com/store/apps/details?id=com.ki02yosehu.whitemap` になります。

---

## GitHub 版から Play 版に移るには（利用者向け）

GitHub 版と Play 版は**署名がちがう**ので、Play 版で上書きすることはできません。次の順にすると、**道・目印・日記のメモ**を引き継げます。

1. GitHub 版のアプリで、メニュー →「**GPXで書き出す**」でファイルを保存する（Google ドライブやダウンロードなど、あとで見つけられる場所に）
2. GitHub 版のアプリを**アンインストール**する
3. Google Play から「白紙の地図」を入れる
4. Play 版のアプリで、メニュー →「**GPXから読みこむ**」で 1. のファイルを選ぶ

- 地図の表示位置（拡大・回転のぐあい）は引き継がれません。
- パッケージ名がちがうので、2. の前に 3. をしても大丈夫です（両方並べて入れておけます）。書き出したファイルを確実に読みこめたのを確かめてから GitHub 版を消すと、より安心です。
- 同じファイルを 2 回読みこんでも、道が二重になることはありません。

> 上の案内は、Play 版を公開するときに README の「Google Play 版」の節にも書いてあります。
