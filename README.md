# 電子紙時鐘控制台（DA14585 Clock Console）

Android BLE 控制台，用來連線 DA14585 電子紙時鐘（裝置名稱前綴 `DLG-`），
同步時間、切換時間模式與刷新畫面。

目前版本：1.5（versionCode 6），minSdk 26、targetSdk 34。

## 功能

- 掃描並連線名稱前綴為 `DLG-` 的 BLE 裝置
- 列出裝置的 GATT services / characteristics，並讀取可讀的特徵值到 log
- 同步時間（`DD` 指令 + `E2` 刷新）
- 時間模式（`E1 02` + `E2` 刷新）
- 手動刷新（`E2`）
- 自訂 hex 指令，可選通道：
  - `0x1F10` service / `0x1F1F` characteristic
  - `0x221F` service / `0x331F` characteristic
- 複製 log

## 建置

### GitHub Actions

到 repo 上方點 **Actions** → 左邊選 **Build APK** → **Run workflow**。
跑完後點進該次 run，在最下面 **Artifacts** 下載 **DA14585Clock-apk**，
解壓就是 APK。push 到 `main` 也會自動 build 一次。

### 本機

需要 JDK 與 Android SDK（platform 34、build-tools 34.0.0）：

```bash
bash build.sh
```

APK 會輸出到 `DA14585Clock.apk`（或以 `OUT` 環境變數指定路徑）。

注意：build 使用 debug keystore 簽名（不存在時自動產生），
不同機器產生的簽名不同，安裝到手機時可能需要先移除舊版。
