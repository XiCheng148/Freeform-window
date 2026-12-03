### v0.4.0｜側邊小窗預覽版

- 從可自動收合的側邊面板選擇 App，或直接將目前的全螢幕 App 縮成小窗。
- 小窗新增 Windows 風格的標題列：拖曳移動、螢幕四角吸附縮小、四角握把調整尺寸，以及最小化／最大化／關閉。
- 每個小窗依寬度調整 DPI，不改全域 DPI。視窗幾何與 DPI 採 NDK C++，Android 介面與 Shizuku 通訊採 Java。
- APK 支援 arm64-v8a 與 x86_64，使用測試金鑰簽署。安裝後授權 Shizuku 與上層顯示即可，**不用刷機**。

已在 OnePlus PJE110 實測；其他 ROM、Pixel 裝置及個別 App 的支援度取決於系統 Freeform 實作。若更新後 Shizuku 顯示未就緒，重新授權後關閉並重新開啟 App。
