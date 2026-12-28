# CatRealm Additions

貓域伺服器非官方專屬輔助模組（Minecraft 26.4.1 Fabric 客戶端限定），已內嵌 `CatrealmGateway`（Jar-in-Jar）。若偵測到官方 `special_sync`、`emoji_sync` 或 `MyCompass` 同時安裝，會自動略過對應的衝突功能以避免重複：
- 偵測到 `special_sync`：略過內建 SpecialSync（創造物品欄）與 Jade 貓域生物與方塊顯示（Wiki 與 Xaero 小地圖整合不受影響）。
- 偵測到 `emoji_sync`：略過內建 EmojiSync（表情與貼圖）。
- 偵測到 `mycompass`：略過內建 SpecialSync、EmojiSync、Jade 貓域生物與方塊顯示、新郵件點擊以及私訊快捷回覆按鈕，並相容保留聊天指令／玩家點擊、Wiki 與 Xaero 小地圖整合。

## 整合功能

### SpecialSync（貓域創造模式物品欄）
- 連線貓域後自動透過 `CatrealmGateway` 同步自訂物品與搜尋款式（`variants`）。
- 有專屬分組的物品依貓域 9 大分類顯示於專屬頁籤（裝飾品、家具、遺物、玩偶、魔法、海鮮、模式物品、機關、賽季武器），未分組的物品則依 `tab` 直接加入對應原版創造頁籤；離開伺服器後自動清除。

### EmojiSync（貓域 Discord 表情與貼圖）
- 透過 `CatrealmGateway` 同步貓域 Discord 群組表情符號與貼圖，支援常用紀錄、分類頁籤與名稱／標籤即時搜尋。
- 聊天輸入欄右側新增「貼圖」與「表情符號」兩個圖示按鈕開啟浮動面板：
  - 左鍵點擊可直接發送（會自動保留 `^`、`!`、`@`、`#`、`$` 或 `/msg <ID> ` 頻道前綴）；
  - `Shift + 左鍵` 改為插入網址至輸入框；
  - 混打文字與多個表情網址時自動依設定間隔分段發送；
  - 動態表情預設於滑鼠懸停時才播放 GIF 動畫，並具備本機磁碟與 GPU LRU 快取。

### ChatLinks（聊天點擊跳轉與私訊快捷回覆）
- 在不覆蓋伺服器既有點擊事件且不污染 `latest.log` 的前提下，自動增強貓域聊天訊息：
  - **指令點擊跳轉**：辨識貓域指令（支援反引號程式碼片段與裸指令），點擊一律開啟原生確認畫面，涉及傳送／消費／變更資料的指令會額外顯示警示。
  - **玩家名稱點擊**：依 `CatrealmGateway`（好友、房間、屏蔽、領地成員）與線上玩家列表比對名稱與暱稱，點擊開啟 `/player show <玩家>`，懸停顯示關係徽章、備註與可選 UUID。
  - **新郵件通知點擊**：點擊新郵件通知本體開啟 `/mail`，寄件者名稱仍可獨立點擊查看玩家狀態。
  - **私訊快捷回覆按鈕**：在貓域私訊尾端附掛回覆／再次傳送圖示按鈕，點擊即可在輸入框帶入 `/msg <玩家> `。

## 支援伺服器

僅在貓域伺服器及其子網域節點（`catrealm.net`、`*.catrealm.net`）啟用。

## 開發建置需求

專案根目錄（或 `libs/`）需包含對應版本的 `CatrealmGateway-26.12.2-26.4.1.jar`，執行 `./gradlew build` 時會透過 Fabric Jar-in-Jar 自動打包進輸出 JAR。

## 授權

All Rights Reserved (ARR)。內嵌第三方元件（`CatrealmGateway`）依其原授權條款（MIT）釋出。

## 設定方式

- **Mod Menu**：於模組列表點選 `CatRealm Additions` → 設定（可選安裝，未安裝不影響啟動）。
- **快捷鍵**：於原版「控制 → 按鍵綁定 → CatRealm Additions → 開啟設定畫面」自訂按鍵（預設未綁定）。
- 設定檔儲存於 `config/catrealm-additions.json`，畫面內亦提供「立即重新同步」與「清除表情快取」按鈕。

## 客戶端指令（Debug／備用）

支援 `/catrealmadditions` 與縮寫 `/cradd`：
- `/cradd config`：開啟設定畫面（`/cradd config reload` 重新載入設定檔）
- `/cradd status`：查看目前貓域伺服器連線、Gateway、SpecialSync／EmojiSync 與 ChatLinks 狀態
- `/cradd sync`：手動重新向 `CatrealmGateway` 請求物品與表情資料
- `/cradd cache clear`：清除本機表情與貼圖快取
- `/cradd chat test`：在本地聊天欄輸出聊天點擊測試訊息
- `/cradd chat debug`：切換聊天元件結構除錯紀錄（輸出至 `latest.log`）
