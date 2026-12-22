# Head Up 開發交接 · 2026-12-23

本分支收錄 Head Up 1.0.0（10000）開發快照。僅有姿勢偵測、帳號和會員管理的相關程式與文件變更，保留上游專案結構。詳見[版本紀錄](docs/CHANGELOG.md)及[歷次提交](docs/VERSION_HISTORY.md)。

## 新電腦開始開發

以 Android Studio 開啟 [examples/pose_landmarker/android](examples/pose_landmarker/android)，使用相容的 Gradle JDK、Android SDK Platform 36 和隨附的 Gradle Wrapper 9.5.0。第一次同步需要下載相依套件。四個 MediaPipe 模型已放入 app/src/main/assets。

Windows PowerShell 在 android 目錄執行

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

macOS 和 Linux 使用 `./gradlew` 取代 `.\gradlew.bat`。

- 開發版使用原套件識別碼，Android 模擬器預設連線至本機後端。參閱[帳號及資料中心說明](examples/pose_landmarker/android/app/backend/README.md)與[部署文件](examples/pose_landmarker/android/app/backend/DEPLOYMENT.md)。
- Play 離線候選版採用 `com.anglezero.headup`。使用 `./gradlew :app:testDebugUnitTest :app:assembleRelease :app:bundleRelease -PheadupPlayOffline=true` 建置。Release 合併專用資源與權限設定。未配置原上傳金鑰時不可將建置結果當成已簽署的更新。版本尚未提交 Google Play。
- 程式保留晴金龍動畫、姿勢趨勢、復健及護眼引導。多點視距校準及進一步偵測精度改善仍在規劃中，參見 [App 測試說明](examples/pose_landmarker/android/app/docs)。
- 官網由 [codex/headup-version-control](https://github.com/AngleZero-collab/Head-Up/tree/codex/headup-version-control) 分支維護。此分支不部署官網。

## 後端開發

進入 [app/backend](examples/pose_landmarker/android/app/backend)，安裝 Python 3.11。Windows 可使用 `.\start_dev_backend.ps1`，其他環境建立虛擬環境，安裝 requirements.txt，再執行 `python run_local.py`。本機資料中心位於 http://127.0.0.1:8000/dashboard 。

開發時只使用本機或隔離測試資料。設定檔範例為 .env.example。請勿提交實際 .env、會員資料庫、私鑰、登入憑證、備份或健康紀錄。
