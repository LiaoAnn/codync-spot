# codync-spot

自訂的 Codync Android client，給 Amazon Echo Spot（`rook`，LineageOS 18.1，API 30，32 位元，480×480 圓形螢幕）。

主機（WSL 或 Linux VM）上**不用**裝 Java / Gradle / adb。全部在 `.devcontainer`（docker compose）裡跑。

## 快速開始

```sh
./dev/doctor          # 新機器先跑：檢查 Docker、架構、Tailscale、Spot 連線
./dev/up              # 啟動這個 worktree 的開發容器（第一次會建映像檔，約 5 分鐘）
./dev/check           # 格式 + detekt + lint + 測試 + 建置
./dev/install-spot    # 裝到 Spot 並開啟（有鎖，一次一個）
./dev/screenshot      # Spot 截圖
```

也可以用 VS Code「Reopen in Container」。

給 agent 的規則和所有指令：`AGENTS.md`。Spot 的 adb 設定：`device/rook/README.md`。
