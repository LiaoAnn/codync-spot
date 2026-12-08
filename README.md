# codync-spot

自訂的 Codync Android client，給 Amazon Echo Spot（`rook`，LineageOS 18.1，API 30，32 位元）。

主機上**不用**裝 Java / Gradle / adb。全部在 Docker 裡跑。

## 建置

```sh
./dev/setup                    # 第一次：建 build 映像檔（之後會自動檢查）
./dev/gradle :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
./dev/gradle :app:testDebugUnitTest
./dev/gradle :app:lintDebug
```

## 裝到 Spot

```sh
./dev/install-spot             # 有鎖，一次只有一個 worktree 能裝
./dev/adb devices
```

細節（連線方式、測試 host）看 `AGENTS.md`。
