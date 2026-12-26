# CatRealm Additions

貓域伺服器非官方專屬輔助模組（Minecraft 26.4.1 Fabric 客戶端限定），已內嵌 `CatrealmGateway`（Jar-in-Jar），可獨立安裝或與 `Catnip Tools` 並存使用。

## 整合功能

### SpecialSync（貓域創造模式物品欄）
- 連線貓域後自動透過 `CatrealmGateway` 同步自訂物品與搜尋款式（`variants`）。
- 有專屬分組的物品依貓域 9 大分類顯示於專屬頁籤（裝飾品、家具、遺物、玩偶、魔法、海鮮、模式物品、機關、賽季武器），未分組的物品則依 `tab` 直接加入對應原版創造頁籤；離開伺服器後自動清除。

### EmojiSync（貓域 Discord 表情與貼圖）
- 透過 `CatrealmGateway` 同步貓域 Discord 群組表情符號與貼圖，支援常用紀錄、分類頁籤與名稱／標籤即時搜尋。
- 聊天輸入欄右側新增「表情」按鈕開啟浮動面板：
  - 左鍵點擊可直接發送（會自動保留 `@`、`!`、`$`、`#`、`^` 或 `/msg <ID> ` 頻道前綴）；
  - `Shift + 左鍵` 改為插入網址至輸入框；
  - 動態表情預設於滑鼠懸停時才播放 GIF 動畫，並具備本機磁碟與 GPU LRU 快取。

## 支援伺服器

僅在貓域伺服器及其子網域節點（例如 `catrealm.net`、`test.catrealm.net`、`cloudflare.test.catrealm.net`）啟用，並支援正式服／測試服（透過 Tab 補丁「試驗」偵測）環境辨識。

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
- `/cradd status`：查看目前貓域伺服器連線、環境、Gateway 與 SpecialSync／EmojiSync 狀態
- `/cradd sync`：手動重新向 `CatrealmGateway` 請求物品與表情資料
- `/cradd cache clear`：清除本機表情與貼圖快取
