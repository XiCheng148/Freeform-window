# Freeform window

從螢幕側邊選擇 App，開成可拖曳、可縮放的小窗。玩遊戲時，如果背景原本就隱藏狀態列，開小窗也不會把狀態列叫出來。

## 安裝

1. 從 [GitHub Releases](https://github.com/YuNaiAFK/Freeform-window/releases) 下載已發布的 APK。這是一般 Android App，**不用刷機**。
2. 啟動 [Shizuku](https://shizuku.rikka.app/guide/setup/)。已 Root 的裝置可用 Root 模式，未 Root 可用無線偵錯；是否能開啟小窗仍取決於 ROM 是否允許在獨立顯示上啟動 App。
3. 開啟 Freeform window，授權 **顯示在其他 App 上層**及 **Shizuku**，再點 **顯示側邊按鈕**。如果授權後仍顯示「未就緒」，關閉並重新開啟 Freeform window。

### Pixel 顯示「此顯示不屬於 Freeform window」

若你使用 Shizuku 無線偵錯並遇到這個訊息，請更新至 v0.6.3 以上。舊版在 App 內建立私有顯示，但 Shizuku 的 shell 程序看不到其他 UID 擁有的私有顯示。新版由同一個已授權的 Shizuku 服務建立顯示與啟動小窗，仍不鏡像主螢幕，不需要 Root 或刷機。更新後請確認 Shizuku 正在執行，再重新開啟 Freeform window。

更新時請直接覆蓋安裝，不要先解除安裝。更新後開啟 Freeform window，等「正在確認連線」結束即可使用既有授權，不必例行重啟 Shizuku。

若仍顯示「尚未授權」或「已授權，但服務尚未確認」，先到 Shizuku 的「應用程式管理」確認 Freeform window 是否已獲准。若連管理清單也未顯示 Freeform window，再從 Shizuku 選單停止並重新啟動服務；這會暫時中斷正在使用它的 App。

## 開啟與操作小窗

點螢幕右側的 **‹** 直接開啟 App 清單。清單有圖示，可依名稱或套件名稱搜尋；開過的 App 會出現在 **最近使用**，記錄保留在手機本機。清單閒置會自動收合，搜尋輸入時則會保持開啟。

可從側邊欄同時開啟最多 **四個不同 App**。新增小窗時，畫面上可見的小窗會並排或排成格狀，之後仍可各自拖曳和縮放。再次選擇同一個 App 會還原它原本的小窗；關閉一個小窗不會關閉其他小窗。

| 想做什麼 | 怎麼操作 |
| --- | --- |
| 移動 | 拖曳小窗外側上方的 **⠿**。畫面會跟著手指，可以拖出螢幕一部分；小窗不會完全移出畫面。 |
| 調整大小 | 拖曳邊框外側：左／右只改寬度，上／下只改高度。從左上、右上、左下或右下拖曳可同時調整寬高，對角保持不動。四角觸控區跨在邊角內外，不顯示圖示。 |
| 貼角縮小 | 拖著 **⠿** 移到螢幕角落，放手才貼齊並縮小。 |
| 最小化、最大化、關閉 | 使用小窗上方的 **−／□／×**。最小化後，從側邊清單點 **還原最小化的小窗**。關閉前請先儲存資料。 |

小窗外仍可操作背景 App。要完全關閉側邊按鈕，可在通知列點「隱藏」，或回到 Freeform window 設定頁停用；重新開機後需手動啟用。

點小窗外面可繼續操作背景 App；小窗內容會變成 **85% 透明**，不會最小化。如果鍵盤正在輸入小窗內的欄位，點鍵盤時小窗維持不透明；鍵盤若改為輸入背景 App，則不會保留小窗的不透明狀態。點回小窗也可恢復不透明，標題列不受影響。

從桌面、最近使用的 App 或其他入口，把同一個 App 切到手機主畫面時，小窗會自動關閉；主畫面上的 App 不會被關掉。切去不同的 App 則會保留小窗。

## 模式與相容性

自 v0.6.0 起，APK 只使用私有虛擬顯示開小窗，不再提供 Android 原生 Freeform 模式。App 內容在自己的顯示上執行，不鏡像主畫面，也不更改全域狀態列或 DPI 設定。背景原本顯示的狀態列仍會照常顯示。如果舊版原生小窗還留在畫面上，請先關閉它。

小窗支援單指觸控，不支援多指手勢。小窗能否使用系統軟鍵盤，取決於 ROM 與輸入法是否支援次要顯示的輸入。某些 App 不允許在次要顯示開啟，受保護的內容也可能無法顯示。已在 OnePlus PJE110 實測；其他 ROM、原廠 Pixel 與未 Root 裝置的相容性尚需實機驗證。

## 歷史版本

已發布的版本可在 [GitHub Releases](https://github.com/YuNaiAFK/Freeform-window/releases) 下載；較早未單獨發布的 APK 收錄於 [歷史 APK 封存](https://github.com/YuNaiAFK/Freeform-window/releases/tag/archive-apks)。

## 建置 APK

Windows 需要 PowerShell 7、JDK 17 以上、Android SDK Platform 36、Build Tools 36.0.0、NDK 28.2.13676358。

```powershell
./sidebar/build.ps1 -Sdk 'C:\Android\Sdk'
```

APK 產生在 `dist/`，包含 `arm64-v8a` 和 `x86_64`，由本機測試金鑰簽署。APK 建置與執行都不需要 Python。加上 `-GeometryTest` 可同時在 `sidebar/out/` 產生 ARM64 幾何測試程式。

共用 Java 手勢控制透過螢幕座標追蹤手指；C++ 計算矩形、邊界、吸附與 DPI。拖曳時先更新呈現位置與畫面大小，放手後再貼角或重新配置虛擬顯示尺寸。手勢流程參考 [Mi-Freeform 3.0-preview](https://github.com/sunshine0523/Mi-Freeform/blob/3.0-preview/freeform-server/src/main/java/io/sunshine0523/freeform/ui/freeform/TouchListener.kt)，由本專案獨立實作。

舊的 [Magisk／KernelSU 模組與 Shizuku 腳本](https://github.com/YuNaiAFK/Freeform-window/tree/v0.4.2/dist) 僅供查閱，不是這版 APK 的安裝前置步驟。
