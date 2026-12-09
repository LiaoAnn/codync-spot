# codync-spot

**Spot Bot**：自訂的 Codync Android client，給 Amazon Echo Spot（`rook`，LineageOS 18.1，API 30，32 位元，480×480 圓形螢幕）。

主機（WSL 或 Linux VM）上**不用**裝 Java / Gradle / adb。全部在 `.devcontainer`（docker compose）裡跑。

## 快速開始

```sh
./dev/doctor          # 新機器先跑：檢查 Docker、架構、Tailscale、Spot 連線
./dev/up              # 啟動這個 worktree 的開發容器（第一次會建映像檔，約 5 分鐘）
./dev/check           # 格式 + detekt + lint + 測試 + 建置
./dev/install-spot    # 裝到 Spot 並開啟（有鎖，一次一個）
./dev/screenshot      # Spot 截圖
./dev/round-shots     # 不用裝置：480×480 圓形截圖（screenshots/round/）
```

在 homelab 的共用開發 pool（t3 的 worktree 討論串、Codync bot）裡，同樣的 `./dev/*` 會自動透過
`wt-exec` 在每個 worktree 自己的沙箱執行；沙箱連不到 Spot，最後一關由你在 tailnet 上的電腦裝到 Spot 確認。

也可以用 VS Code「Reopen in Container」。

## 版本怎麼到 Spot 上（自動更新）

- main 每有一個 commit，GitHub Actions（`.github/workflows/spot-release.yml`）就跑測試、建出 release APK，
  在 GitHub 環境 `spot-release`（只有 main 能用）裡用正式鑰匙簽章，發布成 GitHub Release `spot-v<versionCode>`
  （附 `codync-spot-<versionCode>.apk` 和 `spot-release.json`）。簽章那一步不 checkout、不執行 repo 程式碼。
- homelab 的 brain 每 2–3 分鐘查一次 Release，確認簽章是這把鑰匙、內容和說明檔一致，再經 Tailscale 用 adb 裝到 Spot
  （Spot 離線時等它回來再裝）。brain 端的說明、回退（`spot-deploy rollback`）和手動模式：homelab repo 的
  `.agents/skills/brain/spot-deploy.md`。
- Spot 上有兩個 app：自動更新的正式版「Spot Bot」（`dev.codyncspot`），和 `./dev/install-spot` 裝的開發版
  「Spot Bot (dev)」（`dev.codyncspot.dev`，debug 鑰匙）。兩個並存、互不影響。
- app 名稱不用 Codync（upstream 的 `TRADEMARK.md`，#26），但 brain 部署靠的名稱暫時不改：applicationId 和 package
  `dev.codyncspot`、repo `codync-spot`、Release tag `spot-v<N>`。要改需要 homelab 配合（請轉交 Bob）。
- 正式鑰匙不在 git：在 GitHub 環境 `spot-release` 的 secrets，和 brain 上的備份（homelab repo 的 secrets skill）。

給 agent 的規則和所有指令：`AGENTS.md`。Spot 的 adb 設定：`device/rook/README.md`。

## 配對兩台電腦（由你操作）

Spot 只讀取 bot 名單與狀態。每台電腦各自一條連線，直接透過 tailnet，
不用 Codync 雲端或帳號；host 必須沒有加入 Codync 帳號。

1. 在要配對的電腦執行 `codync-host pair`，複製完整的 `codync://pair?...` 連結，
   終端機留著等待核准。連結十分鐘內有效、只能用一次，不要貼到聊天、筆記或 issue。
2. 在能透過 tailnet 連到 Spot、有既有 adb 金鑰的開發機，從 repo 根目錄執行下面一行。
   先用 Bash 的 `set +o history` 關閉歷史紀錄，再把 `<配對連結>` 換成原封不動的完整連結；
   做完可用 `set -o history` 恢復。不要解碼、換行或改動連結。**這一步由你自己做，agent 不執行或經手連結。**

   ```sh
   ./dev/shell 'flock --close -w 600 /locks/spot.lock ./dev/adb shell "am start -n dev.codyncspot/.pairing.PairingActivity --es pairing_link \"<配對連結>\""'
   ```

   這行透過現有的 `./dev/adb`，並持有裝置鎖（與安裝共用，最多等十分鐘）。
   外層單引號保護開發機 shell，裝置端的雙引號保護連結中的 `&`；
   使用 host CLI 原始的 URL 編碼連結，不貼入含未編碼引號、反引號、`$` 或換行的自改文字。
   正式版套件是 `dev.codyncspot`；若要配對獨立的開發版，只把 `-n` 後套件改為
   `dev.codyncspot.dev/dev.codyncspot.pairing.PairingActivity`，類別路徑不變。
3. Spot 會顯示六位數。回到該電腦，確認兩邊數字相同後按 `y`；
   也可用 `codync-host access list` 看請求、`codync-host access approve <6 位數>` 核准。
4. 第二台電腦重複上述步驟。公司電腦的連結需自行複製到可連 Spot 的開發機。
   重新配對同一台會取代該台的舊憑證，其他電腦不受影響。

配對後左右滑動總覽、點角色進單一 bot、往下滑或返回回總覽；長按電腦名稱三秒，
確認後只忘記該台電腦在 Spot 上的資料。憑證由 Android Keystore 保護，重啟不需重新配對。
一台離線只標示該台，保留上次 bot，另一台繼續更新。連不到先檢查 tailnet；
需要調整 ACL 時請轉交 Bob，不由 app 或 agent 修改。

真機確認：兩台配對與 CLI 核准、狀態更新、左右與下滑手感、長按忘記的確認、
角色動畫速度、離線與自動重連、重啟後不用重新配對、沉浸模式與螢幕常亮。
檢查 logcat 不應出現配對連結，檢查時不要把含敏感資料的輸出貼到聊天。
