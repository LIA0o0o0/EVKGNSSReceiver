# EVK GNSS Receiver

EVK GNSS Receiver 是一個 Android App，可使用 u-blox EVK-X20P 或手機內建 GPS 定位，搭配 4G／5G 訊號量測，將資料存到手機、透過 MQTT 即時傳到 PC，或兩者同時進行。使用 EVK 時，App 也能接收 PointPerfect 修正資料並顯示 RTK 狀態、速度與行進方向。

## 選擇記錄模式

在首頁的 **本機記錄與補傳** 選擇模式。到訊號不穩的場地量測時，可選 **即時傳送＋本機記錄**，並在 **MQTT → PC** 開啟 **自動重連**。

| 模式 | 如何開始 | MQTT 斷線期間 |
| --- | --- | --- |
| 即時傳送 | 連上 MQTT，收到定位資料後即時發布 | 手機沒有這段資料可供補傳 |
| 只存手機 | 按 **開始記錄**，量測完再手動補傳 | 持續存到手機 |
| 即時傳送＋本機記錄 | 按 **開始記錄**，每筆先存手機，連線可用時立即發布 | 持續存到手機，重連後即時發布新資料，舊資料可手動補傳 |

App 會記住上次選擇的模式。結束量測並重新啟動 App 後，使用本機記錄的兩種模式都要再按 **開始記錄**。

## 關閉螢幕或切換 App 時持續量測

1. 開啟手機定位，在首頁打開 **背景持續量測**，允許精確位置和通知。確認通知列出現「EVK GNSS 背景量測中」。每次重新啟動 App 後，請先確認開關狀態。
2. 選擇定位來源和記錄模式，依需要連線 EVK、NTRIP 和 MQTT。若要比較兩組座標，在 EVK 模式勾選 **一起收錄手機 GPS**。
3. 使用 **只存手機** 或 **即時傳送＋本機記錄** 時，仍要按 **開始記錄**。確認「待補傳」或「MQTT 已確認」筆數增加，再關閉螢幕。只打開背景開關不會開始存檔。
4. 點通知可回到首頁。量測完畢，在通知按 **停止記錄並中斷連線**，即可停止本機記錄、中斷 EVK、NTRIP 和 MQTT，並結束背景服務。若只關閉首頁的背景開關，現有連線仍可能繼續，**NTRIP 也可能繼續使用額度**。

| 量測期間的情況 | App 的處理方式 |
| --- | --- |
| 鎖屏或切換至其他 App | 依所選模式持續定位、收集 4G／5G 與 IMU、存檔或發布。手機 GPS 和 EVK 定位 JSON 都包含最新的加速度與角速度。UDP 測速會停止。 |
| 行動通訊服務暫時無法使用 | 缺少讀值時 `cellular` 為空陣列，App 繼續定位及記錄，每 2 秒重新查詢訊號。 |
| MQTT 暫時斷線 | 背景開關會一併開啟 **MQTT 自動重連**，可另行關閉。恢復連線後即時傳送新資料，先前存下的待補傳資料需手動補傳。 |
| EVK USB 鬆脫 | 暫停 NTRIP，等待 EVK 重連。若通知顯示「等待授權」，請解鎖並回到首頁允許 USB 存取。斷線期間缺少的 EVK 定位無法事後補回。 |

背景量測會增加耗電。強制停止 App、重開機、手機省電限制或 USB 斷電都可能造成中斷。正式量測前，建議先鎖屏試跑一分鐘，再比對量測時間是否連續。未開啟背景量測時，請讓首頁保持可見以免漏記。

## App 實際畫面

以下為先前 Debug 版在 Android 模擬器上的實際截圖。MQTT 位址與手機 GPS 座標為測試資料。新版已將圖中的「只存手機」開關改為上表的三種模式選項。

| EVK 模式 | 本機記錄與補傳 | 手機 GPS 模式 |
| --- | --- | --- |
| <img src="docs/screenshots/evk-home.png" alt="EVK 模式首頁，顯示定位來源切換、EVK USB 與 MQTT 連線" width="240"> | <img src="docs/screenshots/evk-local-recording.png" alt="本機記錄面板，包含只存手機、一起收錄手機 GPS、開始記錄和補傳 MQTT" width="240"> | <img src="docs/screenshots/phone-gps.png" alt="手機 GPS 模式首頁，顯示定位成功、經緯度與水平精度" width="240"> |

## 建置與安裝

- **開發環境**需要 Android Studio 和 Android SDK API 37。專案內附 Gradle Wrapper。
- **實機**需要搭載 Android 8.0（API 26）以上的手機。EVK 定位需要支援 USB Host／OTG 的手機、EVK-X20P、GNSS 天線及可傳輸資料的 USB 線。手機 GPS 定位需要手機內建衛星定位功能。
- **RTK 修正**需準備 PointPerfect 的 NTRIP 憑證。若要在 **PC 記錄**，需準備 MQTT broker 和 Python。

用 Android Studio 開啟專案並同步 Gradle，即可執行 `app`。在 Windows PowerShell 的專案根目錄執行下列指令，可建置 Debug APK 並執行單元測試。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

建置完成後，APK 位於 `app/build/outputs/apk/debug/app-debug.apk`。

## 連接 EVK

1. 接好 EVK 的 GNSS 天線，將 EVK 接到手機的 USB／OTG 連接埠。
2. 開啟 App 後，偵測到 EVK 就會自動連線。在首頁選擇 **EVK** 以使用它的定位。第一次插入時，請在 Android 視窗允許存取。如果視窗提供 **一律開啟** 或 **設為預設**，勾選後可讓系統在重插時自動授權。EVK 須透過 USB 輸出 `UBX-NAV-PVT` 訊息。
3. 查看首頁的定位狀態、衛星數、水平精度與修正資料年齡。展開 **即時速度與方位（GNSS + IMU）** 可查看速度、行進方向與羅盤。

**更新率**可選 1、2、5 或 10 Hz，預設 10 Hz。App 會顯示 EVK 的回覆和依 NAV-PVT 訊息計算的實測頻率。更新率指令只寫入 EVK 的 RAM，App 每次連接 EVK 時會套用已儲存的設定。

USB 斷線後，只要首頁在前景或已開啟 **背景持續量測**，App 偵測到已授權的 EVK 就會嘗試重連。手動按 **中斷 EVK** 或 **暫停 EVK 自動連線** 會記住暫停狀態。按 **恢復 EVK 自動連線** 可重新啟用。若 Android 仍要求授權，請在系統視窗允許。

如已量到 USB 固定延遲，可在 **延遲補償** 輸入 0–1000 ms，於下次連接 EVK 時生效。不確定時可保留預設 0 ms。

## 使用手機 GPS

在首頁的 **定位來源** 選擇 **手機 GPS**，開啟手機定位並允許 App 存取**精確位置**。取得衛星定位後，首頁會顯示經緯度、水平精度，以及手機有回報的橢球高度和垂直精度。App 依所選模式記錄或傳送手機定位與最近的行動網路訊號。

切換定位來源時，已連線的 EVK 和 NTRIP 會繼續運作。手機 GPS 模式下仍可查看連線狀態並手動中斷。NTRIP 持續接收修正資料時也會繼續計時。

## 啟用 PointPerfect NTRIP 修正

1. 在 Thingstream 找到對應裝置的 **Credentials**，將 NTRIP 主機、連接埠、帳號與密碼填入 App 的 **NTRIP 設定**。App 預設使用 TLS、連接埠 `2102` 和掛載點 `NEAR-SPARTN`，請依憑證內容調整。
2. 可按 **測試帳密並列出掛載點** 檢查設定。儲存後，先接上 EVK，再按 **NTRIP 連線**。
3. App 會等待 EVK 有定位資料，定期向 NTRIP 伺服器送出 GGA，並透過 USB 將收到的 SPARTN 修正資料轉送給 EVK。首頁會顯示修正連線狀態與 RTK FLOAT／FIXED 等定位狀態。

若畫面顯示「接收中」但修正資料停在 0 B，可對照 JSON 中的 `ntrip.bytes_received`（App 收到的位元組數）、`ntrip.bytes_forwarded_to_evk`（經 USB 寫入 EVK 的位元組數）和 `ntrip.forward_errors`（寫入失敗次數）。EVK 的 RTK 定位狀態可查看 `rtk_status`。

USB 斷線時，App 會先中斷 NTRIP。已開啟 **背景持續量測** 且原本正在使用 NTRIP 時，App 會等 EVK 自動重連並取得有效 GGA 後恢復修正。若需重新授予 USB 權限，請回到首頁確認。手動中斷 EVK 或 NTRIP 會取消這次自動恢復。未開啟背景量測時，USB 重連後要再按 **NTRIP 連線**。使用完畢請按 **NTRIP 中斷**。App 在進入串流狀態時開始本機計時，正式額度與用量以 Thingstream 裝置的 **Activity** 頁面為準。

## 透過 MQTT 在 PC 記錄

1. 準備一個手機與 PC 都能連線的 MQTT broker。
2. 在 App 的 **MQTT 設定** 填入 broker 主機、連接埠、帳號與密碼後儲存。若 broker 跑在 PC 上，手機端請填 PC 在區域網路上的 IP。
3. 在 PC 的專案根目錄啟動記錄工具，依提示輸入同一個 broker 的連線資料。若 broker 就在這台 PC 上，記錄工具可使用 `127.0.0.1`。確認 PC 已訂閱後，回手機首頁按 **連線**。

```powershell
python -m pip install "paho-mqtt>=2"
python tools/mqtt_gnss_logger.py
```

**自動重連** 預設關閉。開啟後，App 偵測到斷線或暫時性連線失敗時，每次固定等 **2 秒** 再試。按 **中斷** 可停止這次連線和重試。如果 broker 拒絕帳密，請先修正 MQTT 設定，再手動連線。

**已連線但已發布 0 筆** 時，先確認定位來源有新資料，再查看 MQTT 卡片顯示的模式。選擇 **只存手機** 時可手動補傳，若要切回即時傳送，請先停止記錄，再按 **恢復即時傳送**。選擇 **即時傳送＋本機記錄** 時，請確認已按 **開始記錄**。

兩種來源都發布至 `gnss/evk01/position`。定位記錄含 `latitude_deg`、`longitude_deg`、`horizontal_accuracy_m` 和 `cellular`。手機 GPS 的 `source` 是 `ANDROID_GNSS`，其水平精度是 Android 估計的 68% 信賴半徑（公尺），未提供時為 `null`。EVK 的 `source` 是 `UBX-NAV-PVT`，也包含 `imu`、`fusion` 和 `ntrip`。執行記錄工具時，可選擇是否略過無效定位。

| 輸出檔 | 內容 |
| --- | --- |
| `tools/gnss_data/gnss_positions.jsonl` | 逐筆附加保留的訊息，每行一筆 JSON。 |
| `tools/gnss_data/latest_position.json` | 最近一筆保留的定位訊息。 |

### 本機記錄與手動補傳

1. 選擇 **只存手機** 或 **即時傳送＋本機記錄**，設定 **一起收錄手機 GPS**，再按 **開始記錄**。App 會將資料存入手機的專用資料庫。
2. 量測結束後按 **停止記錄**，等最後幾筆 MQTT 確認完成。面板會顯示 **待補傳** 和 **MQTT 已確認** 的筆數。
3. 確認 PC 記錄工具已訂閱、手機已連線，再按 **補傳 MQTT**。補傳中斷時，重新連上後再按一次即可接續。

即時發布和補傳沿用原始量測時間與同一個 `record_id`。手機收到 MQTT broker 確認後會保留該筆資料，並在下次補傳時跳過。若要核對 PC 是否實際存檔，請查看 `gnss_positions.jsonl`。

#### 一起收錄手機 GPS

- **EVK 模式**會儲存 EVK 的原始定位時間、經緯度、精度、RTK 狀態、修正資料年齡、NTRIP 狀態與最近的 4G／5G 讀值。開啟後，同一筆資料的 `phone_gps` 另存手機的經緯度、橢球高度、水平及垂直精度、定位時間和時間差 `age_ms`。App 配對 5 秒內的手機定位，等待手機定位期間 `phone_gps` 為 `null`。
- **手機 GPS 模式**關閉手機 GPS 收錄時，App 每 2 秒記一筆 `source: ANDROID_CELLULAR` 的訊號和量測時間。讀取行動訊號仍需精確位置權限。

手機的 `altitude_ellipsoid_m` 是 WGS84 橢球高，`vertical_accuracy_m` 是估計垂直精度，單位都是公尺。手機未回報的值為 `null`。比較上下飄移時，以 JSON 外層的 EVK `altitude_ellipsoid_m` 對照 `phone_gps.altitude_ellipsoid_m`。

純訊號資料會寫入 PC 的 JSONL。新版 PC 工具以 `record_id` 避免 MQTT 重送時重複寫入，重新開啟工具後也會沿用歷史檔中的 ID。

#### 清除本機資料

1. 在首頁的 **本機記錄與補傳** 區塊停止記錄，並等目前的補傳作業結束。
2. 依需要選擇清除範圍。
   - **清除已補傳資料**會刪除所有已收到 MQTT broker 確認的本機記錄，包括即時發布成功和手動補傳成功的資料。待補傳資料會保留。
   - **清除全部資料**刪除手機上所有本機記錄，包含待補傳資料。清除後，這些待補傳的資料將無法再從手機送出。
3. 在確認對話框按 **清除已補傳** 或 **清除全部** 執行，也可以按 **取消** 返回。操作後，可在面板查看剩餘的待補傳與 MQTT 已確認筆數。

### 行動網路訊號熱圖資料

Android 需要**精確位置**權限才能提供基地台小區資訊。App 在首頁可見、EVK 已連接或手機 GPS 已啟用時收集行動網路訊號，並附在所選來源的定位紀錄上。

每筆 GNSS JSON 的 `cellular` 陣列可同時包含 LTE 與 NR 服務小區。手機未回報的欄位為 `null`。若未授權、沒有可用小區或資料已超過 5 秒，陣列可能是 `[]`。

| 欄位 | 用途 |
| --- | --- |
| `rat`、`serving` | `LTE` 或 `NR`，以及 `primary`、`secondary` 或 `registered`。 |
| `pci`、`cell_id`、`channel_number` | 實體小區識別碼、小區 ID 和頻道編號（LTE 的 EARFCN 或 NR 的 NR-ARFCN）。 |
| LTE 指標 | `rsrp_dbm`、`rsrq_db`、`rssi_dbm`、`rssnr_db`。 |
| 5G NR 指標 | `ss_rsrp_dbm`、`ss_rsrq_db`、`ss_sinr_db`。 |
| `elapsed_realtime_ms`、`age_ms` | 數據機回報的時間（手機開機後毫秒），以及回報距離定位樣本的時間差（毫秒）。EVK 以 App 收到封包的時間對照，手機 GPS 以定位時間對照。 |

在 PC 讀取 `gnss_positions.jsonl` 時，取有有效 `latitude_deg`、`longitude_deg` 的列，再依 `rat` 選用同一個訊號指標。GNSS 更新可能比數據機快。同一次記錄中，同一小區、相同 `elapsed_realtime_ms` 的多筆資料可以保留 `age_ms` 最小的一筆，避免同一個訊號讀值被重複計入熱圖。手機型號、數據機及連線模式會影響回報欄位與頻率。

## 網路測速（UDP）

在自有 PC 或伺服器上啟動測試端點。需要 Python 3.8 以上，使用標準函式庫。

```powershell
python tools/udp_speed_test_server.py --bind 192.168.1.100 --port 5202
```

將範例 IP 換成 PC 上手機可到達的 IPv4 位址。防火牆需允許測試網路使用同一個 TCP 與 UDP 連接埠。使用私有網路或受信任的 VPN，配對碼在測試工具啟動時產生，測試協定不加密。

1. 展開 App 首頁的 **網路測速（UDP）**，輸入伺服器 IP 或主機名稱、Port 和 PC 顯示的配對碼。
2. 選擇**上傳**或**下載**、目標速率（0.1–50 Mbps）、測試時間（1–60 秒）。預設走**行動網路**，連同一個區網做測試時可選**系統預設**。Android 17 使用系統預設網路測區網時，需允許區域網路存取。
3. 按**開始測試**。結果顯示接收端實際收到的 UDP 負載速率、丟包率與抖動，至少收到兩個不重複封包才能計算抖動。可按**停止測試**，App 離開前景時也會停止。

上傳由 PC 統計接收結果，下載由手機統計。PC 端點一次處理一場，使用本專案的測試協定。用行動網路時，PC 端點必須能透過行動網路到達，家中 Wi‑Fi 的區網 IP 通常只能在同一區網使用。測試流量會占用網路頻寬和行動數據。

## 專案結構

- [`app/src/main`](app/src/main) 包含 Android 介面、USB／UBX 解析、NTRIP、MQTT 和速度融合。
- [`app/src/test`](app/src/test) 包含 JVM 單元測試。
- [`app/src/androidTest`](app/src/androidTest) 包含 Android 儀器測試。
- [`tools/mqtt_gnss_logger.py`](tools/mqtt_gnss_logger.py) 是 PC 端 MQTT 記錄工具。
- [`tools/udp_speed_test_server.py`](tools/udp_speed_test_server.py) 是 PC 端 UDP 測速工具。
