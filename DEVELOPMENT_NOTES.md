# DEVELOPMENT_NOTES — Liquid Launcher 開発記録

新しい会話の Claude (または開発者) が、このファイルとソースコードだけで現状を把握して作業を引き継げるようにまとめた開発記録です。
**コードを変更したら、このファイルの該当箇所 (特に「修正履歴」「既知の不具合」「今後の予定」) も必ず更新してください。**

最終更新: 2026-10-24 (パフォーマンス最適化とクリアアイコン修正を含む版)

---

## 1. プロジェクト概要

- **目的**: iOS 27 のホーム画面 (Liquid Glass デザイン) を基準にした Android 用ホームアプリ (ランチャー)。
- **ユーザーの要望 (原文の要点)**:
  1. 「iOS 27 を基準とした Android 向けランチャーを作成。設定等も全て盛り込む」
  2. 「描画品質・使用感を維持したまま」、Liquid Glass のクリアを透明かつ高解像度に、静止時/非表示時の描画停止、
     操作中は端末の最高リフレッシュレート、クリアアイコン消失の修正、CPU/GPU/メモリ/電池の最適化。
     **品質・アニメーション・操作感・既存機能を犠牲にする軽量化は禁止。**
- **アプリ名**: Liquid Launcher (設定アプリ側の表示名: Launcher Settings / ランチャー設定)
- **パッケージ**: `com.aa.launcher` (debug ビルドは `com.aa.launcher.debug`)。Dynamic Island 版は `com.aa.launcher.island` (debug は `com.aa.launcher.island.debug`)。
  Dev-Dev 版は `com.aa.launcher.devdev` (debug は `com.aa.launcher.devdev.debug`)
- **3 つの版 (product flavor `edition`)**: `standard` (標準版、既定)、`island` (Dynamic Island 版、6.12)、`devdev` (Dev-Dev 版、6.13。描画と動きの改良を試す開発用の版。
  公開版には含めない)。1 つのコードから作り、違いは `BuildConfig.DYNAMIC_ISLAND` / `BuildConfig.DEV_DEV` と `app/src/<版>/res` (アプリ名) だけ。
  タスク名は `assembleStandardDebug` / `assembleIslandDebug` / `assembleDevdevDebug` など、APK は `app/build/outputs/apk/<版>/<debug|release>/`
- **リポジトリ**: `Plpp555/liquid-OS-Android-launcher` (公開、MIT License。2026-10-29 に `Plpp555/-aa` から名前を変更、古い URL は GitHub が転送する)。`main` が公開版。作業は `main` から作ったブランチで行い、Pull Request で `main` に入れる (PR #1 で初版を main にマージ)
- **言語**: UI は英語 (既定) と日本語。コードのコメントは日本語。ユーザーとのやり取りも日本語。

## 2. 開発方針 (必ず守ること)

1. **品質を下げる軽量化はしない**。描画品質・アニメーション・操作感・既存機能はそのまま。最適化は「同じ見た目で無駄を省く」方向だけ。
2. **静止中は何も計算・再描画しない**。動いているもの (スクロール・アニメーション・時計の秒表示など) だけが処理を使う。
3. **見えていない画面は止める** (非表示ページ・他のアプリ使用中)。
4. **操作中・アニメーション中は端末の最高リフレッシュレート**。60fps などの固定上限は設けない。
5. 既定値の見た目は変えない (例: Liquid Glass の既定 0.3 は従来と同じ見た目になるようにカーブを合わせてある)。
6. 変更したら **CI でビルド** → **エミュレータのスモークテストでスクリーンショット確認**。クラッシュがないことを確認してから完了とする。
7. 文字列は必ず英語 (`values/strings.xml`) と日本語 (`values-ja/strings.xml`) の両方に追加し、`python3 tools/check_strings.py` で確認。
8. **Android 6.0 (API 23) 以降で動くこと**。新しい API は `SDK_INT` で分岐し、古い端末では同等の代替か機能を出さない (6.10 参照)。描画方式・最適化は全バージョン共通。
9. コミットメッセージは英語。末尾に Co-Authored-By / Claude-Session の行 (システムの指示に従う)。モデル名をリポジトリ内に書かない。
10. **アプリに表示する文字に「iOS」「Siri」「Apple」「iPhone」などの他社の名前を使わない** (ユーザーの指示、2026-12)。
    文字列のキー名 (`siri_suggestions` など) は表示されないので既存のまま。LICENSE (MIT) と著作権表示、THIRD_PARTY_NOTICES はそのまま維持する。

## 3. 作業の始め方 (新しいセッション向け)

### 3.1 ビルド環境の制約
- このクラウド環境では `dl.google.com` / `maven.google.com` (Google Maven) にアクセスできないことがある。
  その場合 **ローカルでは AGP ビルド不可**。ビルドはすべて GitHub Actions で行う。
  (ユーザーが環境のネットワーク許可に `dl.google.com` と `maven.google.com` を追加すればローカルでも可能)
- Maven Central と GitHub (github.com / api.github.com) には接続できる。
- ローカルで構文だけ確認したい場合: GitHub Releases から `kotlin-compiler-2.2.21.zip` を取得し、
  `kotlinc $(find app/src/main/java -name '*.kt')` を実行して `syntax|expecting|unexpected` を grep する
  (クラスパスがないので未解決参照エラーは無視する)。

### 3.2 CI (GitHub Actions)
| ワークフロー | トリガー | 内容 |
| --- | --- | --- |
| `.github/workflows/android.yml` (Android CI) | すべての push / PR / 手動 | 両方の版の `assembleRelease` と `lintStandardDebug lintIslandDebug` (NewApi のみ) で確認するだけ (APK は置かない) |
| `.github/workflows/android-debug.yml` (Android CI (debug)) | すべての push / PR / 手動 | テスト版 `assembleDebug` を Artifact にアップロード: 標準版 `liquid-launcher-test-build` (com.aa.launcher.debug)、Dynamic Island 版 `liquid-launcher-island-test-build` (com.aa.launcher.island.debug)、Dev-Dev 版 `liquid-launcher-devdev-test-build` (com.aa.launcher.devdev.debug)。開発用の鍵 |
| `.github/workflows/release.yml` (Release) | `v*.*.*` のタグの push、または手動実行 (バージョンを指定。タグは自動で作る) | 非公開の鍵で署名した release APK を 2 つ (`LiquidLauncher-<版>.apk` = 標準版、`LiquidLauncherIsland-<版>.apk` = Dynamic Island 版。v1.1.0〜) を `LiquidLauncher-<版>.apk` として GitHub Releases に公開 (本文は CHANGELOG.md の該当節 + SHA-256 + 署名証明書)。Secrets がない・開発用の鍵で署名されていたら失敗する |
| `.github/workflows/emulator-smoke.yml` (Emulator smoke test) | PR / 手動 | API 34 エミュレータ (pixel_6, 1080x2400) で `smoke.sh` と `smoke2.sh`、API 23 (Android 6.0) で `smoke_legacy.sh`、タブレット/折りたたみで `smoke_wide.sh`、Island 版 (`flavor: island`) で `smoke_island.sh` (pixel_6 API 34・API 23・pixel_tablet)、Dev-Dev 版 (`flavor: devdev`) で `smoke.sh` (API 34) と `smoke_legacy.sh` (API 23) を別ジョブで実行 |

- 実行状況は `curl -s https://api.github.com/repos/Plpp555/liquid-OS-Android-launcher/actions/runs?branch=<ブランチ>` で取得できる (公開リポジトリなので認証不要)。
- 待機は `until ...; do sleep 30; done` を `run_in_background` で実行するのが良い (フォアグラウンドの sleep は不可)。
- ジョブログは GitHub MCP の `get_job_logs(job_id, return_content=true, tail_lines=3000)` で取得。
  大きいログは自動的にファイルへ保存されるので、`python3 tools/extract_smoke_log.py <ファイル> <出力dir>` で
  スクリーンショット (JPEG) と画面テキストを取り出し、`montage a.jpg b.jpg -tile 4x1 -geometry +4+4 sheet.jpg` で並べて Read ツールで見る。
- Artifact の直接ダウンロードや注釈 (annotation) 経由の画像取得はできない (前者はプロキシで遮断、後者は 4KB で切り詰め)。

### 3.3 スモークテスト (`.github/scripts/`)
- `smoke_lib.sh`: 共通関数。`shot` (スクショを base64 でログに出力)、`find_text`/`tap_text`/`long_press_text` (uiautomator のダンプで文字列を探してタップ)、
  `drag_to` (`input motionevent` で 0.9 秒押す → 10 段階で移動 → 目的地で 1.2 秒止まって離す)、
  `hold_then_drag` (`input motionevent` で 1.2 秒押したまま → 動かす → 離す前に "Done" の有無で `HOLD_DRAG ...: drag started / no drag` を出力)、`setup_app` (インストール、ホーム設定、Pixel Launcher 無効化、初回起動)、`print_logs`。
- `smoke.sh`: 初回案内 → ホーム → 今日の表示 → App ライブラリ → Spotlight → 長押しメニュー → 編集モード → コントロールセンター → 設定 → 色合いアイコン。
- `smoke_wide.sh` (API 34、Pixel Tablet の 2 ジョブ。うち 1 つは `FOLD_SIM=1` で `wm size 2208x1840`・`wm density 420` にして Pixel Fold の内側の画面を再現。CI の SDK には pixel_fold の定義がない): ホーム → 今日の表示 → App ライブラリ → コントロールセンター → Spotlight →
  ドラッグ (フォルダ作成) → 長押しメニュー → クリアアイコン。タブレットは 1 ページ、Fold (開いた画面) は 2 ページ表示になる。
  座標は画面サイズの割合と画面密度から決める。スクショは幅 640。
- `crop_photo_test` (smoke.sh と smoke_wide.sh の最後): 横長のテスト画像 (LEFT / CENTER / RIGHT) を選んだ写真として置いて編集画面を開き、
  右へドラッグして「Set」→ ホーム画面。折りたたみの再現 (FOLD_SIM=1) では続けて画面サイズを閉じた状態・開いた状態に切り替えて撮る。
- `smoke_legacy.sh` (API 23): ホーム → 今日の表示 → App ライブラリ → Spotlight → 長押しメニュー → 編集モード → コントロールセンター →
  アイコンのスタイル (クリア/色合い/ダーク) → 壁紙設定。API 23 にない `input motionevent` / `cmd` は使わない (Launcher3 を無効化してホームにする)。
- `smoke_island.sh` (`FLAVOR=island`): 開発者向けの切り欠き (`cmd overlay enable com.android.internal.display.cutout.emulation.hole`、API 29+) を有効にし、
  `dumpsys battery` で充電なし → 充電中、debug ビルドの擬似メディア (`DebugMediaReceiver`、`am broadcast -n <pkg>/com.aa.launcher.debugtools.DebugMediaReceiver --es cmd prepare|play|stop`) で再生中にして、
  (prepare で一時停止中のセッションを 2 つ作ってから play で再生状態だけを変える = 実機で表示されなかった状況。`ISLAND_MUSIC: shown` を出力)
  島のタップ (ぽよん・ポップアップ)、ポップアップの一時停止・戻るキー・外側タップで閉じるを撮る。最後に縦長のノッチ (`emulation.tall`) に変えて位置の追従を見る。
  島の位置はアプリが debug ビルドで出すログ (`LiquidIsland: placed hole=... rect=l,t,r,b`) から読む。タブレットでは `LiquidIsland: disabled` を確認して終わる。
  共通関数の `FLAVOR` (既定 standard) で PKG と APK のパスが変わる。`shot_top` は画面上端だけを元の解像度で撮る。
- `smoke2.sh`: 揺れオフ → ドラッグでフォルダ作成 → 並べ替え → 長押しメニュー後のドラッグ (Photos) → ウィジェット追加 → カスタマイズ (クリア) → ダーク → 壁紙 → フォルダ → 日本語。
- 注意:
  - 以前は「`input motionevent` はイベントごとに downTime が変わるため長押し→ドラッグに使えない」としていたが、
    dd32fda 以降は `input motionevent` でも長押し→ドラッグが成功している。以前うまくいかなかったのは 6.4 の不具合
    (メニュー表示で祖先の pointerInput が外れる) が原因だった可能性が高い。
  - 編集モードの揺れ (無限アニメーション) 中は uiautomator のダンプが待たされるので、smoke2 では最初に揺れをオフにしている。
  - エミュレータ標準の Pixel Launcher が ANR ダイアログを出すため `pm disable-user` で無効化している (このとき SystemUI のクラッシュがログに出るが本アプリとは無関係)。
  - 設定画面をルート指定で開くときは `--activity-clear-task` を付ける。

## 4. 技術スタック・バージョン

- AGP 8.13.0 / Gradle 8.14.3 (wrapper) / Kotlin 2.2.21 (Compose Compiler プラグイン・Serialization プラグイン)
- Compose BOM 2025.08.00 (Compose 1.9 系)、Material3、material-icons-extended 1.7.8
- androidx.core-ktx 1.16.0、activity-compose 1.10.1、lifecycle 2.9.2、datastore 1.1.7、kotlinx-serialization-json 1.9.0
- compileSdk 36 / targetSdk 36 / **minSdk 23 (Android 6.0)**、JDK 17。androidx.exifinterface 1.3.7 (Android 8.1 以前の写真の向き)
- lint は `NewApi` だけを検査し、エラーでビルド失敗 (`lint { checkOnly += "NewApi" }`)。minSdk より新しい API は必ず `Build.VERSION.SDK_INT` で分岐するか `@RequiresApi` を付ける
- release ビルドは R8 (minify + shrinkResources)。
- **署名**:
  - 公開版 (GitHub Releases): 非公開の鍵 (`signingConfigs.release`)。GitHub Secrets の `RELEASE_KEYSTORE_BASE64` (PKCS12 を base64)・
    `RELEASE_KEYSTORE_PASSWORD`・`RELEASE_KEY_ALIAS` (`liquid-release`)・`RELEASE_KEY_PASSWORD` を release.yml が環境変数
    (`RELEASE_KEYSTORE_PATH` ほか) で渡す。証明書の SHA-256 は `F5:CA:2C:CB:24:27:10:2C:9E:9D:E5:23:D3:8B:18:A5:E7:51:9D:84:49:AD:5D:A7:20:60:86:F8:A5:75:C6:FE` (README・SECURITY.md に掲載)。
    **鍵をなくすと上書き更新できなくなる**ので、持ち主が安全な場所に保管している (リポジトリには入れない)。
  - 開発用: `app/signing/liquid-launcher.p12` (パスワード `liquidlauncher`、別名 `liquid`、`signingConfigs.shared`)。debug と、公開用の鍵がないときの release。
    公開されているので公開版には使わない。CI の既定の debug 鍵は実行ごとに作り直されるため、以前は署名が毎回変わり上書き更新できなかった。
- **版番号**: 公開版はタグから (`RELEASE_VERSION`、v1.2.3 → versionName 1.2.3・versionCode 10203)。それ以外の CI ビルドは
  versionCode = `GITHUB_RUN_NUMBER`、versionName = `1.0.<実行番号>` (ローカルは 1)
- `app/src/main/baseline-prof.txt`: 自アプリのコードをインストール時に事前コンパイル (profileinstaller は Compose の依存で入る)

## 5. ディレクトリ構成とファイルの役割

```
app/src/main/java/com/aa/launcher/
├── LauncherApp.kt            Application。各リポジトリの生成、アプリ一覧→レイアウト同期、壁紙更新、アイコンキャッシュ破棄、onTrimMemory
├── MainActivity.kt           HOME アクティビティ。Compose ルート、WidgetHostManager、FrameRateController、ウィンドウ設定 (壁紙/ステータスバー)
├── core/
│   ├── AppModels.kt          ComponentKey (アプリ ID)、AppEntry、AppCategory と自動分類、LauncherJson
│   ├── AppRepository.kt      LauncherApps でアプリ一覧 (仕事用プロファイル含む)、起動、App 情報、削除、ショートカット、packageChanges/shortcutChanges
│   ├── LayoutModels.kt       HomeItem (AppItem/FolderItem/WidgetItem)、HomePage、HomeLayout、WidgetKind/Size、GridPacker
│   ├── LayoutOps.kt          レイアウト変更の純粋関数 (移動・フォルダ化・削除・normalize)
│   ├── LayoutRepository.kt   レイアウトの保存 (AtomicFile, home_layout.json)、初期レイアウト、インストール/削除の同期、DefaultApps
│   ├── IconShapes.kt         スーパー楕円などの形状 (android.graphics.Path / Compose Shape)
│   ├── IconRenderer.kt       アイコン描画 (スタイル別・グリフ抽出)
│   ├── IconRepository.kt     描画済みアイコンの LruCache (HARDWARE ビットマップ)、rememberAppIcon、LocalIconVersion
│   ├── IconPackManager.kt    ADW/Nova 互換アイコンパック (appfilter.xml)
│   ├── Wallpapers.kt         BlurUtils、内蔵壁紙 8 種 (コード生成)、WallpaperRepository、Backdrop (ガラス用背景)
│   ├── FrameRateController.kt 操作中だけ最高リフレッシュレートを要求
│   ├── MediaRepository.kt    再生中メディア (通知リスナー経由の MediaSession)
│   ├── SystemActions.kt      システム画面/パネル、通知センター展開、画面ロック、既定ホーム、Web 検索、Flashlight、DoNotDisturb、SystemSettingsAccess、AppLock (生体認証)
│   ├── UsageTracker.kt       起動回数 (App の提案)、最近の検索 (SharedPreferences "usage")
│   ├── UpdateChecker.kt      アップデートの確認 (GitHub Releases の最新の公開版と版番号を比べる。設定の「バージョン」「アップデート」を開いたときだけ)
│   ├── SearchText.kt         検索用正規化 (NFKC・かな同一視)、一致スコア、App ライブラリの見出し
│   ├── Calculator.kt         Spotlight の計算機
│   ├── BackupManager.kt      設定+レイアウトの JSON 書き出し/読み込み
│   └── WidgetHostManager.kt  AppWidgetHost、バインド/設定フロー、RoundedWidgetHostView (角丸・長押し検出)
├── service/
│   ├── BadgeNotificationListener.kt  通知数→バッジ (NotificationState)、メディア連携のきっかけ
│   └── LauncherAccessibilityService.kt 画面ロック・通知・履歴をジェスチャーから実行
├── settings/
│   ├── LauncherSettings.kt   全設定のデータクラスと enum (ThemeMode, IconStyle, GestureAction, ControlTile ほか)
│   ├── SettingsRepository.kt DataStore (launcher_settings.json)。メモリ上の StateFlow を即時更新し、保存は 300ms デバウンス
│   ├── SettingsActivity.kt   設定アプリ。Route (画面) と SettingsNav、スタック遷移、認証、FrameRateController
│   ├── ui/SettingsComponents.kt / SettingsScreens.kt  iOS 風の行・グループ・スイッチ等と全設定画面
│   └── ui/VersionScreens.kt  「バージョン」(LiqLass Launcher の見出し・版の情報) と「アップデート」の画面
└── ui/
    ├── theme/Theme.kt        LauncherTheme、LocalLauncherSettings、LocalIsDark、IosColors、アニメ速度ヘルパー
    ├── glass/Glass.kt        Liquid Glass (Modifier.liquidGlass / Node 実装)、GlassParams、glassFill、blurCompat
    ├── glass/GlassRefraction.kt  縁の屈折と色の分散 (RenderEffect + AGSL, Android 13+、試作: 標準版の debug のみ)
    ├── glass/GlassControls.kt  Liquid Glass のスイッチとスライダー (つまみが透明なレンズになる。設定画面で使う)
    ├── common/Common.kt      AppIconImage、rememberIconSpec、バッジ、MinusBadge、ActionSheet、GlassSearchField 等
    ├── common/Controls.kt    IosSwitch、IosSlider、IosSegmented、HueBrush
    ├── home/                 ホーム画面
    │   ├── LauncherScreen.kt ルート (壁紙・ページャー・ドック・オーバーレイ・ドラッグ追跡・ページ効果)
    │   ├── LauncherViewModel.kt UI 状態、起動、編集、ドラッグ&ドロップの当たり判定、ジェスチャー動作
    │   ├── HomeState.kt      PageModel、OpenFolder、MenuTarget、DragState、DropTarget 等
    │   ├── HomeGrid.kt       HomeGridPage、Dock、PageIndicator、背景/縦スワイプのジェスチャー
    │   ├── HomeItems.kt      ItemCell (操作可能セル)、ItemVisual、FolderIcon、揺れ
    │   ├── ItemGestures.kt   launcherItemGestures (タップ/長押し/ドラッグ開始)
    │   ├── FolderOverlay.kt / ContextMenu.kt / EditOverlays.kt (カスタマイズ・ページ編集)
    │   └── LauncherLocals.kt LocalLauncherActions、LocalWidgetHost、LocalContentActive
    ├── library/AppLibrary.kt App ライブラリ (カテゴリ・一覧・索引)
    ├── today/                今日の表示、内蔵ウィジェット、ウィジェットギャラリー、メモ編集
    ├── spotlight/Spotlight.kt 検索 (App・設定・連絡先・計算機・Web・Play ストア)
    ├── controlcenter/ControlCenter.kt コントロールセンター
    ├── island/DynamicIsland.kt Dynamic Island (Island 版のみ。6.12)
    ├── tuning/               Dev-Dev 版の改良 (6.13): LiquidTuning.kt (値の一覧と出どころ)、FluidTransitions.kt (出入りの動き)、FrameMonitor.kt (フレーム時間の計測)
    └── onboarding/Onboarding.kt 初回案内
app/src/island/res/ Island 版のアプリ名 (values, values-ja)
app/src/devdev/res/ Dev-Dev 版のアプリ名 (LiqLass Dev-Dev)
app/src/debug/     debug ビルドだけの追加: 写真編集画面の外部起動、擬似の再生中メディア (debugtools/DebugMediaReceiver.kt、スモークテスト用)
app/src/main/res/  strings (values, values-ja)、themes、アダプティブアイコン (ic_launcher, ic_settings)、accessibility_service.xml
tools/             check_strings.py (文字列整合性)、extract_smoke_log.py (スモークテストのログ展開)
docs/screenshots.jpg  README 用スクリーンショット
```

## 6. 重要な技術仕様

### 6.1 識別子とデータ保存
- **アプリ ID**: `"<package>/<activityClass>#<userSerial>"` (`ComponentKey.toString()` / `parse()`)。仕事用プロファイルは serial で区別。
- **バッジのキー**: `"<package>#<userSerial>"` (`ComponentKey.packageKey`)。
- **設定**: `files/datastore/launcher_settings.json` (DataStore + kotlinx.serialization)。項目追加時は必ずデフォルト値を付ける (古い JSON 互換)。
  `ignoreUnknownKeys / coerceInputValues` で未知の値は既定値になる。
- **レイアウト**: `files/home_layout.json` (AtomicFile、250ms デバウンス保存)。
- **使用履歴・最近の検索**: SharedPreferences `usage`。
- **写真壁紙**: `files/wallpaper_custom.jpg` (画面サイズに切り抜いて保存)。

### 6.2 レイアウトモデル (core/LayoutModels.kt, LayoutOps.kt)
- `HomeLayout(pages, dock, today, knownApps)`。ページは `HomePage(id, items, hidden)`。
- **配置は iOS と同じ「左上から詰める」方式** (`GridPacker.pack`)。アイテムの順序だけを保存し、座標は保存しない。
  ウィジェットは spanX×spanY (SMALL 2x2 / MEDIUM 4x2 / LARGE 4x4、列数で頭打ち)、偶数列の場合 2 列幅は偶数列にそろえる。
- `LayoutOps.normalize` (更新のたびに実行): 空フォルダ削除、ドック容量超過分をページへ、はみ出しを次ページ先頭へ、空ページ削除 (最低 1 ページ)。
- `knownApps`: 一度見たアプリ。「ホーム画面から取り除く」したアプリが再追加されないため。新規アプリは設定「新しい App をホームに追加」に従う。
- インストール一覧が空 (読み込み前) のときは同期しない (全消去事故防止)。

### 6.3 ドラッグ & ドロップ (LauncherViewModel / LauncherScreen)
- アイテムの `launcherItemGestures` が長押し/移動を検出して `vm.startDrag` を呼び、以降の追跡は **ルートの `dragTracking` (PointerEventPass.Initial)** が行う
  (アイテムが再配置・削除されてもドラッグが途切れない)。
- 開始時に **元の位置を初期ターゲットにする** (`initialTarget`) — これがないと隣のアイコンが指の下に詰めてきてフォルダ化できない (修正済み)。
- プレビュー: `previewPageItems/previewDock/previewFolder` がドラッグ中アイテム (ゴースト, alpha 0) をターゲット位置に差し込む。
  当たり判定はプレビュー上の配置で行う。フォルダ化候補中もプレビューは固定 (ターゲットを動かさない)。
- タイミング: 並べ替えターゲット確定 110ms、フォルダ化 (アイコン中心 ±26% に滞在) 420ms、画面端でのページ移動 600ms 後、以後 900ms ごと。
- ドラッグ中はページャーの末尾 (App ライブラリの手前) に空ページ `EXTRA_PAGE_ID` を追加。そこへ落とすと新規ページ。
- フォルダからのドラッグ: フォルダ枠内は並べ替え、枠外へ出るとフォルダを閉じてホームへ。
- フォルダを作った・フォルダに入れたときは **開かない** (実機フィードバックにより変更。以前は iOS と同じく開いていた)。名前は対象アプリのカテゴリ名。

### 6.4 ジェスチャー
- `launcherItemGestures`: タップ / 長押し (非編集 420ms・編集 220ms) / 移動。長押し後のイベントは Initial パスで消費し、子要素 (ウィジェット内ボタン) のクリックを防ぐ。
- 背景ジェスチャー (`homeBackgroundGestures`): `vm.lastItemDownUptime` でアイテム上の押下を除外。長押し=編集、タップ=編集終了、ダブルタップ=設定の動作。
- 縦スワイプ (`homeVerticalSwipe`): 下 / 右上から下 (y<18% かつ x>60%) / 上。ホームページ表示中・オーバーレイなし・ドラッグ中でないときだけ有効。
  **修飾子は常に付けたまま**、有効かどうかは指を置いた時点で `enabled()` を評価する (無効ならイベントを消費せず見送る)。
- **重要な規則: アイコンの祖先に付く `pointerInput` を状態によって付け外ししないこと。**
  Compose は祖先の pointerInput ノードが外れると、その下の子孫の進行中ジェスチャーもキャンセルする (HitPathTracker)。
  以前は `homeVerticalSwipe` を `if (!enabled) this else pointerInput(...)` で付け外ししていたため、
  長押しメニューが出る (= `hasOverlay` が true になり修飾子が外れる) とアイコンのジェスチャーが取り消され、
  メニュー表示後に指を動かしてもドラッグに移行しなかった (メニューが出たのと同じフレームで指が動いた場合だけ移行できた)。
  ドラッグ開始後のページャーの `userScrollEnabled = false` も同じ理由で子孫を取り消すが、その時点で追跡はルートの `dragTracking` (祖先) に移っているので問題ない。
- AppWidget は AndroidView がタッチを消費するため、`RoundedWidgetHostView.dispatchTouchEvent` で長押しを検出してメニューを出す。
  編集モードでは上に透明 Box を重ねてドラッグできるようにしている。

### 6.4.1 大画面 (折りたたみを開いた画面・タブレット)
- **折りたたみを開いた画面だけ 2 ページ表示、タブレットは iPadOS と同じく 1 ページ** (ユーザーの指定)。
- 判定 `isTwoPane()`: ウィンドウ (Configuration) の幅 600dp 以上かつ高さ 480dp 以上で、
  「折りたたみ端末 (`DeviceInfo.isFoldable` = ヒンジ角度センサーあり、Android 11+)」または「縦横比 1.3 以下 (開いた内側の画面はほぼ正方形)」。
  タブレット (16:10 など) は対象外。MainActivity は configChanges で再生成されないので、開閉するとその場で切り替わる。
- 見開き表示 (ユーザーの指定): **今日の表示 → 1+2 ページ → 3+4 ページ → … → App ライブラリ**。ページャーの 1 画面 = `Spread`。
  `buildSpreads()` がホームのページを 2 つずつ `Spread.Two(left, right)` にまとめ、今日の表示と App ライブラリは `Spread.Single` (見開き全体に 1 つ)。
  ホームのページ数が奇数なら最後の見開きの右は空のページ (`right = null`、背景の長押しで編集モード)。ドラッグ中は新規ページ (EXTRA) がその位置に入り、置くと新しいページになる。
  ページャーは全幅のページ送り (`PageSize.Fill`)。各ページは半分の幅でグリッド (列数は設定どおり) を計算するので、アイコンやウィジェットは閉じた画面と同じ大きさ。
  配置データは共通 (開閉しても並びが変わらない)。開閉で見開きの構成が変わったら、見ていたページ (`ShownPage`) を含む画面へ移る。ページ効果は見開きではスライドのみ。
  - ドラッグ: `DragState.currentPageId` (左) と `secondPageId` (右) のうち、指に近いほうのグリッドをドロップ先にする。画面端では見開き単位で送る。
  - ドック/インジケータ: 1 ページ分の幅で中央 (左右のページの間)。今日の表示・App ライブラリではフェード。ドットは見開きごと。
  - 以前の「半分幅のページを 1 ページずつ送る」方式 (8a6364f〜d4f79d1) は、右スワイプで今日の表示へ戻れない不具合があった (エミュレータで 2 回とも失敗)。
- タブレット (1 ページ): ホームのグリッドとドックは従来どおり画面幅で計算。大きさを直すのは次の 2 ページだけ:
  - 今日の表示: 最大幅 `MaxPanelWidth` (560dp) で中央。
  - App ライブラリ: `LibraryColumns` で列数を幅に合わせる (フォルダは約 190dp 以下、スマホは 2 列のまま)。検索欄と一覧は最大 640dp。
- その他の最大幅 (スマホの幅では効かない): カスタマイズ・ウィジェット追加・メモ = 560dp、Spotlight 640dp、ページを編集 720dp、
  ActionSheet 520dp、フォルダ 380dp。コントロールセンターは 440dp で右上に寄せる (iPadOS と同じ)。

### 6.5 Liquid Glass (ui/glass/Glass.kt)
- `@Composable fun Modifier.liquidGlass(shape, tint, strength, rim)` → `graphicsLayer()` + `LiquidGlassElement` + `graphicsLayer()`。
  - **ガラスと中身を別レイヤー**にしており、中身 (時計の文字等) の更新でガラスを描き直さず、スクロール中のガラスの位置更新で中身を描き直さない。
  - `LiquidGlassNode` (DrawModifierNode + GlobalPositionAwareModifierNode): 位置 (`positionInRoot`) が変わったときだけ `invalidateDraw`。
    パス・ブラシはサイズ/パラメータが変わるまでキャッシュ。**静止中は何も計算しない。**
- 描画内容: 背景 (壁紙を画面座標に合わせて写す) → フィル → 上部ハイライト → 内側の光 (厚み) → 縁 (リム)。
- 背景は `Backdrop(light, heavy)` (core/Wallpapers.kt):
  - `light`: 画面の 1/2 解像度・ボックスブラー半径 3 (×3 回)。クリア寄りでも粗く (ガビガビに) ならない。
  - `heavy`: 画面の 1/4 解像度・半径 15。従来 (1/6・半径 10) と同等の効きでより滑らか。
  - どちらも HARDWARE ビットマップ。`heavyMix = (opacity / 0.25)` で連続的に混ぜる (既定 0.3 以上は heavy のみ = 従来どおり)。
- フィルの不透明度: `lerp(minA, maxA, opacity^0.745) * strength` (minA: ライト 0.04 / ダーク 0.06、maxA: 0.82 / 0.78)。
  **既定 0.3 で従来値 (0.358) と一致**し、0 ではほぼ透明 (背景がはっきり見える)。
- `strength >= 1.4` は文字を載せるパネル (メニュー・シート・アラート等) とみなし、常に heavy 背景 + 不透明度の下限 (ライト 0.40 / ダーク 0.45) で可読性を保つ。
- 「透明度を下げる」: 背景なしの不透明色。「コントラストを上げる」: 太く濃い縁。
- システム壁紙が読めない (Android 13+ で多い) ときは `backdrop = null` で、半透明フィルのみ (位置更新も不要)。
- **縁の屈折 (試作, `GlassRefraction.kt`)**: Android 13 以降で、ガラスの後ろを GraphicsLayer に描き、その層に RenderEffect (ぼかし → AGSL のレンズ) をかける。
  - 有効なのは **標準版 (ノッチなし) の debug ビルドだけ** (`RefractionSupport.available` = `BuildConfig.DEBUG && !DYNAMIC_ISLAND` かつ API 33+)。
    公開版・Island 版・Android 12 以下はこれまでの描き方。シェーダの作成に失敗したら以後これまでの描き方に戻す。
    設定 → 外観の「屈折 (試作)」(`glassRefraction`、既定オン) で切り替えられる (使えるビルド・端末でだけ表示)。
  - **画像をシェーダから直接読まない**: 最初の試作 (3e36877/9d30289) は BitmapShader (HARDWARE ビットマップ) を RuntimeShader の子にして描いたが、
    実機 (REDMAGIC) でガラスが黒くなり、壁紙も描かれず画面に残像が出た (エミュレータでは正常)。層 + RenderEffect の方式は
    Kyant0/AndroidLiquidGlass と同じで、システム UI のぼかしと同じ仕組み (RenderNode の RenderEffect)。
  - 2 種類の描き方:
    - **ホーム画面の上に重なるガラス** (メニュー・シート・コントロールセンター・フォルダ・検索など、`Overlays` の中):
      LauncherScreen で壁紙とホーム画面を `Modifier.glassSource(screenSource)` で 1 つの層に記録し、`LocalGlassSource` で渡す。
      ガラスはその層の自分の位置の部分を、ぼかし半径の分だけ広く写し (`drawScreenGlass`)、ぼかし (4〜36dp、heavyMix で補間) → レンズをかける。
      **後ろのアイコンや文字も曲がって見える**。後ろの画面が変わると層を通して自動で反映され、位置が変わったときだけ写す範囲を描き直す。
    - **ホーム画面の中のガラス** (ドック・ウィジェット・フォルダ・アイコン・検索ボタン): 後ろは壁紙だけなので、事前に作った
      light/heavy を層の左右に並べて描き (`drawWallpaperGlass`)、レンズのシェーダが縁からの距離に応じて混ぜながら曲げる。毎フレームのぼかしはしない。
  - **循環の防止**: 層の中身 (壁紙とホーム画面) の側には `LocalGlassSource` を渡さない (自分を含む層を読むと描画が循環する)。
    ガラスの上に載るガラス (クリアのアイコン `seeThrough = false`、ウィジェットのプレビュー・持ち上げたアイテム `NoGlassSource`、
    ページのサムネイル内) は壁紙だけを写す。アイコンは数が多いので、毎フレームのぼかしを避ける意味もある。
  - 参考にした 2 つの公開プロジェクトから使えるところだけ取り入れた (表記は `THIRD_PARTY_NOTICES.md`):
    - Kyant0/AndroidLiquidGlass (Apache-2.0): 層に描いて RenderEffect をかける方式、角丸四角の SDF と勾配、縁の円弧カーブ (`1 - sqrt(1 - t²)`)、
      **内側へ曲げる向き** (最初の試作は外向きで逆だった)、角で勾配を 1.5 倍の半径で取る工夫。
    - bilalgursen/liquid-glass (MIT): 色の分散を R/G/B の 3 回読みで行う方式 (Kyant 版は 7 回読み)、縁ではぼかしを弱める考え方 (frostEdge)。
  - このランチャーの方が良いところは残した: 壁紙だけのガラスは事前に作った light/heavy を使う (参考は毎回ぼかし)、
    フィル・上部の光・内側の光・リムは Compose 側のまま、効果は形や設定が変わったときだけ作り直す (`EffectKey`)、静止中は何も計算しない。
  - 縁の帯では強ぼかし (heavy) の割合を `heavyMix × (1 − edgeClear × t²)` に下げる (t: 縁で 1、帯の内側で 0。壁紙だけのガラスのみ)。
    既定の透明度では背景がほぼ heavy なので、これがないと曲がりがほとんど見えない。edgeClear は 0.55 (文字を載せるパネルは 0.3)。
    0.85・1.3 乗も試したが、ドックのような低い要素では帯全体がくっきりして輪のように見えたため 2 乗にした。
  - 確認方法: ローカルで AGP は動かないが、skia-python (`pip install skia-python`、要 libegl1) の `RuntimeEffect.MakeForShader` で
    同じシェーダ文字列をコンパイル・描画して旧方式と見比べられる (Android の AGSL は Skia の SkSL)。
    uniform に Python の int を渡すと float として扱われず値が壊れるので、必ず float にする。
    エミュレータ (swiftshader) では最初の試作の不具合が再現しなかったので、**実機での確認が必須**。
  - 値: bendHeight = min(短辺/2, 16dp)、bendAmount = bendHeight × 1.6 (文字を載せるパネルは 1.1)、分散 0.18 (コントラストを上げる設定では 0)、
    縁の光 (フレネル) はライト 0.12 / ダーク 0.08 にクリア寄りほど強める係数。左上からの光を受ける側を強める。
  - スーパー楕円 (フォルダ) は短辺 × 0.22 の角丸四角として曲げ方を決め、形そのものは従来どおり path で切り抜く。
- **Liquid Glass のスイッチとスライダー (`GlassControls.kt`)**: 設定画面のスイッチ (`SwitchRow`・プライバシーのアプリごとのスイッチ) と
  スライダー (`SliderRow`)。`SettingsSwitch` / `SettingsSlider` が設定 → 外観の「Liquid Glass のスイッチとスライダー」(`glassControls`、既定オン、全ビルド)
  を見て、オンなら `GlassSwitch` / `GlassSlider`、オフなら従来の `IosSwitch` / `IosSlider`。**ホーム画面の「屈折 (試作)」とは別のスイッチ**。
  ホーム画面の編集の中のスライダー (EditOverlays) は従来のまま。
  - bilalgursen/liquid-glass (MIT) の controls/Switch.tsx・RangeSlider.tsx と controls/glass (physics.ts・draw.ts・runtime.ts) を移した。
    寸法・ばね・レンズの値は参考の設計単位のまま使い、高さから dp に換算する (スイッチは高さ 28dp = 60 単位で幅 64dp、スライダーはトラック 12dp = 32 単位)。
    - ばね: 参考の stepSpring (減衰ばねの厳密解)。押す ω16 ζ0.6。スイッチのつまみは ω15 ζ0.7 (引っ張り中は ω40 ζ1)、スライダーの値は ω30 ζ1。
    - つまみは止まっている間は白い板 (frost)。押す・切り替わって動く間は pressedLens で透明なレンズにふくらむ
      (スイッチは 81×51 → 1.55 倍、スライダーは 132×68 → 245×120)。屈折・色の分散・縁の光・内側の陰・集光・影が clear (= 1 − frost) に合わせて強まる。
    - スイッチ: タップで切り替え、つまみを引っ張って動かせる。離したとき直前 80ms で 0.11dp/ms 以上なら、はじいた向き。それ以外は半分を越えたか。
      縦に動いて親 (スクロール) が使ったら何も切り替えない。オンの色は従来のスイッチに合わせて緑 (参考は青)。
    - スライダー: つまみ以外を押すとそこへ移り、以後は相対的に動かす。動く速さでレンズが横に伸びて縦に縮む (±0.04)。
      端ではレンズを内側に寄せる (参考と同じ)。スクロールに取られて動かしていなければ押す前の値に戻す。trackBrush (色相など) はトラックをそのブラシで描く。
  - レンズ (Android 13 以降): トラックを余白付きの層 (GraphicsLayer) に描き、その層に参考のレンズのシェーダを AGSL に移した RenderEffect をかける
    (`ControlLens`。画像をシェーダから直接読まない。作れなければ以後は使わない)。参考との違い: ミップマップのぼかしと指の位置の光はない、
    fwidth の代わりに 0.75 画素で縁をなめらかにする、止まっている白い板にも影を付ける (設定の行は白いので輪郭が消えるため。`REST_SHADOW` 倍)。
    それより前の端末では同じ動きで、曲げずに白い板・透明なレンズの形・縁・影を描く。
  - 動いている間 (押している・ばねが止まるまで) だけ withFrameNanos でフレームを回し、止まったら描き直さない。「視差効果を減らす」ではばねを使わず、すぐ止める。
  - シェーダは skia-python (Skia 144) でコンパイルと描画を確かめた (止まっている板・押したレンズ・動いている途中)。

### 6.6 壁紙 (core/Wallpapers.kt)
- ソース: BUILTIN (コード生成のグラデーション 8 種、画面の 1/2 解像度で生成) / CUSTOM (写真) / SYSTEM (ウィンドウ越しに表示)。
- **写真壁紙**: 取り込んだ写真は切り抜かずに `files/wallpaper_source.jpg` (長辺 3200px まで) に保存し、表示する画面に合わせて
  `WallpaperCropMath.rect()` で切り抜く。どこを使うかは設定の `wallpaperCrop` (`WallpaperCrop(cx, cy, zoom)`: 写真に対する中心 0〜1 と、
  画面を覆う最小の大きさに対する拡大率 1〜6)。中心と拡大率で持つので、折りたたみの開閉や回転で縦横比が変わっても同じ部分が使われる。
  - 写真を選ぶと `files/wallpaper_pending.jpg` に置き、`WallpaperCropActivity` (全画面、ピンチで拡大・ドラッグで移動) を開く。
    「設定」で元画像にして `wallpaperCrop` を保存、キャンセルなら捨てて前の壁紙のまま。設定 → 壁紙の「写真の位置を調整」で後から変えられる。
  - 以前の形式 (`wallpaper_custom.jpg`、取り込み時に切り抜き済み) は、元画像がなければそれを元画像として使う。
  - 編集画面は debug ビルドだけ外部から起動できる (`app/src/debug/AndroidManifest.xml`、スモークテスト用)。
- **画面サイズ**: 壁紙と背景 (light/heavy) はホーム画面の実際の大きさ (`setViewSize`、LauncherScreen の onSizeChanged) で作る。
  縦横比が 8% 以上・大きさが 25% 以上変わったら作り直す (折りたたみの開閉・回転)。最初は `screenSize()` (縦向き基準)。
- **Liquid Glass の透かし**: 背景を画面に置くとき、壁紙 (ContentScale.Crop) と同じく縦横比を保って中央で切り抜く (`coverPlacement`)。
  以前は画面に合わせて縦横に引き伸ばしていたため、壁紙の縦横比と画面が違うと (折りたたみを開いた直後など) 透かしがずれていた。
- `WallpaperState(image, backdrop, averageColor, isDark)`。image が null ならシステム壁紙を表示 (`FLAG_SHOW_WALLPAPER`)。
  image がある場合はウィンドウ背景を null にして重ね塗りを省く (MainActivity.applyWindow)。
- 「ホーム画面で壁紙をぼかす」は `backdrop.heavy` を全面に描く。ダークモードでの減光は黒 22% を重ねる。

### 6.7 アイコン (core/IconRenderer.kt, IconRepository.kt)
- スタイル: AUTOMATIC (ライト=DEFAULT/ダーク=DARK) / LIGHT(=DEFAULT) / DARK / CLEAR (ライト/ダーク/自動) / TINTED。`rememberIconSpec()` で解決。
- 形状: SQUIRCLE (スーパー楕円 n=5) / ROUNDED_SQUARE / CIRCLE / TEARDROP / SQUARE / SYSTEM (マスクなし)。
- アダプティブアイコンはレイヤー 108dp の中央 72dp を表示 (bounds を size/4 外側へ広げて描く)。
- TINTED/CLEAR (と DARK の一部) は「アルファに形と陰影を持つ単色マスク」を作って塗る (`mask`):
  1. モノクロレイヤー (Android 13+) があり、空でなければそれを使う
  2. 前景レイヤーの覆い率が 2〜75% なら `layerMask(前景)`: **輝度を白の濃さにする** (絵柄の陰影・線が残る。iOS のクリアと同じ見え方)。
     - 全体に暗い (平均輝度 < 0.45) と、98 パーセンタイル輝度で最大 2 倍に持ち上げ、暗部に最大 0.3 の下限を付ける
     - 暗い記号 (平均輝度 < 0.25 かつ中間調 < 25%) は反転して記号を白くする (絵柄は反転しない)
  3. 前景が空 (絵柄が背景レイヤー側) か全面なら、合成した全体で `opaqueMask`: 縁の中央値を背景色として色差を求め、
     「背景色の画素 ≥ 30% かつ中間の色差 ≤ 20%」(単色の背景に記号) なら色差で記号を抜き出す。それ以外 (写真・絵柄) は輝度で描く (反転なし)
  4. レガシーアイコンは全面なら `opaqueMask`、透明背景なら `layerMask`
  5. どれもほぼ空なら形を 55% で使う (`ensureVisible`、**絶対に消えない**)
  - DARK は前景が暗い/空ならマスクを明るい色で描く。白い記号は背景色で着色。それ以外は前景をそのまま。
  - **前景レイヤーの「形」を単色で塗りつぶさないこと**。絵柄のアイコン (ゲームなど) が白い塊になって見分けられなくなる
    (75c4880〜dd32fda の不具合。ユーザー報告: エンドフィールドのアイコン)。
- クリアスタイルではアイコンの下にガラス (`liquidGlass`) を敷く (AppIconImage)。
- キャッシュ: LruCache (最大 maxMemory/8、8〜64MB)。キー `"<appId>|style|shape|tint|pack|sizePx"`。描画後 **HARDWARE ビットマップ**へ変換。
  - パッケージ更新時は `invalidatePackage` でそのパッケージだけ破棄、ショートカット変更はショートカットアイコンだけ破棄、アイコンパック変更時は全破棄。
  - `LocalIconVersion` を画面ルートで 1 回だけ購読して配り、`rememberAppIcon` は読み込み完了まで前の画像を表示 (ちらつかない)。
  - `onTrimMemory` で MODERATE 以上は半分、COMPLETE で全破棄。

### 6.8 パフォーマンス設計 (今回の最適化の要点)
- **静止中**: Liquid Glass は位置が変わらない限り再描画しない。Compose はアニメーションがなければフレームを要求しない。
- **ページャー**: 各ページを独立レイヤー (`pageEffect` の SLIDE でも `graphicsLayer()`) にして、スクロール中はページの再記録なしに移動だけ。
  `beyondViewportPageCount = 1` (スワイプの滑らかさのため隣のページは構成しておく)。
- **見えないページ**: `LocalContentActive` (ページ位置との差 < 1) が false のページでは、時計 (`rememberNow`) とバッテリー受信を止める。
- **他のアプリ使用中**: Compose のフレームクロックは ON_STOP で停止。加えて `rememberNow` は `repeatOnLifecycle(STARTED)`、
  バッテリーは `LifecycleStartEffect` で受信解除、`onStop` で編集モード終了 (揺れ停止)、ドラッグ取消、ウィジェットホスト停止、FrameRate 解除、設定の保存。
- **時計**: 秒表示なしは 1 分ごと (分の境界にそろえる)。秒表示ありは 1 秒ごと。
- **リフレッシュレート (`FrameRateController`)**: 解像度が同じ表示モードのうち最高レートを `preferredDisplayModeId`/`preferredRefreshRate` で要求
  (Android 15+ は `View.requestedFrameRate = REQUESTED_FRAME_RATE_CATEGORY_HIGH` も)。
  タッチ開始で引き上げ、指を離して 1.5 秒後に解除。編集モードの揺れ・ドラッグ中は `hold`。ホームボタン (onNewIntent) で `pulse`。
  解除時は 0 (システム既定) に戻すので、静止中は可変リフレッシュレートが効き電池を消費しない。
  ウィンドウ属性の更新は relayout を伴うため、同じ解像度で **複数のリフレッシュレートを選べる端末だけ** で行う
  (60Hz 固定の端末やエミュレータではタッチのたびの無駄な relayout をしない)。
- **設定の保存**: メモリ上の値を即時反映、ファイル書き込みは 300ms デバウンス (スライダー操作で毎回書かない)。onStop で flush。
- **配置情報**: `HomeGridPage` のジオメトリは変化時だけ保存 (スクロール中の毎フレーム割り当てを回避)。
- **メモリ**: アイコン・壁紙・背景は HARDWARE ビットマップ (Java ヒープを消費しない)。
- **起動/初回描画**: baseline profile。

### 6.9 設定アプリ (settings/)
- `Route` (Root, Wallpaper, Appearance, HomeScreen, AppIcons, IconPack, Dock, Folders, Widgets, Search, Gestures, GestureChoice(type), GestureApp(type),
  Notifications, Privacy, Animations, ControlCenter, Accessibility, Backup, About)。
- 外部から開くキー (`EXTRA_ROUTE`): wallpaper, appearance, home, icons, dock, folders, today, search, gestures, notifications, privacy, animations,
  controlcenter, accessibility, backup, about。**ルート指定で開くときは FLAG_ACTIVITY_CLEAR_TASK** を付ける (既存タスクがあると指定が無視されるため)。
- 「設定に認証を要求」がオンなら起動時に AppLock 認証。
- **バージョン** (`Route.Version`、キー `version`): 端末の「デバイスについて」画面 (ColorOS・OriginOS・realme UI) を参考にした画面。ルートの上から 2 つ目。
  見出しはユーザーが用意した画像 (`res/drawable-nodpi/liqlass_hero.png`。右上が黒、左下が水色の玉。元は 4720×3280 で、1280 幅に縮めて置いた)
  を切り抜いて敷き、文字は画像に入れずその上に描く (枠・板は付けない)。文字は右上の黒い所に右寄せで、読みやすいよう薄い影だけ付ける。
  名前「**LiqLass Launcher**」(`version_os_name`、翻訳しない) は最初の空白で分け、「LiqLass」を太字 34sp、「Launcher」を 24sp で同じ行に並べる
  (アップデートの画面では 30 / 21sp)。その下の「バージョン x.y.z」はアプリの版 (BuildConfig.VERSION_NAME の「-」より前) から毎回作る。
  その下に「アップデート」(状態を右に表示)、
  版・エディション・ビルド (公開版/テスト版)・Android・端末、ライセンス (MIT と著作権表示)。
- **アップデート** (`Route.Update`、キー `update`): 端末のソフトウェアアップデート画面を参考にした画面。`UpdateChecker` が
  `https://api.github.com/repos/Plpp555/liquid-OS-Android-launcher/releases/latest` (下書き・プレリリースを除く最新の公開版) の `tag_name` と
  `BuildConfig.VERSION_NAME` (`-debug` などの接尾辞を除く) を数字で比べる。新しければ「アップデート可能」と新しい版・日付・更新内容 (本文を素の文章にしたもの)、
  「アップデート」ボタンでその版の Releases のページをブラウザで開く。同じか古ければ「最新です」。公開版がまだ無い (404) ときも「最新です」。
  通信できないときは「確認できませんでした」と「もう一度確認」「Releases のページを開く」。結果は 10 分間使い回す (「もう一度確認」は問い合わせ直す)。
  **テスト版 (debug) は版番号が `1.0.<実行番号>` なので、公開版 (1.1.0 など) と比べると常に「アップデート可能」になる** (Releases を基準にする、というユーザーの指定どおり)。

### 6.10 Android のバージョン対応 (minSdk 23)
描画方式 (Liquid Glass、CPU のぼかしで作る背景、アイコン描画) と最適化は全バージョン共通。新しい API だけ分岐している:

| 機能 | 新しい API (必要なバージョン) | それより前 |
| --- | --- | --- |
| アイコン | AdaptiveIconDrawable (8.0) / モノクロ (13) | すべてレガシーアイコンとして描画 (`drawLegacy`) |
| ビットマップ | HARDWARE (8.0) | 通常のビットマップのまま (見た目は同じ、メモリはヒープ) |
| App ショートカット | LauncherApps.ShortcutQuery (7.1) | メニューに出さない |
| ユーザー一覧 | LauncherApps.getProfiles (8.0) | UserManager.getUserProfiles (`Context.userProfiles()`) |
| App のカテゴリ | ApplicationInfo.category (8.0) | パッケージ名のキーワードで推定 |
| 既定のホーム | RoleManager (10) | HOME の解決結果で判定、ホーム設定画面を開く |
| 認証 | BiometricPrompt + 画面ロック (10) | KeyguardManager の画面ロック確認画面 (`confirmDeviceCredential`) |
| 画面ロック (ジェスチャー) | GLOBAL_ACTION_LOCK_SCREEN (9) | 非対応のトースト |
| 設定パネル | Settings.Panel (10) | 通常の設定画面 |
| 写真の読み込み | ImageDecoder (9) | BitmapFactory + EXIF (androidx.exifinterface) で回転 |
| システム壁紙の設定 | ホーム/ロック別 (7.0) | 両方に 1 枚 (ボタンは「両方」だけ表示) |
| 壁紙の色 | WallpaperColors (8.1) | 既定の灰色 |
| システム壁紙の変更検知 | addOnColorsChangedListener (8.1) | `ACTION_WALLPAPER_CHANGED` ブロードキャスト |
| 通知バッジの非表示設定 | Ranking.canShowBadge (8.0) | すべて表示 |
| テーマ | Theme.DeviceDefault.DayNight (10) | values / values-night の `Base.Theme.Launcher` (Light / 通常) で同等 |
| アプリアイコン | adaptive-icon (8.0)、ベクターのグラデーション (7.0) | `mipmap/` の layer-list、`drawable/` の単色背景 (7.0 以降は `drawable-v24/` のグラデーション) |
| 背後のぼかし | Modifier.blur (12) | ぼかしなし (従来から 10/11 も同じ) |
| リフレッシュレート | View.requestedFrameRate (15) | preferredDisplayModeId (6.0〜) のみ |

- Java 8 のコレクション API (`putIfAbsent`・`getOrDefault`・`computeIfAbsent`・`removeIf`・`List.sort`・`stream` など) は Android 7.0 以降。
  Kotlin の拡張 (`getOrPut`・`getOrElse`・`removeAll`・`sortWith` など) を使う (lint の NewApi で検出される)。

### 6.12 Dynamic Island (Island 版、ui/island/DynamicIsland.kt)
- `LauncherScreen` のオーバーレイの上に置く (`DynamicIsland(haptics, reduceMotion)`)。標準版は `BuildConfig.DYNAMIC_ISLAND = false` で何もしない (R8 で消える)。
- **出す端末**: スマホの縦向きだけ (ユーザーの指定)。`DeviceInfo.isFoldable` (ヒンジセンサー) の端末、`smallestScreenWidthDp >= 600` (タブレット)、横向きでは出さない。
  ヒンジセンサーを公開しない折りたたみ端末の外側の画面はスマホと区別できないので出る。
- **位置**: カメラ穴 (切り欠き) を中心にする (ユーザーの指定)。`ViewCompat.getRootWindowInsets(view).displayCutout.boundingRects` (Android 9 以降) のうち、
  上端 (top < 120dp) にあって横方向の中央に一番近いもの。島の高さは `max(34dp, 穴の高さ + 10dp)`、穴の中心と縦の中心をそろえる (上端に付いたノッチは上端から)。
  何もない島の幅は `max(120dp, 穴の幅 + 24dp)`、表示中は +96dp。画面から 8dp 以上はみ出さないよう左右を寄せる。
  取得できない (Android 8.1 以前・穴のない端末) ときは画面中央、ステータスバーの高さの中央 (上から最低 6dp)。
  取り直すのは切り欠きの余白・ステータスバーの高さ・画面幅が変わったときだけ。
- **再生中のメディアの検出 (`MediaRepository`)**: 通知アクセスが許可されていれば、アプリの起動時とホームの表示時 (`start()`) に監視を始める
  (通知リスナーの接続を待たない。アプリの更新後にリスナーが再接続されない端末があるため。つながっていなければ `requestRebind`、Android 7.0+)。
  **すべてのアクティブなセッションにコールバックを付け**、どれかの状態が変わったら再生中のものを選び直す。
  一時停止していたアプリが再生を始めてもセッションの一覧は変わらず `OnActiveSessionsChangedListener` は呼ばれないので、
  1 つのセッションだけを見ていた最初の版は、実機で再生中の音楽が島に出なかった (コントロールセンターは開くたびに取り直すので出ていた)。
  再生中とみなすのは PLAYING・BUFFERING・早送り・巻き戻し。曲の情報 (metadata) がなくても再生中なら出す (曲名はアプリ名)。
- **表示**: 再生中の音楽 (`MediaRepository.nowPlaying` の isPlaying) > 充電中 (`rememberBattery`、今日の表示のバッテリーウィジェットと同じ受信) > なし。
  音楽: 左にアートワーク、右に波形 (色はアートワークの平均色を明るくしたもの)。充電: 左に稲妻、右に %。
  幅はばね (dampingRatio 0.62) で伸び縮みし、中身はクロスフェード。表示が切り替わると軽く弾む。
- **タップ**: 押すと縮み (横 0.94・縦 0.9)、離すと初速を付けたばね (横: 減衰 0.3・硬さ 480、縦: 0.34・620) で戻る = 「ぽよん」(iOS 27 の島を基準)。
  縦横で揺れの速さが違うので弾力が出る。再生中の音楽があるときだけ、Liquid Glass のポップアップ (アートワーク・曲名・アーティスト・進み具合・前へ/再生/次へ) を
  島から広がるように開く (scaleIn、transformOrigin = 島の中心)。外側のタップ・戻るキー・ホームから離れる (ON_STOP)・曲がなくなると閉じる。
  アートワーク/曲名のタップで再生中のアプリを開く。「視差効果を減らす」では弾まずフェードだけ。
- **軽さ**: 静止中は何も描き直さない。幅のアニメーションは配置とサイズの計算 (`offset {}` / `layout {}`) だけ、ぽよんは `graphicsLayer` だけで反映し、
  中身を作り直さない。波形の位相は描画の段階でだけ読む (再構成なし)。波形が動くのは再生中かつホーム表示中だけ (他のアプリ使用中は Compose のフレームが止まる)。
  ポップアップの進み具合は開いている間だけ秒の境目ごとに更新。新しい権限はなし (再生中の曲は既存の通知アクセスを使う)。
- **ステータスバー**: 島を表示中はシステムのステータスバーを隠す (`vm.islandActive` → MainActivity の `applyWindow`、`BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`)。
  ステータスバーの領域のタッチはシステム (SystemUI) が受け取るため、隠さないと島をタップできない (最初の版で確認: ポップアップが開かず、時計やアイコンが島の上に重なった)。
  代わりに時刻 (分ごと、`rememberNow`) と電池 (% とマーク) を島の左右の空きの中央に自前で描く (`IslandStatusBar`、設定「ステータスバーを表示」がオフなら描かない)。
  左の空きが 56dp 未満 (カメラ穴が左端) なら時刻も右に並べる。上端からスワイプするとシステムのステータスバーが一時的に出る。
  ホーム画面の上端の余白は `launcherStatusBars()` (LauncherLocals.kt) で取る: 島の表示中は `statusBarsIgnoringVisibility` (隠していても同じ高さを空ける)、それ以外は従来どおり `statusBars`。
  電波・Wi-Fi のマークは出していない (権限が増えるため)。
- カメラ穴がないときの島はステータスバーの高さに収まる大きさ (高さ = ステータスバー − 2dp、26〜34dp、幅は高さの 3.5 倍)。
- ホーム画面 (このアプリ) の中だけの表示。他のアプリの上に出すには「他のアプリの上に重ねて表示」の権限と常駐が必要になるので行っていない。
- debug ビルドはログ `LiquidIsland` に位置 (`placed hole=... rect=...`)・表示の切り替え (`mode=...`)・無効 (`disabled ...`) を出す (スモークテストが使う)。

### 6.13 Dev-Dev 版 (ui/tuning/、`BuildConfig.DEV_DEV`)
ユーザーの指示 (2026-12-31): Apple の公開資料 (WWDC18 803 Designing Fluid Interfaces、WWDC23 10158 Animate with springs、WWDC25 219 Meet Liquid Glass) と
物理・知覚に基づいて描画と動きを改良し、既存とは別の版として作る。標準版・Island 版は何も変わらない (すべて `LiquidTuning.enabled` で分岐し、
分岐しない側は今までと同じ値・同じ呼び出し)。値は `LiquidTuning.kt` の data class にまとめ、各値に出どころ ([公式] / [公式・未確認] / [物理] / [規格] /
[推定] / [既存]) を書いている。画面から値を変える仕組みは置かない (ユーザーの指示)。

| 分野 | 内容 | 主な出どころ |
|---|---|---|
| 光学 (`GlassRefraction.SOURCE_OPTICS`) | 縁の断面 h(u) = (1 − (1 − u)^p)^(1/p) の傾きから面の向きを出し、視線をスネルの法則 (`refract`) で曲げてガラスの底まで進んだ位置を読む。赤・緑・青で屈折率を変える (アッベ数 58、見せ方の倍率 20)。縁の光はフレネル反射 (Schlick、F0 = 0.04)。ハイライトは光と面の向き (Blinn-Phong)。光の向きはガラスの画面上の位置で変わり、動かすとハイライトが移る | 物理 / WWDC25 (性質) / 推定 |
| 材質 (Glass.kt `setupRefraction`) | 短い辺 44dp〜320dp で大きさの係数 s (0〜1) を出し、縁の帯の幅 14→22dp、曲がる量 ×0.9→×1.3、後ろの画面のぼかし ×0.85→×1.25 | WWDC25 (性質) / 推定 |
| 見やすさ (Glass.kt `legibleFillColor`) | 壁紙の相対輝度の表 (`LumaGrid`、横 24 升) から、ガラスの後ろの平均とばらつきを出し、文字とのコントラスト比 (4.5:1) を下回るときだけフィルの不透明度を上げる (上限 0.85、下げはしない)。対象は文字のパネル (メニュー・シートなど、色合いの指定なし) だけで、暗いガラスは白い文字、明るいガラスは黒い文字とみなす (コントロールセンターのタイルや色付きのボタンは明暗によらず白い記号なので対象外)。重ね合わせは sRGB で計算 | WCAG 2.x / 推定 |
| 動き (`FluidSpring`、`FluidTransitions.kt`) | ばねを長さと弾みで指定し、硬さ (2π/長さ)²・減衰比 1 − 弾み に変換。オーバーレイの出入り (メニュー・フォルダ・シート・コントロールセンター・検索など) は入りが ui (0.4 秒・弾み 0.15)、出と透明度は弾み 0。アイコンの並べ替え・ドック・フォルダのセルは layout (0.4 秒・弾み 0)、ページ送りの吸着は pagerSnap (0.4 秒・弾み 0、指の速度を引き継ぐ)。視差効果を減らすでは弾み 0 | WWDC23 / WWDC25 |
| 速度と位置の連続性 | ホームの上下スワイプとコントロールセンターを閉じる操作で、指の履歴 (途中の点を含む) から速度を測り、離したあと進む距離 (WWDC18 の投影、減速率 0.99) を足して判定する | WWDC18 |
| フレーム (`FrameMonitor.kt`、Android 7.0+) | FrameMetrics で遅れ (所要時間 − 期限) を数え、描画している間の 5 秒ごと (と画面が隠れるとき) にヒッチの割合 (ms/秒) をログ (タグ `LiqLassFrame`) に出す。屈折の効果の値は 0.5px 単位に丸め、わずかな違いで作り直さない | 公式・未確認 (5 / 10 ms/秒の目安) |

Apple の資料のうち HIG (Motion・Materials)、「Understanding user interface responsiveness」、Model I/O のページは本文を取得できなかった
(JavaScript で表示するため)。そこから取る予定だった値は [公式・未確認] としている。WWDC23 の減衰の式は、文字起こしの式の表記が崩れていたので、
「弾み 0 で臨界減衰、1 で減衰なし」という説明に合う形 (ζ = 1 − 弾み、c = 4πζ / 長さ) で確かめ直した。

### 6.11 権限・サービス
- 権限: INTERNET (設定の「バージョン」「アップデート」で GitHub Releases の最新版を確認するときだけ使う。個人の情報は送らない), REQUEST_DELETE_PACKAGES, SET_WALLPAPER, EXPAND_STATUS_BAR, VIBRATE, USE_BIOMETRIC, READ_CONTACTS (実行時), ACCESS_NOTIFICATION_POLICY,
  SET_ALARM, WRITE_SETTINGS (特別アクセス), READ_EXTERNAL_STORAGE (≤API 32, システム壁紙の読み取り用)。
- `<queries>`: ランチャー App、https 閲覧、カメラ、計算機、カレンダー、各アイコンパックの intent。
- 通知リスナー (バッジ・メディア)、ユーザー補助サービス (画面ロック・通知・履歴)。いずれもユーザーが手動で有効化する。

## 7. 実装済み機能

- ホーム: 左上詰めグリッド (列 3〜7 × 行 4〜9)、ドック (3〜6 個、ガラス/不透明/透明、ラベル)、検索ボタン/ページドット、ページ効果 (スライド/奥行き/キューブ/フェード)
- 編集モード: 揺れ、−ボタン (取り除く/削除)、ドラッグ並べ替え・ページ移動・ドック出し入れ、フォルダ作成/追加、編集メニュー (ウィジェット追加/カスタマイズ/ページ編集)、ページの表示/非表示/削除
- 長押しメニュー: App ショートカット、ホーム編集、共有、認証ロック、非表示、App 情報、取り除く/削除、フォルダ名称変更/削除、ウィジェット編集/サイズ変更/削除
- フォルダ: 背景ぼかし、3/4 列 × 3 行のページ、名前編集、フォルダ内並べ替え、外へドラッグ、編集モードの「−」で「App を削除 / ホーム画面から取り除く」のシート (`folderAppRemoveSheet`)
- App ライブラリ: 提案・最近追加・カテゴリ (11 種、ApplicationInfo.category + パッケージ名ヒューリスティック)・非表示フォルダ (認証)、一覧 (セクション索引)、検索
- 今日の表示: 日付、ウィジェット (並べ替え・削除・追加)
- ウィジェット: 時計・アナログ時計・カレンダー・バッテリー・Siri からの提案・メモ・検索 (小/中/大)、Android AppWidget (バインド・設定・再設定・角丸・長押し)
- Spotlight: App (かな同一視・頭文字)、設定項目 (ランチャー/システム)、連絡先 (権限)、計算機、Web (7 エンジン)、Play ストア、提案、最近の検索
- コントロールセンター: 通信 (パネル起動)、再生中 (通知アクセス要)、明るさ/音量スライダー、フラッシュライト、おやすみモード、画面回転ロック、タイマー、アラーム、計算機、カメラ、画面ロック、位置情報、ダークモード、設定 (表示タイル選択可)
- アイコン: 5 スタイル + クリア変種 + 色合い (色相/明るさ/壁紙色)、大きいアイコン、サイズ、6 形状、アイコンパック、ラベル表示/サイズ、影、作業プロファイルバッジ、通知バッジ (数字/ドット/オフ、色)
- 壁紙: 内蔵 8 種、写真、システム、ダークで減光、ホームでぼかし、システム壁紙 (ホーム/ロック) に設定
- 外観: 自動/ライト/ダーク、Liquid Glass スライダー (クリア↔色合い)、アクセント色、ステータスバー表示
- アクセシビリティ: 透明度を下げる、コントラストを上げる、文字を太く、視差効果を減らす
- ジェスチャー: 下/右上から下/上/ダブルタップ/ホームボタンに 13 種の動作 (App 起動含む)
- プライバシー: App ロック・非表示 (生体認証/画面ロック)、非表示フォルダ・設定画面の認証
- アニメーション: 速度、App を開く演出 (ズーム/リビール/フェード/システム/なし)、揺れ、触覚
- バックアップ: 設定+レイアウトの書き出し/復元 (AppWidget は除外)、設定/提案データのリセット
- 初回案内、既定ホームアプリ設定 (RoleManager)、英語/日本語

## 8. 未実装・制限事項 (Android の制約を含む)

- Wi-Fi/Bluetooth/モバイル通信/機内モードを直接切り替えることはできない (Android の制限) → システムパネルを開く。
- Android 13 以降はシステム壁紙の画像を読めないことが多く、その場合はガラスの背景ぼかしなし。
- App ショートカットはデフォルトのホームアプリのときのみ取得可能。
- カレンダーウィジェットは予定を読まない (READ_CALENDAR 未使用、「今日の予定はありません」固定表示)。天気ウィジェットなし。
- App ライブラリの漢字ラベルは読みが分からないため「#」セクションにまとめる。
- iOS のような屈折 (レンズ歪み) 表現はなく、ぼかし+ハイライト+縁で表現している。
- ウィジェットの自由なサイズ変更 (S/M/L 以外) は未対応。ドックのページ化は未対応。
- 署名は公開リポジトリ内の固定鍵 (配布用としては安全でない。4 章参照)。
- Android のバージョンによる違い (6.10 参照): 8.0 未満はアダプティブアイコンがなく、7.1 未満は App ショートカットなし、
  9 未満はジェスチャーからの画面ロック不可、6.0 はホーム/ロック画面の壁紙を別々に設定できない、12 未満は背後のコンテンツのぼかし (Modifier.blur) なし。

## 9. 既知の不具合・注意点

- Dev-Dev 版 (6.13) は実機では未確認 (エミュレータのみ)。特に、新しいシェーダの見え方 (縁の細い屈折・ハイライト・分散の強さ)、見やすさの補正で
  ガラスが濃くなりすぎないか (クリア寄りの設定でも明るい壁紙の上では不透明度が上がる)、スワイプの投影で短いはじきが反応しすぎないか、
  光の向きが位置で変わるためスクロール中に効果を作り直す回数 (丸めているが、ガラスが多いページでの負荷) は未確認。
- Dev-Dev 版の見やすさの補正は壁紙の明るさだけを見る (メニューなどの後ろにあるアイコンや文字の明るさは見ない)。文字の色はガラスの明暗から推定しているので、
  文字のパネルだけに使う (ウィジェットや小さなガラスは、載せる文字・記号の色を要素ごとに渡す仕組みができるまで補正しない)。
- Liquid Glass のスイッチとスライダー・バージョン・アップデートの画面は実機では未確認 (エミュレータのみ)。特に、レンズの見え方と動き (スイッチのはじき、
  スライダーの伸び)、レンズの負荷 (動いている間は毎フレーム RenderEffect を作り直す)、Android 6.0 の端末で api.github.com に接続できるか
  (古い端末の証明書) は未確認。接続できないときは「確認できませんでした」と Releases のページへの案内になる。
- スライダーのレンズは押すと上下と端に少しはみ出す (参考と同じ)。右端の値で押すと、行の右のアイコンがレンズの上に重なる。
- 縁の屈折 (試作) の最初の方式 (BitmapShader) は実機 (REDMAGIC) でガラスが黒くなり、壁紙が描かれず残像が出た。層 + RenderEffect に作り直した版の
  実機での見た目・負荷 (特に低価格の端末) は未確認。おかしいときは設定 → 外観の「屈折 (試作)」をオフにすると従来の描き方に戻る。
- 実機での検証は未実施 (エミュレータのみ)。特に以下はエミュレータで未確認:
  通知バッジ、メディア操作、App ロック/非表示の認証フロー、AppWidget の追加、バックアップ/復元、アイコンパック、リフレッシュレート切替 (エミュレータは 60Hz 固定)。
- フォルダやメニューの拡大/縮小アニメーション中、ガラスの背景位置は拡大率を考慮しない (一瞬ずれる程度)。
- メニュー・シート等のガラスは壁紙だけを写す (背後のアイコンは写らない。背後のコンテンツ自体は Modifier.blur でぼかしている)。
- `FrameRateController` は端末のシステム設定 (例: 60Hz 固定) を超えることはできない。
- 署名鍵を固定する前 (75a7b93 以前) のビルドから更新するときは、署名が違うので一度アンインストールが必要 (以後は上書き更新できる)。
- API 23 エミュレータでは、起動後最初の右スワイプ (アイコン上から開始) だけ反映されないことが毎回あった。同じ操作は 2 回目以降成功し、
  API 34 では初回案内直後でも成功するため、エミュレータの入力注入の問題と判断 (実機で再現するかは未確認)。
- API 23 エミュレータで一度だけホーム (MainActivity) のスクリーンショットが真っ黒になった (同じコードの再実行では正常。swiftshader の一時的な不調)。
- 大画面はエミュレータ (Pixel Tablet と、その画面サイズを Pixel Fold の内側に変えたもの) でのみ確認。折りたたみのヒンジ位置 (FoldingFeature) は考慮していない (画面中央で分割)。
  ヒンジセンサーを公開せず、開いた画面の縦横比が 1.3 を超える折りたたみ端末は 1 ページ表示になる。
- クリア/色合いアイコンの見え方 (絵柄のアイコンなど) は実機の様々なアプリでは未確認。新しい種類で見分けにくいものがあれば 6.7 の判定を調整する。
- Dynamic Island はエミュレータ (開発者向けの切り欠きの再現) でのみ確認。実機のカメラ穴の位置・大きさ (メーカーが登録した値) と合うか、
  ステータスバーの時計やアイコンと重ならないかは未確認。カメラ穴が端にある端末では島も端に寄る (はみ出さないよう 8dp 内側に寄せる)。
- スモークテストで SystemUI のクラッシュが出ることがある (Pixel Launcher 無効化の副作用、本アプリとは無関係)。
- スモークテストで `input draganddrop` は使わない。長押し時間 (400ms) ちょうどで指を動かし始め、アプリの長押し判定 (400ms) と競合して結果が揺れる
  (75c4880 ではメニューが出たまま失敗、50b85a0 では長押し前にスクロール扱いになりフォルダ化されなかった)。8c3dcb2 で `drag_to` を motionevent 方式に変更。
  並べ替えの目的地はアイコン中心から 100px ずらす (止まるとフォルダ化範囲 = セルの ±26% に入るため)。

## 10. 修正履歴

| コミット | 内容 |
| --- | --- |
| a0baa7c | Gradle プロジェクトと Android CI の雛形 |
| 3632a7c | ランチャー本体 (ホーム・編集・フォルダ・ライブラリ・今日の表示・ウィジェット・Spotlight・コントロールセンター・アイコン・設定アプリ・英日) |
| 6267a59 | 日本語 README |
| 0a3126c | コンパイルエラー修正 (RowScope の weight、ネストしたスコープからの maxHeight) |
| afe7a7f〜e20f4f9 | エミュレータ・スモークテスト追加と改良 (draganddrop、シナリオ分割、ANR 対策) / ドラッグ端の幅を密度に合わせる / 設定ルートの戻るボタン非表示 |
| 4b633f7 | 設定の見出しを大文字化しない (日本語で「APP」になる問題) |
| a50d8fe | ドラッグ開始時に元の位置を空けたままにする (フォルダ化できない不具合の修正)、フォルダ化候補中のプレビュー固定、設定のルート指定を CLEAR_TASK で確実に |
| 249563a | README にスクリーンショット、CI 整理 (スモークは PR/手動、checkout/setup-java v5) |
| 75c4880 | **パフォーマンス最適化とクリアアイコン修正** (下記) |
| 6c8fe9f | DEVELOPMENT_NOTES.md・CLAUDE.md・tools/ を追加 |
| 278da56 | スモークテストに `hold_then_drag` (長押しでメニューが出てから指を動かす、人の操作の間合い) を追加 |
| dd32fda | **長押しメニュー表示後にドラッグへ移行できない不具合の修正** (`homeVerticalSwipe` を付け外ししない)、FrameRateController の無駄な relayout 削減 |
| 75a7b93 | dd32fda の検証結果を記録 |
| 50b85a0 | **絵柄のアイコンがクリア/色合いで白い塊になる不具合の修正** (前景は輝度で描く)、**署名鍵の固定** (上書き更新できない問題の修正)、versionCode を CI の実行番号に。エミュレータでクリア/ダーク/色合いの全アイコン表示を確認 |
| 8c3dcb2 | スモークテストの `drag_to` を motionevent 方式に (draganddrop のタイミング競合をなくす)。フォルダ作成・並べ替え・長押し後ドラッグ・クリアアイコンすべて成功を確認 |
| 6e4440e | 8c3dcb2 の検証結果を記録 |
| 6f74508 | **Android 6.0 (API 23) 対応** (minSdk 29 → 23)。新しい API の分岐と代替、旧バージョン用のテーマ・アプリアイコン、CI に lint (NewApi) と API 23 エミュレータのテスト |
| 07567a4 | lint の指摘を修正 (`HashMap.putIfAbsent` は API 24 → Kotlin の `getOrPut`)、lint 失敗時にレポートをログへ出す |
| 3d0b38a | lint の残り: システム壁紙の変更検知 (`addOnColorsChangedListener` は 8.1 以降、それより前は `ACTION_WALLPAPER_CHANGED`)。API 23 のスモークで右スワイプの切り分けを追加 |
| f28442c〜a615c26 | スモークテストのみ: API 23 で uiautomator 後に待つ・長押し対象を Gmail に、初回案内直後の右スワイプ確認 (API 34/23)、同じスワイプの再試行 |
| b0844ec | Android 6.0 の検証結果を記録 |
| 8a6364f | **実機フィードバック**: フォルダ化で開かない、フォルダ内の「−」で削除シート、バッテリー (小) のリングを中央に描く (枠が正方形でない端末でずれていた)、**折りたたみ/タブレットの 2 ページ表示**と大画面での最大幅、スモークテストに `smoke_wide.sh` |
| 0aab088 | タブレットは iPadOS と同じく 1 ページに戻す (2 ページ表示は折りたたみを開いた画面だけ: ヒンジセンサーか縦横比 1.3 以下)。App ライブラリは幅に応じて列を増やす。スモークテストに折りたたみ (タブレットの画面サイズを変えて再現) |
| 389d5a2 | スモークテスト: 折りたたみはタブレットの画面サイズを Fold の内側に変えて再現 (CI に pixel_fold の定義がない)、コントロールセンターのスワイプ位置 |
| d4f79d1 | 2 ページ表示でドックが今日の表示/App ライブラリに重なる問題を修正 (見えているホームの下に付いていく) |
| e1d4380 | **折りたたみは見開き表示に変更** (今日の表示 → 1+2 → 3+4 → … → App ライブラリ、奇数なら右は空のページ)。ドックは中央に戻す |
| df3cc8a | 実機フィードバック対応の検証結果を記録 |
| f753a63 | **折りたたみの開閉で壁紙の大きさが変わり Liquid Glass の透かしがずれる問題を修正** (画面に合わせて作り直す・透かしを中央切り抜きで描く)、**写真壁紙の位置と拡大率を決める編集画面** |
| 3c3e520 | f753a63 の検証結果を記録 |
| dcd3249 / ea58297 | **GitHub での公開配布の整備**: MIT License、Release ワークフロー (タグで非公開鍵署名の APK を公開)、公開版の署名と版番号、CI の成果物はテスト版のみ、README (ダウンロード・プライバシー・英語)、CHANGELOG・CONTRIBUTING・SECURITY、Issue/PR テンプレート |
| 667fce6 / c4e2269 | Release ワークフローを手動実行 (バージョン指定、タグは自動作成) に対応。ユーザーが「公開して良いです」と言ったら Claude が実行する |
| v1.0.0 | **最初の公開版** (2026-10-29、Release ワークフローの手動実行)。https://github.com/Plpp555/liquid-OS-Android-launcher/releases/tag/v1.0.0 、`LiquidLauncher-1.0.0.apk` (SHA-256 `220a0f9b…a1d1`)、署名証明書は非公開の鍵 (`f5ca2ccb…c6fe`) で、Secrets が正しく登録されていることを確認 |
| 8267f6c / 4f27674 (PR #4) | リポジトリ名の変更 (`-aa` → `liquid-OS-Android-launcher`) に合わせてリンクを更新。テスト版 (debug) を専用のワークフロー「Android CI (debug)」(android-debug.yml) に分離。Android CI はビルドと lint の確認だけ |
| fca4683 (PR #5) | **Dynamic Island 版 (テスト版)**: product flavor `standard` / `island`、`ui/island/DynamicIsland.kt` (カメラ穴を中心に配置、充電・再生中の音楽、ぽよん、Liquid Glass のポップアップ。タブレット・折りたたみでは出さない)、Island 版のテスト版 Artifact、`smoke_island.sh` と擬似メディア。設定画面の `taskAffinity` をアプリごとに (`${applicationId}.settings`。標準版・Island 版・debug を並べて入れたとき別のアプリの設定が開くのを防ぐ)。Release は標準版だけ |
| fd61c58 | **屈折の試作を作り直し**: 実機 (REDMAGIC) で BitmapShader 方式がガラスを黒くし、壁紙が描かれず残像が出たため、層 + RenderEffect 方式 (Kyant 版と同じ) に変更。メニュー・シート等は後ろのアイコンや文字も曲げて写す (`glassSource` / `LocalGlassSource`)。曲げる向きを内向きに修正。設定に「屈折 (試作)」スイッチ。スモークテストのメニュー・コントロールセンターのスクリーンショットを 720px に |
| d624b55 | **表示から他社の名前を除く・Liquid Glass ボタン・バージョンとアップデートの画面** (ユーザーの指示): 「Siri からの提案」→「App の提案」など、iOS・Siri・Apple を含む表示文字を言い換え (情報画面の注記は「オープンソースのプロジェクト」と著作権表示・MIT License に)。設定画面のボタン・戻るボタン・確認ダイアログをbilalgursen/liquid-glass の GlassButton の動きの Liquid Glass ボタンに (`GlassButton.kt`、屈折とは別のスイッチ)。ルートに「バージョン」、その中に「アップデート」(GitHub Releases の最新の公開版と比べ、「アップデート可能」ならボタンで Releases のページを開く、それ以外は「最新です」)。名前は「LiqLass Launcher」。INTERNET 権限を追加し、README のプライバシーの記述を更新 |
| e3a76d0〜49203aa | **設定のスイッチとスライダーを Liquid Glass に・ボタンは元に戻す・バージョンの見出しを作り直す** (ユーザーの指示。前回の「ボタン」は指示の取り違え): bilalgursen/liquid-glass の Switch と RangeSlider を `GlassControls.kt` に移植 (ばね・pressedLens・レンズのシェーダを AGSL に。Android 13 以降は層 + RenderEffect で曲げ、それより前は形だけ)。設定の SwitchRow・SliderRow・プライバシーのスイッチで使い、外観の「Liquid Glass のスイッチとスライダー」(`glassControls`) で従来のものに戻せる。`GlassButton.kt` を削除し、設定のボタン・戻るボタン・確認ダイアログ・アップデートのボタンを d624b55 より前の見た目に戻した。バージョンの見出しは黒地に光るガラスの玉が重なる絵に作り直し、名前は「LiqLass」を太く大きく、「Launcher」を少し小さく。スモークテストで見つけた、スライダーのトラックが層の幅で描かれて右のラベルの下まで伸びる不具合を直し、見出しの絵は一度だけ CPU でビットマップに描くようにした (GPU で描くとエミュレータで光に点の列が出た) |
| c38c3aa | **バージョンの見出しをユーザーの画像に** (ユーザーの指示): 描いていた光る玉の絵とガラスの板をやめ、ユーザーが用意した画像 (`liqlass_hero.png`) を敷いて、名前と版はその上に枠なしの文字で描く (右上に右寄せ、薄い影だけ)。「LiqLass」は太字のまま、版はアプリの版から毎回作る |
| 1f8300b / b9a063e / 08673d3 | **Dev-Dev 版** (ユーザーの指示): 3 つ目の product flavor `devdev` (com.aa.launcher.devdev、アプリ名 LiqLass Dev-Dev、公開版には含めない)。Apple の公開資料・物理・知覚に基づく改良を `BuildConfig.DEV_DEV` の分岐で入れた (6.13): 光学のシェーダ (スネル・フレネル・アッベ数・ハイライト)、大きさに応じた材質、壁紙の明るさによる見やすさの補正、長さと弾みで指定するばね (出入り・並べ替え・ページ送り)、スワイプの速度と投影、フレーム時間の計測。値は `LiquidTuning.kt` に出どころ付きでまとめた。CI: Dev-Dev 版のテスト版 Artifact `liquid-launcher-devdev-test-build`、lint、スモークテスト (API 34 / 23)。b9a063e で見やすさの補正を文字のパネルだけに、08673d3 でヒッチの割合の計算を修正 |
| 3e36877, 9d30289 | **Liquid Glass の縁の屈折を試作** (AGSL, Android 13+、標準版の debug のみ): Kyant0/AndroidLiquidGlass の SDF と縁のカーブ、bilalgursen/liquid-glass の 3 回読みの色分散を、このランチャーの事前ぼかし背景・フィル・リムと組み合わせた (6.5)。THIRD_PARTY_NOTICES.md 追加 |
| v1.1.0 | **Dynamic Island 版を含む公開版** (2026-10-29、ユーザーの実機確認後に Release ワークフローの手動実行)。https://github.com/Plpp555/liquid-OS-Android-launcher/releases/tag/v1.1.0 、`LiquidLauncher-1.1.0.apk` (SHA-256 `3d97e222…6e20`)、`LiquidLauncherIsland-1.1.0.apk` (`735b5aba…b0b8`)、どちらも非公開の鍵 (`f5ca2ccb…c6fe`) |
| 4a76103 (PR #5) | Release ワークフローで Dynamic Island 版も公開 (`LiquidLauncherIsland-<版>.apk`)、CHANGELOG に 1.1.0、README |
| 5b1031d (PR #5) | **実機で再生中の音楽が島に出ない問題を修正**: すべてのセッションの状態変化を受け取って選び直す、通知アクセスがあれば起動時から監視 (リスナーが切れていたら再接続を頼む)、曲の情報がなくても再生中なら表示。Island 版の通知アクセス・ユーザー補助の一覧の名前を標準版と区別。スモークテストに再現手順 |
| 7240fed (PR #5) | Dynamic Island: エミュレータで島をタップできない (ステータスバーの領域のタッチはシステムが受け取る)・時計が島に重なる問題を修正。島の表示中はシステムのステータスバーを隠し、時刻と電池を島の左右に自前で描く。ホームの上端の余白は `launcherStatusBars()` |

### Dev-Dev 版の検証結果 (2026-12-31, 1f8300b〜08673d3)
- Android CI (release ビルドと lint `lintDevdevDebug` を含む)・Android CI (debug) 成功。Artifact `liquid-launcher-devdev-test-build` (約 18 MB) を確認。
- スモークテスト 10 ジョブ (既存 8 + Dev-Dev の API 34 / 23) がすべて成功、クラッシュなし。標準版・Island 版のスクリーンショットは今までと同じ。
- Dev-Dev 版 (API 34) のメニュー・コントロールセンター: 縁の左上にハイライト、縁だけで細く曲がる屈折。見やすさの補正は、
  テストの壁紙 (中くらいの明るさの青) では発動しない (フィルは標準版と同じ)。
- 最初の試作では見やすさの補正を小さなガラスにも使っていたが、コントロールセンターのタイルは明るいガラスでも白い記号を載せるので、
  文字のパネルだけに限った (b9a063e)。
- フレーム計測は最初、遅れの合計をフレーム数 × 1 フレームの長さで割っていたため 1000 ms/秒を超える値が出た。画面に出ていた時間で割るよう直した (08673d3)。
  エミュレータ (ソフトウェアの GPU) では 840〜970 ms/秒 (critical) で、実機の参考にはならない。
- b9a063e の実行で、Android 6.0 の Dev-Dev 版のジョブだけ、起動直後にエミュレータのシステムが再起動したとみられる状態になった
  (Launcher3 の初回案内が出て、インストールしたアプリが「存在しない」になる)。同じ手順は 1f8300b と 08673d3 では成功したので、エミュレータの一時的な不調と判断。

### Dynamic Island 版の検証結果 (2026-10-29, 7240fed)
- Android CI・Android CI (debug) 成功 (Artifact は標準版 `liquid-launcher-test-build` と Island 版 `liquid-launcher-island-test-build`)。既存のスモークテストもすべて成功。
- Island 版・API 34 (pixel_6、切り欠きの再現): 左上のパンチホール (`hole`、[0,0][136,136]) では島が左端に寄り、時刻と電池は右に並ぶ。
  中央のノッチ (`tall`、[414,0][666,126]) に変えると島が中央に移り、時刻は左・電池は右。充電中 (稲妻と 76%)、再生中 (アートワークと波形)、
  タップで Liquid Glass のポップアップ (Liquid Test Song / Smoke Test、進み具合、前へ/一時停止/次へ)、一時停止で再生ボタンに変わり島は充電の表示に戻る、
  戻るキー・外側のタップで閉じる。クラッシュなし。
- Island 版・API 23: 切り欠きを取得できないので上部の中央に小さい島 (ステータスバーに収まる大きさ)。充電の表示は正常。再生中の表示は通知アクセスを
  有効にできない (API 23 に `cmd notification` がない) ため確認できず。
- Island 版・タブレット: `LiquidIsland: disabled ... sw=732` で島を出さず、システムのステータスバーのまま。
- 最初の版 (fca4683) では、ステータスバーの領域のタップがシステムに取られてポップアップが開かず、時計が島の上に重なっていた (7240fed で修正)。
- ぽよんの動きはスクリーンショットでは捉えられていない (実機で確認する)。
- 実機確認 (ユーザー): 再生中の音楽以外 (位置・充電・ぽよん・タブレット/折りたたみで出ないこと等) は問題なし。再生中の音楽が出なかった → 上の修正。
- 5b1031d: 一時停止中のセッションが 2 つ (別のアプリが一覧の先頭) ある状態から曲の再生を始めるスモークテストで、島に音楽が出る (`ISLAND_MUSIC: shown`)。
  ポップアップ・一時停止・閉じるも従来どおり。全テスト成功。実機での再確認待ち。

### f753a63 の検証結果 (2026-10-26)
- 全テスト成功、クラッシュなし。スマホ: 編集画面 (Move and Scale / Cancel / Set) でドラッグした位置がホームの壁紙に反映。
- 折りたたみの再現: 開く → 閉じる (タブレットの画面) → 開くで、壁紙がそれぞれの画面に合わせて作り直され、同じ部分 (LEFT/CENTER/RIGHT) が使われ、
  ドックや検索ボタンのガラスの透かしも背後の壁紙と揃っている。

### 実機フィードバック対応の検証結果 (2026-10-26, e1d4380)
- Android CI 成功 (lint NewApi 0 件)。全スモークテスト成功、クラッシュなし。
- スマホ (API 34): フォルダ化しても開かない (`FOLDER_AUTO_OPEN: stayed closed`)、フォルダ内の「−」で「App を削除 / ホーム画面から取り除く」のシート、長押し後ドラッグ。
- タブレット (Pixel Tablet): 1 ページ表示、今日の表示は中央の列、App ライブラリは 6 列 (フォルダはスマホ程度)、フォルダ作成、コントロールセンターは右上。
- 折りたたみ (Pixel Tablet を 2208x1840/420dpi にして再現): 見開き (ホーム 1 + 空のページ)、右スワイプで今日の表示 (見開き全体)、
  App ライブラリ (4 列)、ドラッグでフォルダ作成、ドックは中央。バッテリーのリングと中のマーク・% が中央に揃っている。

### Android 6.0 対応の検証結果 (2026-10-25, a615c26)
- Android CI 成功 (lint NewApi のエラー 0 件)。
- API 23 エミュレータ: ホーム・今日の表示 (バッテリー含む)・App ライブラリ・Spotlight・長押しメニュー (ショートカットなし)・編集モード・
  コントロールセンター・アイコン (クリア/色合い/ダーク、レガシー経路)・壁紙設定 (「両方」ボタンのみ) が正常、クラッシュなし。
- API 34 エミュレータ: smoke / smoke2 とも従来どおり成功 (フォルダ作成・長押し後ドラッグ含む)。

### dd32fda の検証結果 (2026-10-24)
- Android CI 成功 (APK は当時の Artifact `liquid-launcher-apk`)。
- Emulator smoke test: smoke2 で `HOLD_DRAG 16b_hold_then_drag: drag started` (1.2 秒押してメニューが出た後に動かしてドラッグ開始)、
  draganddrop でのフォルダ作成 (Entertainment)・並べ替え・ウィジェット追加・クリア/ダーク・日本語もすべて成功。smoke.sh も成功 (Spotlight・コントロールセンターの縦スワイプ含む)。
  クラッシュバッファは SystemUI (Pixel Launcher 無効化の副作用) のみ。
- 修正前 (278da56) の比較実行は、SystemUI のクラッシュでホームに戻れず途中のステップが進まなかったため、修正前の失敗は直接は確認できていない。

### 75c4880 の詳細 (2026-10-24)
- Liquid Glass を Modifier.Node 化 (composed を廃止)、キャッシュ、ガラス/中身のレイヤー分離。
- 背景を 2 段階化 (light: 1/2 解像度・弱ぼかし / heavy: 1/4 解像度・強ぼかし)。クリア側は背景がはっきり、かつ高解像度で見える。既定 0.3 の見た目は従来どおり。
- 時計・バッテリーをライフサイクルとページ可視状態に連動。時計は分境界で更新。onStop で編集モード終了。
- ページャーの各ページを独立レイヤー化。不透明壁紙のときウィンドウ背景を null に。
- FrameRateController 追加 (MainActivity/SettingsActivity)。
- アイコンのグリフ抽出を色差ベースに変更 (クリア/色合い/ダークで記号が消える不具合の修正)。
- アイコン・壁紙・背景を HARDWARE ビットマップ化、パッケージ単位のアイコン破棄、ショートカット変更でアプリアイコンを作り直さない、onTrimMemory。
- アイコンバージョンをルートで 1 回だけ購読 (LocalIconVersion)。
- 設定保存のデバウンス (300ms) と onStop での flush。
- baseline profile 追加。HomeGridPage のジオメトリ保存を変化時のみに。

## 11. 今後の開発予定 (候補)

**Dynamic Island 版** (ユーザーの予定): 今の版と並行して配布する。テスト版 (debug) まで作成済み (6.12)。残り:
- 実機での確認 (カメラ穴の位置・ぽよん・ポップアップ・電池)。ユーザーの確認後に公開版を出す。
- 公開版: v1.1.0 から Release ワークフローが `LiquidLauncherIsland-<版>.apk` を標準版と同じタグで公開する (ユーザーの実機確認後)。
  パッケージ名は `com.aa.launcher.island` (標準版と並べて入れられる。配置や設定は別なので、移るときはバックアップ/復元を使う)。

**Dev-Dev 版** (6.13): ユーザーの実機確認 → 値の調整 (`LiquidTuning.kt`) → 良いものを標準版・Island 版へ展開するかをユーザーが判断する。
残り: 取得できなかった Apple の資料 (HIG Motion / Materials、Responsiveness、Model I/O) の値の確認、知覚に沿った透明度の変化 (L* に沿ったフェード)、
小さいガラスの明暗の切り替え (WWDC25。中の文字や記号の色も一緒に変える仕組みが要る)、背景が文字のときに影を濃くする (WWDC25)。

優先度高:
- 実機での検証 (リフレッシュレート切替、通知バッジ、メディア、AppWidget、生体認証)。
- カレンダーウィジェットの予定表示 (READ_CALENDAR、任意権限)。
- 天気ウィジェット (位置情報 + 公開 API、要検討)。

優先度中:
- 写真壁紙の位置/拡大調整、ロック画面と別の壁紙。
- Liquid Glass の屈折表現 (RuntimeShader, API 33+) — 標準版の debug で試作中 (6.5)。ユーザーの確認後、公開版・Island 版への展開を判断する。
  公開版に入れるときは THIRD_PARTY_NOTICES の内容をアプリ内 (設定の情報画面など) にも表示する。
  メニュー等は後ろのアイコンや文字も写す (実装済み)。ホーム画面の中のガラス (ドック等) の後ろは壁紙だけなので壁紙を使う。
- フォルダ/メニューのアニメーション中のガラス背景の拡大率対応。
- Liquid Glass のスイッチとスライダー・バージョン/アップデートの画面: ユーザーの実機確認後に main へマージ。公開するときは CHANGELOG に「INTERNET 権限を追加
  (アップデートの確認だけに使う)」と書く。README の説明文にはまだ「iOS 27 スタイル」の表現が残っている (アプリの表示ではないので今回は変えていない)。
- App ライブラリから直接ホームへドラッグ。
- スマートスタック (ウィジェットの重ね) 。
- Macrobenchmark による本物の baseline profile 生成。

優先度低:
- release 用の署名設定、Play ストア向けの整備。
- 他言語対応。

## 12. よくある作業の手順

- **リリース (公開版を出す)**: **ユーザーが会話で「公開して良いです」と言ったときだけ行う** (勝手に公開しない)。
  1. `CHANGELOG.md` の先頭に `## [1.2.3] - YYYY-MM-DD` の節があることを確認し (日付は公開する日)、なければ書いて `main` に入れる
  2. Release ワークフローを手動実行する: GitHub MCP の `actions_run_trigger` (method `run_workflow`、workflow_id `release.yml`、ref `main`、
     inputs `{"version": "1.2.3"}`)。Actions の画面の「Run workflow」や、タグの push (`v1.2.3`) でも同じ
  3. ワークフローが main の最新に `v1.2.3` のタグを作り、APK を付けたリリースを公開する。版番号は前の版より大きくする
     (同じタグがある・CHANGELOG に節がない・Secrets がない場合は止まる)。結果 (リリースのページ・APK) を確認してユーザーに報告する

- **設定項目を追加**: `LauncherSettings` にデフォルト値付きで追加 → `SettingsScreens.kt` の該当画面に行を追加 → 文字列を英日に追加 → `tools/check_strings.py`。
- **内蔵ウィジェットを追加**: `WidgetKind` に追加 (ラベル/説明の文字列) → `ui/today/Widgets.kt` の `WidgetContent` に分岐と実装。
  定期更新が必要なら `rememberNow` を使う (表示中だけ動く)。ブロードキャストは `LifecycleStartEffect` + `LocalContentActive` で。
- **ガラス素材を使う**: `Modifier.liquidGlass(shape, tint, strength)`。文字を載せるパネルは `strength >= 1.4`。
- **アイコン描画を変える**: `IconRenderer` を変更したら、スタイルごとに消えるアイコンがないかスモークテストで確認 (smoke2 のクリアアイコンのスクショ)。
- **検証**: push → Android CI 成功を確認 → (PR があれば自動で) Emulator smoke test → ログからスクショを取り出して確認。
