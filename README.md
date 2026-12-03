# Freeform window

在相容的 Android 裝置上，用原生 Freeform 模式開啟可移動、可調整大小的浮動視窗（小窗）。已取得 Root 權限的 PixelOS 裝置使用 Magisk／KernelSU 模組；未 Root 的 Pixel 手機則透過 Shizuku 啟用。

## 側邊視窗控制（v0.4.2）

APK 發布後可從 [GitHub Releases](https://github.com/YuNaiAFK/Freeform-window/releases) 下載。這是一般 Android App，**不需要刷入模組**。目前已在 OnePlus PJE110 實測；其他 Pixel／PixelOS 版本須支援 Freeform 並允許 Shizuku 操作工作視窗。

1. 啟動 Shizuku（有 Root 可使用 Root 模式；未 Root 可用無線偵錯），再開啟 Freeform window。
2. 允許「顯示在其他 App 上層」，授權 Shizuku，再點「顯示側邊按鈕」。若更新後或首次授權仍顯示「未就緒」，請重新授權，再關閉並重新開啟 Freeform window。
3. 點畫面右側「‹」，選「開啟 App」即可查看 App 圖示、依名稱或套件名稱搜尋，或在「最近使用」再次開啟先前用過的 App；也可以選「縮成小窗」，直接縮小目前的全螢幕 App。

| 操作 | 用法 |
| --- | --- |
| 移動、貼角 | 拖曳小窗外側上方的「⠿」，拖到螢幕四角再放開會貼齊並縮小。 |
| 調整大小 | 拖曳小窗任一角的外側，不會另外顯示握把圖示。結束拖曳時，支援的系統會依窗寬調整該 App 的 DPI。 |
| 最小化、最大化、關閉 | 點小窗標題列的「−」「□」「×」，也可從側邊面板操作。關閉前請先儲存正在編輯的內容。 |
| 還原 | 點側邊的「還原最小化」，把最近最小化的小窗帶回前景。 |

側邊面板約 4.5 秒未操作會自動收合，只留下可上下拖曳的小標籤。重新開機後需手動啟用。系統安全畫面可能禁止顯示懸浮控制；不支援調整大小或忽略 DPI 變更的 App，仍由系統決定呈現方式。本 App 不會寫入全域 DPI。

### 建置側邊 APK

Windows 需 PowerShell 7、JDK 17 以上版本、Android SDK 36、Build Tools 36.0.0、NDK 28.2.13676358。執行：

```powershell
./sidebar/build.ps1 -Sdk 'C:\Android\Sdk'
```

Android 介面、服務生命週期與 Shizuku IPC 保留 Java；視窗矩形、邊角吸附與 DPI 計算使用 NDK C++／JNI。側邊 APK 建置與運作都不需要 Python。APK 包含 arm64-v8a 與 x86_64 原生程式庫，使用本機測試金鑰簽署。先前 v0.1.0 腳本 ZIP 是獨立版本。

側邊 App 清單與拖曳操作參考 [Mi-Freeform 3.0-preview](https://github.com/sunshine0523/Mi-Freeform/tree/3.0-preview) 的使用方式；本專案使用 Android 原生工作視窗，未移植其虛擬顯示或輸入轉送程式碼。

## PixelOS：安裝 Magisk／KernelSU 模組

1. 在 Magisk 或 KernelSU 管理程式的「模組」頁面，從本機安裝 [模組 ZIP](dist/Freeform-window-v0.1.0-Magisk-KernelSU.zip)，再重新啟動。不需要 LSPosed、Zygisk 或掛載用的 metamodule，也不要透過 Recovery 刷入。
2. 模組會在開機完成後啟用 Freeform 設定。若管理程式有模組操作按鈕，可用它查看狀態；也可以在終端機用「設定」應用程式測試：
   ```sh
   su
   sh /data/adb/modules/freeform_window/freeform.sh status
   sh /data/adb/modules/freeform_window/freeform.sh launch com.android.settings
   ```
3. **停用或解除安裝前，請先還原設定。** 開機完成後，以 Root 權限執行 `sh /data/adb/modules/freeform_window/freeform.sh restore`，接著在管理程式停用或解除安裝模組，再重新啟動。只停用或解除安裝，不會還原已寫入的全域設定。

## 原廠 Pixel：透過 Shizuku 啟用（不需 Root）

1. 在開發人員選項開啟「無線偵錯」，依照 [Shizuku 官方說明](https://shizuku.rikka.app/guide/setup/)配對並啟動服務（Android 11 以上）。在 Shizuku 裡匯出並設定供終端機使用的 `rish`，再從終端機執行並授權。手機重新啟動後，若要再次使用 `rish`，請先啟動 Shizuku。
2. 解壓縮 [Shizuku 腳本 ZIP](dist/Freeform-window-v0.1.0-Shizuku.zip)，將 `freeform.sh` 放進手機的 Download 資料夾。**在 `rish` 內**執行以下指令；若檔案放在其他位置，請調整路徑：
   ```sh
   sh /sdcard/Download/freeform.sh enable
   sh /sdcard/Download/freeform.sh status
   sh /sdcard/Download/freeform.sh launch com.android.settings
   ```
3. 要還原原本的設定，請在同一個 `rish` 環境執行 `sh /sdcard/Download/freeform.sh restore`。

## 確認小窗是否生效

以「設定」是否出現在可移動、可調整大小的獨立視窗為準。`enable_freeform_support=1` 只表示系統設定已開啟，`am start` 成功也只表示系統接受啟動要求。測試前可先從最近使用的應用程式清單滑掉測試目標，避免沿用已開啟的全螢幕視窗。若仍以全螢幕開啟，可重新啟動後再試；若問題持續，該系統版本或應用程式可能限制 Freeform。

本專案不會在最近使用的應用程式清單新增「小窗」按鈕，也不會強制所有應用程式支援調整視窗大小。目前尚未在 PixelOS 或原廠 Pixel 實機驗證。

## 建置

使用 Python 3.9 以上版本執行 `python build.py`，即可在 `dist` 產生兩個 ZIP。不需要 Android SDK；Shizuku 版本是終端機腳本，不是 APK。

參考：[AOSP Freeform 設定實作](https://android.googlesource.com/platform/frameworks/base/+/a42e14ce6379/services/core/java/com/android/server/wm/ActivityTaskManagerService.java)、[Magisk 模組指南](https://topjohnwu.github.io/Magisk/guides.html)、[KernelSU 模組指南](https://kernelsu.org/guide/module.html)。
