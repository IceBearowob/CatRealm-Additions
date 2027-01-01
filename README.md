# CatRealm Tools（CatRealm Additions / Sync / Wiki）

貓域伺服器非官方專屬輔助模組套件（支援 Minecraft **26.4.1（主要版本）**、**26.4**、**26.3**、**26.2**、**26.1.2** Fabric 客戶端限定）。各模組皆已透過 Fabric Jar-in-Jar 內嵌共用核心（`catrealm-core`）與對應版本的 `CatrealmGateway`，**不需另外安裝前置模組**，可依需求單獨安裝或直接下載完整合集包。

## 模組一覽

| 模組 | Mod ID | 說明 |
| --- | --- | --- |
| **CatRealm Tools**（合集包） | `catrealm-tools` | 一次打包安裝 `Additions` + `Sync` + `Wiki`，適合想直接啟用全部功能的玩家 |
| **CatRealm Additions** | `catrealm-additions` | 聊天點擊跳轉、聊天玩家頭像、私訊快捷回覆、聊天 Log 淨化、`/to by` 公傳點離線補全、介面左右鍵快捷操作、貓域音樂／音效獨立音量 |
| **CatRealm Sync** | `catrealm-sync` | 創造模式貓域物品欄（SpecialSync）、Discord 表情與貼圖（EmojiSync）、Jade 生物與自訂方塊顯示、Xaero 小地圖雷達 |
| **CatRealm Wiki** | `catrealm-wiki` | 遊戲內 Create 風格長按思索（Ponder）Wiki、生物／武器／物品總目錄、合成表與 H.264 MP4 技能預覽影片 |

### 與官方模組／MyCompass 共存機制

若同時安裝官方 `special_sync`、`emoji_sync` 或 `MyCompass`，對應功能會自動略過避免衝突：
- 偵測到 `special_sync`：略過 `CatRealm Sync` 的 SpecialSync 與 Jade 生物／方塊顯示（Xaero 小地圖、Wiki 與 Additions 不受影響）。
- 偵測到 `emoji_sync`：略過 `CatRealm Sync` 的 EmojiSync。
- 偵測到 `mycompass`：略過 SpecialSync、EmojiSync、Jade 生物／方塊顯示、新郵件點擊與私訊快捷回覆按鈕，並相容保留聊天指令／連結／玩家點擊、頭像、寄信介面增強、Wiki、Xaero 小地圖與音效音量整合。

---

## 各模組功能

### CatRealm Additions（`catrealm-additions`）
- **ChatLinks（聊天點擊跳轉與增強）**：在不覆蓋伺服器既有點擊事件且不污染 `latest.log` 的前提下增強貓域聊天訊息：
  - **指令點擊跳轉**：辨識聊天中反引號包起來的斜線指令，預設點擊先開啟原生確認畫面（可於設定關閉二次確認），涉及傳送／消費／變更資料的指令會額外提示警示。
  - **連結與 Discord 圖片點擊**：將 `https://` 連結與內嵌 Discord 圖片／表情／貼圖轉為可懸停檢視網址與二次確認點擊。
  - **玩家名稱點擊與聊天頭像**：依 `CatrealmGateway`（好友、房間、屏蔽、領地成員）與線上玩家比對名稱與暱稱，點擊開啟 `/player show <玩家>`，懸停顯示關係徽章、備註與可選 UUID；另於發言標籤前方顯示貓域網頁 API 玩家頭像。
  - **新郵件通知點擊與私訊快捷回覆**：點擊新郵件通知標題開啟 `/mail`；於私訊尾端附掛回覆／再次傳送按鈕，點擊帶入 `/msg <玩家> `。
- **公傳點離線補全（`/to by <玩家>`）**：依目前所在環境（正式服 `api.catrealm.net`／透過 Tab 補丁「試驗」或 `*.test.catrealm.net` 偵測之試驗服 `test-api.catrealm.net`）自動抓取活躍公傳點並快取，將線下玩家的公傳點合併進指令補全選單（支援基岩版 `.` 前綴與子字串比對）。
- **聊天 Log 圖片預覽與頭像淨化**：僅影響寫入 `latest.log` 的聊天紀錄（遊戲內顯示不變），移除時間戳與特殊字體頭像亂碼、保留頻道前綴（`[^]`/`[!]`/`[@]`/`[#]`/`[$]`/`[M]`）與玩家真實 ID，並將大段圖片預覽像素字元折疊為 `[圖片]`（或 `[圖片: <URL>]`）。
- **介面左右鍵快捷操作**：自動略過貓域「選擇操作」中間選單並改寫提示框，支援寄信（左鍵編輯標題／右鍵編輯內文）、屏蔽與朋友新增（左鍵選擇此玩家／右鍵顯示玩家狀態）、信標與領地（左鍵直接傳送／右鍵開啟選擇操作）、模式選擇（左鍵選擇此模式／右鍵查看說明）、主選單牌位按鈕（左鍵牌位與直播／右鍵購買牌位點數）及月卡傳送設定（左鍵設定傳送位置／右鍵清除傳送位置）。
- **貓域音樂與音效獨立音量控制**：於原版「選項 → 音樂與音效」新增「貓域音樂」與「貓域音效」獨立滑桿（不更動原版 `options.txt`），並提供 `/cradd music` 瀏覽與播放資源包內的貓域音樂。

### CatRealm Sync（`catrealm-sync`）
- **SpecialSync（貓域創造物品欄）**：透過 `CatrealmGateway` 同步自訂物品與款式（`variants`），依貓域 9 大分類建立專屬創造頁籤並支援掛載至原版頁籤；離線自動清除。
- **EmojiSync（貓域 Discord 表情與貼圖）**：於聊天輸入欄右側新增「貼圖」與「表情符號」浮動面板，支援常用紀錄、即時搜尋、保留頻道前綴直發、`Shift + 左鍵` 插入、混打自動分段發送與動態 GIF 懸停播放。
- **Jade 生物與自訂方塊顯示（選用軟相依 `Jade`）**：查詢準心貓域自訂生物（含 `minecraft:interaction` hitbox）顯示真實名稱與血條，自動隱藏骨架與倒地生物；並讓屏障／音階盒偽裝的自訂方塊正確顯示名稱與圖示。
- **Xaero's Minimap 雷達整合（選用軟相依 `Xaero's Minimap`）**：隱藏多餘展示實體與倒地生物，以真實名稱顯示貓域生物，並可獨立開關家具、魔力球、魔法陣、魔法實體與魔法召喚物的去重／聚類標記。

### CatRealm Wiki（`catrealm-wiki`）
- 內建離線快照並支援 ETag 條件同步遠端 Wiki 索引，涵蓋貓域生物（含多形態切換）、魔法武器與自訂物品。
- 懸停於支援物品時顯示 Create 風格長按 `[W]` 思索提示（可改按鍵或設為單按即開），遊戲內檢視資料、表格、3×3 合成表與 H.264 Baseline MP4 招式預覽影片（支援暫停、慢動作與拖曳），亦可透過快捷鍵或 `/cradd wiki` 開啟總目錄。

---

## 支援伺服器

連線型功能（SpecialSync、EmojiSync、ChatLinks、寄信介面增強、Jade／Xaero 雷達與伺服器音效分流）僅於貓域伺服器及其子網域節點（`catrealm.net`、`*.catrealm.net`）啟用；Wiki 思索／總目錄與 `/cradd music` 離線亦可正常使用。

## 設定方式與舊版遷移

- **Mod Menu**：可點選 `CatRealm Tools` 或任一已安裝子模組的設定按鈕開啟統一設定畫面（僅顯示已安裝模組的分頁）；未安裝 Mod Menu 不影響啟動。
- **快捷鍵**：於原版「控制 → 按鍵綁定 → CatRealm Tools」設定「開啟 CatRealm 設定畫面」、「開啟貓域 Wiki 總目錄」與「按住思索（預設 `W`）」。
- **貓域音量**：於原版「選項 → 音樂與音效」調整「貓域音樂」與「貓域音效」。
- **設定檔位置**：
  - `config/catrealm-additions.json`（Additions）
  - `config/catrealm-sync.json`、`config/catrealm-sync-recent-emojis.json`（Sync）
  - `config/catrealm-wiki.json`（Wiki）
  - 從舊版單體 `CatRealm Additions` 升級時，`Sync` 與 `Wiki` 首次啟動會自動從舊 `config/catrealm-additions.json` 匯入既有設定。

## 客戶端指令（統一入口 `/cradd`）

子指令依已安裝模組自動掛載：
- `/cradd config`：開啟設定畫面（`/cradd config reload` 重新載入全部已安裝模組的設定檔）
- `/cradd status`：查看貓域伺服器連線、Gateway 與已安裝模組狀態
- `/cradd sync`：重新同步貓域資料與遠端 Wiki 索引（安裝 Sync 或 Wiki 時顯示）
- `/cradd cache clear [emoji|wiki|faces]`：清除全部或指定項目的本機快取（表情與貼圖／Wiki 索引與影片圖片／聊天頭像）
- `/cradd chat test` / `/cradd chat debug`：聊天點擊測試訊息／切換聊天元件結構除錯紀錄（Additions）
- `/cradd public [toggle|refresh|status]`：開關、立即更新或查看 `/to by` 公傳點離線補全狀態（Additions）
- `/cradd log [toggle|debug|status]`：開關聊天 Log 淨化、原始 Component 除錯紀錄或查看狀態（Additions）
- `/cradd music [曲目|stop]`：列出、篩選、播放或停止資源包內的貓域音樂（Additions）
- `/cradd mob [near]` / `/cradd block`：查詢準心自訂生物、附近小地圖可見實體或準心自訂方塊（Sync）
- `/cradd wiki [關鍵字]`：開啟貓域 Wiki 總目錄（Wiki）

## 開發建置需求

專案根目錄（或 `libs/`）需包含各支援版本對應的 `CatrealmGateway-26.12.2-<mc_version>.jar`（`26.1.2`、`26.2`、`26.3`、`26.4`、`26.4.1`），各 Minecraft 版本的相依與相容目錄配置於 `versions/<mc_version>.properties`。

- 建置主要版本（預設 `26.4.1`）：`./gradlew build`
- 建置指定版本：`./gradlew build -Pmc_version=26.1.2`（Windows PowerShell 請加引號：`.\gradlew.bat build "-Pmc_version=26.1.2"`）

輸出位置如下（同時彙整至根目錄 `build/libs/`）：
- `additions/build/libs/catrealm-additions-<version>+<mc_version>.jar`
- `sync/build/libs/catrealm-sync-<version>+<mc_version>.jar`
- `wiki/build/libs/catrealm-wiki-<version>+<mc_version>.jar`（含 Shadow 精簡並 relocate 之 JCodec）
- `tools/build/libs/catrealm-tools-<version>+<mc_version>.jar`（完整合集包）

## 授權

All Rights Reserved (ARR)。內嵌第三方元件（`CatrealmGateway`、`JCodec`）依其原授權條款釋出。
