# Echo Spot（2017）從零設定 Runbook：給 agent 照著復現

> **在這個 repo 裡**：手冊裡的 `files/adb-tailnet.sh`、`files/adb-tailnet.rc` 就是本資料夾的
> `adb-tailnet.sh`、`adb-tailnet.rc`（SHA256 與第 10 節相同，2026-12-09 已核對）。
> `files/spot-wifi.bat` / `spot-wifi.ps1` **不在 repo 裡**，在設定第一台的那台 Windows 電腦上。
> 這份手冊要在 **Windows + PowerShell** 上執行，不是在 dev container 裡。

目標：把一台**原廠**的一代 Echo Spot，設定成跟 2026-12-09 第一台完全一樣的狀態：

- LineageOS 18.1（Android 11），已解鎖 bootloader，有 TWRP
- 連上 Wi-Fi、時區是台北、已加入 Tailscale tailnet，開機自動連線
- 開機後 adb 自動開在 TCP 5555，**只有 tailnet 連得到**，區網連不到
- 接著 AC 電源時螢幕常亮，避免螢幕關閉後 Wi-Fi 不會自己連線

本文件裡的每一步都在第一台實際做過、驗證過，除非特別標註「未驗證」。

---

## 0. 給執行這份文件的 agent

- **標示 👤 的步驟只能由使用者動手**，例如拆機、按實體按鍵、在 Spot 上點選、登入帳號、輸入 Wi-Fi 密碼。做到這些步驟時，要停下來，用一句話告訴使用者要做什麼，等他回覆完成。
- **不要說出還沒驗證的狀態**。例如「已進入 fastboot」「USB 已連線」，一定要先用指令確認過才能講。
- **不要在對話裡要 Wi-Fi 密碼或任何帳號密碼**，改用第 7 步的本機腳本。
- 每做完一個階段，就用該階段的「驗收」指令確認，再進到下一個階段。
- 環境是 Windows 電腦，使用 PowerShell。下文的 `$adb`、`$fb` 是 platform-tools 和 amonet 包裡的執行檔。
- **adb 金鑰一定要固定存放**：設定 `$env:ANDROID_USER_HOME` 指到一個固定資料夾，每次呼叫 adb 前都要設。第一台就遇過這個問題：沒設的話，每次 adb daemon 重啟都會產生新的金鑰，Spot 會一直顯示 `unauthorized`。

## 1. 需要準備的東西

| 項目 | 說明 |
|---|---|
| Echo Spot **一代**（2017，型號 VN94DQ，代號 rook） | 2024 年的新款 Echo Spot 不能刷 |
| 原廠 12V 1.25A 變壓器 | 接頭 4.0×1.7mm、中心正極。用 5V USB 供電會不斷重開機 |
| **能傳資料的 micro-USB 線** | 第一台時，第一條線只能充電，電腦完全沒有偵測到 |
| 小螺絲起子、撥片 | 拆背蓋用，可參考 iFixit 的 Echo Spot 拆解第 3 步 |
| Windows 電腦，裝好 Tailscale 並登入同一個 tailnet | 也要能上網下載檔案 |

## 2. 下載的檔案（固定版本，並驗證雜湊值）

| 檔案 | 來源 | SHA256 |
|---|---|---|
| amonet-rook-v2.0.0.zip | XDA 4754878 附件：`https://xdaforums.com/attachments/amonet-rook-v2-0-0-zip.6374234/` | `BE856BA4C880FC2B8664D326D7B9CBE8E2F74D2CC82718CC4AA6A895C0E2418F` |
| lineage-18.1-20251108-UNOFFICIAL-rook.zip（474,757,106 bytes） | `https://github.com/amazon-oss/releases/releases/download/lineage-18.1-rook-v0.3/lineage-18.1-20251108-UNOFFICIAL-rook.zip` | `2755428c124df88ffd3bc6a9c36db16bbe3b7e639883fd1092dc839ac5ae9d13`（與同 release 的 `.sha256sum` 檔一致。注意：release 頁面內文寫的雜湊值是錯的，是從 v0.2 複製過來的） |
| Google USB Driver r13 | `https://dl.google.com/android/repository/usb_driver_r13-windows.zip` | `360B01D3DFB6C41621A3A64AE570DFAC2C9A40CCA1B5A1F136AE90D02F5E9E0B`（.cat 檔有 Google LLC 簽章） |
| platform-tools（adb） | `https://dl.google.com/android/repository/platform-tools-latest-windows.zip` | 這是 latest 版，沒有固定雜湊值 |
| Tailscale 1.104.7（F-Droid，versionCode 299086440） | `https://f-droid.org/repo/com.tailscale.ipn_299086440.apk` | 安裝後要確認 `primaryCpuAbi=armeabi-v7a` |
| 本資料夾的 `files/` | 開機腳本和 Wi-Fi 腳本，見第 10 節 | 見第 10 節 |

> 大檔案請用 PowerShell 的 `Invoke-WebRequest -OutFile` 下載，下載後一定要比對雜湊值。

---

## 3. 原廠韌體：確認版本，必要時先更新

amonet 只支援 **Fire OS 5.5.6.9 / 5.5.5.2 / 5.5.3.4**，其他版本會被拒絕。判斷方式是看 LK build，5.5.6.9 的各個 build 都是 `c1c79aa-20220824`。

1. 👤 開機、接上 Wi-Fi，登入任何一個 Amazon 帳號完成初始設定。
2. 查版本，兩種方法擇一：
   - 👤 在 Spot 上進「設定 → Device Options → Device Software Version」。
   - 用使用者瀏覽器的 Amazon 登入狀態查：`GET https://alexa.amazon.com/api/devices-v2/device?cached=false`，找 `deviceFamily == "ROOK"` 那一筆的 `softwareVersion`。
3. 版號對照（來源 ftvdb）：
   - 5.5.3.4 = `647591020`
   - 5.5.6.9 = `690916520`、`690917620`、`690918020`、`690918120`
   - 第一台收到時是 `687817520`，這個版號查不到對應版本。
4. 版號不是 `6909…` 開頭的話，👤 在「Check for Software Updates」執行更新，等它自動重開機。第一台更新完是 `690918120`。
5. 驗收：版號是 `6909` 開頭。

## 4. 拆機，連上電腦，進 fastboot

1. 👤 拆開背蓋，找到裡面的 micro-USB 孔。
2. 👤 進 fastboot：接上 AC 電源後，**馬上同時按住 音量+、音量−、靜音**，直到螢幕出現 `=> FASTBOOT mode...`。
3. 👤 用能傳資料的線把 Spot 接到電腦，**插在主機背板的 USB 孔**。
4. 檢查電腦有沒有看到 Spot：
   ```powershell
   Get-PnpDevice -PresentOnly | ? { $_.InstanceId -like 'USB\*' } | ft Status,Class,FriendlyName,InstanceId
   Get-WinEvent -LogName 'Microsoft-Windows-Kernel-PnP/Configuration' -MaxEvents 10 | ft TimeCreated,Id,@{n='Dev';e={$_.Properties[0].Value}}
   ```
   - **完全沒有新的裝置事件**：是只能充電的線，或是線插錯了電腦。
   - **出現 `USB\VID_0000&PID_0002`「未知的 USB 裝置（要求裝置描述元失敗）」**：接觸不良。👤 重新插拔兩端，或換一個 USB 孔。第一台就是這樣解決的。
   - **出現 `USB\VID_0BB4&PID_0C01\<序號>`、名稱 Android、Code 28**：電腦已經看到了，只差驅動程式，進行下一步。
5. 安裝驅動程式。Google 的驅動程式不認得 Amazon 的 VID，所以要手動指定：
   - 開裝置管理員（`devmgmt.msc`）。
   - 👤 在「其他裝置 → Android」按右鍵 → 更新驅動程式 → 瀏覽電腦上的驅動程式 → 讓我從清單中挑選 → 顯示所有裝置 → 從磁片安裝 → 選 `usb_driver\android_winusb.inf`。
   - 型號選 **Android Bootloader Interface**。跳出相容性警告時按「是」。
6. 驗收，以下都是唯讀指令，不會寫入任何東西：
   ```powershell
   & $fb devices                    # 出現 <序號>  fastboot
   & $fb getvar product             # ROOK
   & $fb getvar lk_build_desc       # c1c79aa-20220824_171625
   & $fb getvar unlock_status       # false
   ```
   `$fb` 是 `amonet\bin\fastboot.exe`。

## 5. 用 amonet 解鎖（使用者執行，不能中斷）

1. 👤 雙擊 `amonet\fastbrick.bat`。確認畫面上顯示 `Detected: ROOK` 和 LK build 後，輸入大寫 `YES`。
2. **輸入 YES 之後，過了 10 秒就不能拔線、不能斷電、不能關視窗、不能按任何鍵**。可能要等最多 5 分鐘，Spot 會自己重開進 TWRP。
3. 腳本會自己擋掉不該刷的情況：顯示 `Device mismatch` 或 `eMMC-RO` 時會停下來，Spot 不會被修改。遇到時回報給使用者。
4. 驗收：
   ```powershell
   & $adb devices -l                       # <序號>  recovery product:omni_rook
   & $adb shell getprop ro.twrp.version    # 3.7.0_9-0
   ```

## 6. 刷 LineageOS 18.1

在 TWRP 裡用 adb 操作。注意：`adb shell twrp ...` 有時會報 `more than one device`，加上 `-s <序號>` 就好。

```powershell
& $adb -s $S shell "twrp wipe system; twrp wipe cache; twrp wipe dalvik; twrp wipe data"
& $adb -s $S push lineage-18.1-20251108-UNOFFICIAL-rook.zip /sdcard/lineage-rook.zip
& $adb -s $S shell "sha256sum /sdcard/lineage-rook.zip"   # 要和第 2 節的雜湊值一樣
& $adb -s $S shell "twrp install /sdcard/lineage-rook.zip" # 結尾要出現 script succeeded
& $adb -s $S shell "rm /sdcard/lineage-rook.zip"
& $adb -s $S reboot
```

- 原廠的 data 大約 1.1 GB，解鎖時**不會**被清掉，所以一定要執行上面的 wipe data。
- 開機完成後，電腦會看到 `USB\VID_1949&PID_0331`，名稱是 Echo Spot，類型是 MTP。這代表系統起來了，但 adb 還沒開。
- 這個 ROM **沒有設定精靈**，開機後直接進桌面。

## 7. 在 Spot 上的基本設定

1. 👤 開啟 USB 偵錯：設定 → 關於平板電腦 → 連點「版本號碼」7 下 → 系統 → 開發人員選項 → 打開 **USB 偵錯**。第一次連線時，在 Spot 上勾「一律允許」再按允許。
2. 驗收：
   ```powershell
   & $adb -s $S shell getprop ro.lineage.display.version
   ```
   要回傳 `18.1-20251108-UNOFFICIAL-rook`。
3. **Wi-Fi**：內建鍵盤打數字有 bug，透過 scrcpy 用電腦鍵盤打也一樣會出錯。所以不要在螢幕上輸入密碼：
   - 👤 執行 `files/spot-wifi.bat`。先修改 `spot-wifi.ps1` 裡的序號和 `ANDROID_USER_HOME`，見第 10 節。
   - 腳本會用 `Read-Host -AsSecureString` 讓使用者在電腦上輸入密碼，再執行 `cmd wifi connect-network <SSID> wpa2 <pw>`。密碼不會經過 agent。
   - 驗收：`cmd wifi status` 顯示 `Wifi is connected to "<SSID>"`，而且 ping 1.1.1.1 會通。
4. **時區**：
   ```
   adb shell "settings put global auto_time_zone 0; service call alarm 3 s16 Asia/Taipei"
   ```
   驗收：`getprop persist.sys.timezone` 是 `Asia/Taipei`。
5. （選用）畫面鏡像：用 scrcpy 5.0.1，要加 `--no-audio`，因為這台沒有 opus 編碼器，不加會失敗。也要把環境變數 `ADB` 指到同一個 adb。

## 8. Tailscale

1. 安裝：`adb install tailscale-1.104.7.apk`，裝完確認 `dumpsys package com.tailscale.ipn | grep primaryCpuAbi` 是 `armeabi-v7a`。
2. 啟動：`adb shell monkey -p com.tailscale.ipn -c android.intent.category.LAUNCHER 1`。
3. 第一次啟動會跳出「Connection request」對話框，要按 OK。可以用 `input tap 340 371` 點，**但要先截圖確認座標**。
4. 登入：圓形小螢幕很難操作，改從 logcat 抓登入網址，到電腦的瀏覽器開：
   ```
   adb shell "logcat -d | grep -o -E 'https://login\.tailscale\.com/a/[A-Za-z0-9]+' | tail -1"
   ```
   👤 使用者用**原本 tailnet 的帳號**登入。（第一台用的是 tailnet 擁有者的 GitHub 登入）。**選錯登入方式會建出一個新的 tailnet**。登入後按 Connect。
5. 開機自動連線，以下兩項設定都需要：
   ```
   adb shell "settings put secure always_on_vpn_app com.tailscale.ipn; settings put secure always_on_vpn_lockdown 0"
   adb shell "cmd appops set com.tailscale.ipn RUN_ANY_IN_BACKGROUND allow"
   ```
6. 在 Spot 上回到 Tailscale 主畫面（`input keyevent KEYCODE_BACK`），把登入用的瀏覽器分頁關掉。
7. 驗收：
   - `ip -4 addr | grep "inet 100."` 能看到 100.x 位址。介面名稱可能是 tun0 或 tun1，**每次開機都可能不一樣**。
   - 從電腦 `tailscale ping <Spot 的 100.x>` 有回應。
   - 從 Spot `ping brain` 會解析成 `*.ts.net` 並且有回應。
   - 第二台的 tailnet 名稱會自動變成 `echo-spot-1` 之類，要記下它的 100.x IP。

## 9. 螢幕常亮，永不變暗（也修正冷開機時 Wi-Fi 不會連線的問題）

Spot 一直插著電，當顯示器用，所以螢幕永遠亮著、不變暗、不進螢幕保護程式：

```
adb shell svc power stayon true                                   # stay_on_while_plugged_in=7（AC、USB、無線充電）
adb shell settings put system screen_off_timeout 2147483647       # 最長；拔掉電源時也不會自己關螢幕
adb shell settings put secure screensaver_enabled 0               # 螢幕保護程式（原本插座架上會啟動時鐘）
```
- 原因：第一台冷開機時，螢幕在開機約 10 秒後關閉，**螢幕關著時 Wi-Fi 不會連線**，要等螢幕被點亮後 3 秒才連上。Tailscale 也會因為一直沒有網路，2 分鐘後被系統當成閒置 app 停掉。
- 不需要改的：自動亮度本來就關著（`screen_brightness_mode=0`）；`dim_screen=1` 只在逾時前變暗，逾時到不了；鎖定畫面（滑動解鎖）只在螢幕關掉後才出現。
- 驗收：不碰 Spot 超過 60 秒後，`adb shell dumpsys power | grep -E "mWakefulness=|mUserActivitySummary"` 是 `Awake` 和 `0x1`（全亮；`0x2` 是變暗、`0x4` 是螢幕保護）。
- 第一台設定前的原值：`screen_off_timeout=60000`、`stay_on_while_plugged_in=1`、`screensaver_enabled=1`（`screensaver_activate_on_dock=1`，元件 `com.google.android.deskclock/com.android.deskclock.Screensaver`）。
- 代價：這款面板已知有殘影問題，app 要避免長時間不動的亮色畫面。還原見第 15 節。
- app 自己也應該在畫面顯示時保持螢幕常亮（`FLAG_KEEP_SCREEN_ON`，issue #8），重置裝置後才不會失效。
- `dumpsys deviceidle whitelist +com.tailscale.ipn` **重開機後不會保留**，不要依賴這一項。

## 10. adb over network，只開放給 tailnet（要進 TWRP）

這台沒有 Magisk、沒有 su、也沒有 init.d，所以要在 system 分割區**新增**一個 init 服務。只新增兩個檔案，不修改任何既有檔案。

腳本採「失敗時保持關閉」的設計：先加好 iptables 規則，確認規則存在之後，才設定 `service.adb.tcp.port=5555` 並重啟 adbd。之後每 60 秒檢查一次規則，規則不見而且補不回來時，就把 5555 關掉。

**刻意不使用** `persist.adb.tcp.port`，因為 adbd 一開機就會開 5555，那時防火牆規則還沒加上，會有一段時間沒有保護。

| 檔案（本資料夾 `files/`） | 放到 Spot 的位置 | 擁有者 / 權限 | SHA256 |
|---|---|---|---|
| `adb-tailnet.sh` | `/system/bin/adb-tailnet.sh` | root:shell 0755 | `4316AF189EEA64FEA49FC636F7892814D0430BD7171EC96A484075CAEDDFC513` |
| `adb-tailnet.rc` | `/system/etc/init/adb-tailnet.rc` | root:root 0644 | `0807E56AAF869C3FE90C005E230B39D98188A21D68B2985CEF62C158B8344B42` |

規則：
- `iptables  -I INPUT 1 -p tcp --dport 5555 ! -s 100.64.0.0/10 -j DROP`
- `ip6tables -I INPUT 1 -p tcp --dport 5555 ! -s fd7a:115c:a1e0::/48 -j DROP`

規則用**來源 IP** 判斷，不用介面名稱，因為 tun 的名稱會變。

安裝步驟。需要 USB，因為 TWRP 裡沒有 Tailscale：

```powershell
& $adb -s $S reboot recovery          # 等到 adb devices 顯示 recovery
& $adb -s $S shell "twrp mount system"
& $adb -s $S push files\adb-tailnet.sh /tmp/adb-tailnet.sh
& $adb -s $S push files\adb-tailnet.rc /tmp/adb-tailnet.rc
& $adb -s $S shell 'set -e; mount -o rw,remount /system_root; R=/system_root/system
cp /tmp/adb-tailnet.sh $R/bin/adb-tailnet.sh; chown root:shell $R/bin/adb-tailnet.sh; chmod 0755 $R/bin/adb-tailnet.sh
cp /tmp/adb-tailnet.rc $R/etc/init/adb-tailnet.rc; chown root:root $R/etc/init/adb-tailnet.rc; chmod 0644 $R/etc/init/adb-tailnet.rc
chcon u:object_r:system_file:s0 $R/bin/adb-tailnet.sh $R/etc/init/adb-tailnet.rc
sh -n $R/bin/adb-tailnet.sh && echo syntax-ok; tail -c1 $R/etc/init/adb-tailnet.rc | od -c
sync; mount -o ro,remount /system_root'
& $adb -s $S reboot
```

- 這台是 system-as-root，system 分割區掛在 `/system_root`，實際的 system 目錄是 `/system_root/system`。
- rc 檔**最後一定要有換行**。第一台上傳時少了換行，後來才補上。
- `seclabel u:r:su:s0`：userdebug 的 sepolicy 裡有 `su` 這個 type，可以用 `grep -c "(type su)" /system_root/system/etc/selinux/plat_sepolicy.cil` 確認。

`files/spot-wifi.ps1` 要先改兩個地方，才能給新的 Spot 用：`$s` 改成新的序號，`ANDROID_USER_HOME` 改成你固定存放 adb 金鑰的資料夾。

## 11. 最終驗收（要測兩種開機方式）

測試機最好**同時連著 tailnet 和同一個 Wi-Fi**，這樣可以從同一台分別測兩條路。

1. **熱重開**：`adb reboot`，不要碰 Spot。
2. **冷開機**：👤 拔掉電源再插回去，**不要碰螢幕，也不要開 Tailscale**。拔掉 USB。
3. 兩種情況都要通過以下檢查：
   ```powershell
   # TCP 檢查：tailnet 要 OPEN，區網要 TIMEOUT（被丟掉，不是被拒絕）
   $c=New-Object Net.Sockets.TcpClient; $r=$c.BeginConnect('<100.x>',5555,$null,$null); $r.AsyncWaitHandle.WaitOne(3000); $c.Connected
   & $adb connect <100.x>:5555           # connected
   & $adb -s <100.x>:5555 shell getprop service.adb.tcp.port   # 5555
   ```
   從區網連 `<區網 IP>:5555` 要 timeout，`adb connect` 15 秒內都沒有回應。
4. 用 logcat 確認 Wi-Fi 和 Tailscale 是自己連上的：
   ```
   logcat -b all -d -v time | grep -E "BOOT_COMPLETED\]|screen_toggled|going from UNKNOWN to CONNECTED|Established by com.tailscale|MainActivity|Stopping service due to app idle|TIME_SET"
   ```
   - 不應該出現 `MainActivity`，出現就代表有人手動開過 Tailscale。
   - 不應該出現 `screen_toggled 0`。
   - 冷開機時，會先看到時鐘是 2025-11-09，然後出現 `TIME_SET`，之後才會有 `Established`。
5. 第一台的實測數據：
   - 熱重開：開機後 4 秒 Wi-Fi 連上，7 秒 Tailscale 連上，46 秒後可以從 tailnet 連 adb。
   - 冷開機：開機後 27 秒 Wi-Fi 連上，接著時間校正，3 秒後 Tailscale 連上，大約 1 分鐘可以從 tailnet 連 adb。

## 12. 收尾

- **Amazon 帳號**：在 amazon.com 的「Manage Your Content and Devices → Devices」，對這台按 **Deregister**。完成後 `alexa.amazon.com/api/devices-v2/device` 不應該再列出這台的序號。
- **開發人員選項的「Disable adb authorization timeout」**：預設是關閉的，代表 7 天沒連過的電腦會被撤銷授權。要不要打開，問使用者。
- **「Rooted debugging」維持關閉**，這套設定用不到它。

## 13. 多台同時使用時要注意（未驗證）

- **MAC 位址重複**：這個 ROM 每台的 wlan0 MAC 都是 `00:90:4c:1a:09:00`。兩台接同一個 Wi-Fi 會互相干擾。XDA 的 LineageOS 討論串（4762459）裡，Mr-MoonPie 提供了 `rook-macfix-addon-v3.zip`，可以在 TWRP 刷入。**第一台沒有用過這個檔案，要先看內容才能刷**。
- 每台的 tailnet 名稱和 100.x IP 都不一樣，開機腳本是通用的，不用修改。

## 14. 已知限制（這個 ROM，來源是 XDA 4762459 第一篇）

- 藍牙不穩定、相機不能用、靜音實體開關沒有作用（靜音鍵兼當電源鍵）。
- SELinux 是 permissive 模式，**不要存敏感資料**。
- 不支援 WPA3。電池讀數是假的，固定顯示 100%。
- 一代機常見螢幕閃爍和殘影，這是硬體問題，不是 ROM 造成的。
- 以後**更新或重刷 LineageOS 時，第 10 節的兩個檔案會被覆蓋掉**，要重新安裝。第 8 和第 9 節的設定存在 data 分割區，會保留下來。

## 15. 還原方式

- 移除 adb over network：進 TWRP，刪掉 `/system_root/system/bin/adb-tailnet.sh` 和 `/system_root/system/etc/init/adb-tailnet.rc`。
- 取消 Tailscale 開機自動連線：`settings delete secure always_on_vpn_app`。
- 取消螢幕常亮（回到第一台的原值）：`settings put system screen_off_timeout 60000`、`settings put global stay_on_while_plugged_in 1`（插電時仍常亮，Wi-Fi 才會自己連線；`0` 則完全不常亮）、`settings put secure screensaver_enabled 1`。
- 刷回原廠系統：XDA 4754878 有提供原廠韌體，可以用 TWRP 刷入。TWRP 會擋掉可能破壞解鎖的分割區。
