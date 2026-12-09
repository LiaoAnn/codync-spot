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
