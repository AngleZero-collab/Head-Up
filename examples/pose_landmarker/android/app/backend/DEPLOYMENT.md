# Head Up 雲端部署與交接 · 2026-12-13

這份交付尚未公開上線。直接開啟 `Head-Up-Live-Preview.html` 可在離線環境操作範例資料。隨附 APK 連到裝置的 127.0.0.1，供 USB 開發測試。兩者都不會連到正式會員資料庫。

## 1. 準備正式服務

準備常駐 Linux 主機、Docker Compose、Python 3、網域和可寄信的 SMTP 帳戶。將 DNS 指向主機，只對外開放網站所需的 TCP 80 和 443，資料庫與 API 留在內部網路。請先在隔離環境用測試帳號驗收。

在另一台安全裝置執行 `age-keygen -o headup-private.key`，妥善保存私鑰。只有以 `age1` 開頭的公鑰需要提供給伺服器。解壓後在含有 compose.yaml 的目錄執行下列指令。

```sh
python3 configure_cloud.py
docker compose --env-file .env.cloud config --quiet
docker compose --env-file .env.cloud up -d --build
docker compose --env-file .env.cloud ps
docker compose --env-file .env.cloud logs --tail=10 backups
```

設定工具產生獨立的資料庫密碼、登入密鑰和存檔加密金鑰。使用 SMTP 587 STARTTLS 或 465 TLS。將 `.env.cloud` 加密離線保存，勿提交、分享或任意重建。更換 BACKUP_ENCRYPTION_KEY 會讓舊存檔無法解密。初始管理員只在沒有管理員且信箱未被註冊時建立。確認登入並完成信箱驗證後，從設定檔移除 ADMIN_EMAIL 和 ADMIN_PASSWORD，重新執行上述 up 指令。

確認 `https://你的網域/health` 和 `https://你的網域/dashboard`，實測收信、密碼重設、未授權拒絕及不同帳號的可見範圍。網址需替換成真實網域。這套設定用 [Caddy 自動 HTTPS](https://caddyserver.com/docs/automatic-https) 和 [Compose 啟動順序](https://docs.docker.com/compose/how-tos/startup-order/)。

## 2. 讓手機脫離 USB

在 Android 專案根目錄用實際 HTTPS 網址建置，保留結尾斜線。

```powershell
.\gradlew.bat :app:assembleDebug "-PheadupApiBaseUrl=https://api.example.org/"
```

正式發行請在本機 Gradle 使用者設定填入同一個 headupApiBaseUrl，並用原發行金鑰簽署新版。確認手機關閉 USB、改用行動網路後仍能登入。使用者在「設定 → 雲端與帳號」驗證信箱並開啟即時分享。手機前景或監控中約每 8 秒回報一次，管理頁「即時監控」每 5 秒更新。超過 30 秒未收到回報顯示離線。當日時間指姿勢監控時間。歷史報表另行同步，與最新回報不同步至同一秒。

換機前先用舊機成功備份。新機登入同一帳號後手動還原，核對姿勢歷史、寵物、裝備、孵蛋及課程紀錄。還原會合併歷史並套用雲端遊戲進度，版本衝突時先確認保留哪份。帳密、影像和鏡頭校準不移轉。自動備份需使用者開啟，約每 6 小時排程一次，實際執行取決於網路、電量和系統排程。請勿先清除舊機或解除安裝。

## 3. 備份及災難還原

backups 容器每小時檢查，以 UTC 日期每天產生一份加密 [PostgreSQL 備份](https://www.postgresql.org/docs/16/backup-dump.html)，保留約 14 天。確認 `private-dumps` 有非空白的 .dump.age 檔案。這是同機磁碟，主機損壞時仍可能遺失，正式使用前另行設定異地複製及失敗告警。

請先在隔離環境以原本的存檔加密金鑰及全新空白資料庫演練還原。先只啟動 database，確認健康後在 Bash 執行以下範例，替換檔案路徑。私鑰應留在受控的還原環境。

```sh
set -eo pipefail
docker compose --env-file .env.cloud up -d --wait database
age -d -i /secure/headup-private.key /secure/headup-YYYY-MM-DD.dump.age | docker compose --env-file .env.cloud exec -T database pg_restore --exit-on-error --single-transaction --no-owner --no-acl -U headup -d headup
docker compose --env-file .env.cloud up -d --build
```

確認管理員、歷史筆數、存檔解密及新機還原後再切換。這套流程不會自動搬移本機 SQLite 或手機資料。尚未驗證正式主機、外部寄信、整套容器和實機跨裝置換機。

