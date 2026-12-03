# Freeform window

從螢幕側邊選擇 App，開成可拖曳、可縮放的小窗。玩遊戲時，如果背景原本就隱藏狀態列，開小窗也不會把狀態列叫出來。

## 安裝

1. 從 [GitHub Releases](https://github.com/YuNaiAFK/Freeform-window/releases) 下載已發布的 APK。這是一般 Android App，**不用刷機**。
2. 啟動 [Shizuku](https://shizuku.rikka.app/guide/setup/)。已 Root 的裝置可用 Root 模式，未 Root 可用無線偵錯；是否能開啟小窗仍取決於 ROM 是否允許在獨立顯示上啟動 App。
3. 開啟 Freeform window，授權 **顯示在其他 App 上層**及 **Shizuku**，再點 **顯示側邊按鈕**。如果授權後仍顯示「未就緒」，關閉並重新開啟 Freeform window。

## 開啟與操作小窗

點螢幕右側的 **‹** 直接開啟 App 清單。清單有圖示，可依名稱或套件名稱搜尋；開過的 App 會出現在 **最近使用**，記錄保留在手機本機。清單閒置會自動收合，搜尋輸入時則會保持開啟。

| 想做什麼 | 怎麼操作 |
| --- | --- |
| 移動 | 拖曳小窗外側上方的 **⠿**。畫面會跟著手指，可以拖出螢幕一部分；小窗不會完全移出畫面。 |
| 調整大小 | 拖曳邊框外側：左／右只改寬度，上／下只改高度。從左上、右上、左下或右下拖曳可同時調整寬高，對角保持不動。四角觸控區跨在邊角內外，不顯示圖示。 |
| 貼角縮小 | 拖著 **⠿** 移到螢幕角落，放手才貼齊並縮小。 |
| 最小化、最大化、關閉 | 使用小窗上方的 **−／□／×**。最小化後，從側邊清單點 **還原最小化的小窗**。關閉前請先儲存資料。 |

小窗外仍可操作背景 App。要完全關閉側邊按鈕，可在通知列點「隱藏」，或回到 Freeform window 設定頁停用；重新開機後需手動啟用。

點小窗外面可繼續操作背景 App；小窗內容會變成 **85% 透明**，不會最小化。點回小窗即恢復不透明，標題列不受影響。

## 模式與相容性

自 v0.6.0 起，APK 只使用私有虛擬顯示開小窗，不再提供 Android 原生 Freeform 模式。App 內容在自己的顯示上執行，不鏡像主畫面，也不更改全域狀態列或 DPI 設定。背景原本顯示的狀態列仍會照常顯示。如果舊版原生小窗還留在畫面上，請先關閉它。

目前一次開一個小窗，支援單指觸控，不支援多指手勢或小窗內的軟鍵盤。某些 App 不允許在次要顯示開啟，受保護的內容也可能無法顯示。已在 OnePlus PJE110 實測；其他 ROM、原廠 Pixel 與未 Root 裝置的相容性尚需實機驗證。

## 建置 APK

Windows 需要 PowerShell 7、JDK 17 以上、Android SDK Platform 36、Build Tools 36.0.0、NDK 28.2.13676358。

```powershell
./sidebar/build.ps1 -Sdk 'C:\Android\Sdk'
```

APK 產生在 `dist/`，包含 `arm64-v8a` 和 `x86_64`，由本機測試金鑰簽署。APK 建置與執行都不需要 Python。加上 `-GeometryTest` 可同時在 `sidebar/out/` 產生 ARM64 幾何測試程式。

共用 Java 手勢控制透過螢幕座標追蹤手指；C++ 計算矩形、邊界、吸附與 DPI。拖曳時先更新呈現位置與畫面大小，放手後再貼角或重新配置虛擬顯示尺寸。手勢流程參考 [Mi-Freeform 3.0-preview](https://github.com/sunshine0523/Mi-Freeform/blob/3.0-preview/freeform-server/src/main/java/io/sunshine0523/freeform/ui/freeform/TouchListener.kt)，由本專案獨立實作。

舊的 [Magisk／KernelSU 模組與 Shizuku 腳本](https://github.com/YuNaiAFK/Freeform-window/tree/v0.4.2/dist) 僅供查閱，不是這版 APK 的安裝前置步驟。
