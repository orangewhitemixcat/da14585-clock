package com.yuyuan.da14585clock;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.TimeZone;
import java.util.UUID;

public class MainActivity extends Activity {
    private static final UUID CTRL_SVC = UUID.fromString("00001f10-0000-1000-8000-00805f9b34fb");
    private static final UUID AUX_SVC  = UUID.fromString("0000221f-0000-1000-8000-00805f9b34fb");
    private static final UUID CCCD     = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final int REQ_PERM = 1001;
    private static final int REQ_ENABLE_BT = 1002;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothDevice currentDevice;
    private BluetoothGattCharacteristic charCtrl;
    private BluetoothGattCharacteristic charAux;
    private boolean connected = false;
    private boolean scanning = false;

    // GATT operation queue (serialize writes / descriptor writes)
    private final Queue<Runnable> opQueue = new ArrayDeque<>();
    private boolean opBusy = false;

    // UI
    private TextView statusBadge;
    private EditText nameFilter;
    private Button btnConnect, btnDisconnect, btnSyncTime, btnTimeMode, btnRefresh, btnSendHex;
    private Spinner targetChannel;
    private EditText customHex;
    private TextView logView;
    private ScrollView logScroll;
    private ListView deviceList;
    private ArrayAdapter<String> deviceAdapter;
    private final List<BluetoothDevice> foundDevices = new ArrayList<>();
    private final Map<String, Integer> deviceIndex = new LinkedHashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            buildUi();
        } catch (Throwable t) {
            TextView tv = new TextView(this);
            tv.setText("啟動錯誤，請截圖回報:\n\n" + android.util.Log.getStackTraceString(t));
            tv.setTextSize(13);
            tv.setPadding(40, 40, 40, 40);
            ScrollView sv = new ScrollView(this);
            sv.addView(tv);
            setContentView(sv);
            return;
        }
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = bm != null ? bm.getAdapter() : null;
        if (adapter == null) log("錯誤：此裝置不支援藍牙。");
        updateUI();
    }

    // ---------- UI construction ----------
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private LinearLayout card(LinearLayout parent, String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = rounded(Color.WHITE, 10);
        bg.setStroke(dp(1), Color.parseColor("#CBD5E1"));
        c.setBackground(bg);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        parent.addView(c, lp);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(Color.parseColor("#1E293B"));
        t.setPadding(0, 0, 0, dp(10));
        c.addView(t);
        return c;
    }

    private Button makeButton(String text, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setBackground(rounded(color, 6));
        b.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        lp.bottomMargin = dp(8);
        b.setLayoutParams(lp);
        b.setTag(color);
        return b;
    }

    private void styleButton(Button b) {
        int color = (Integer) b.getTag();
        b.setBackground(rounded(b.isEnabled() ? color : Color.parseColor("#94A3B8"), 6));
    }

    private EditText makeInput(String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        if (value != null) e.setText(value);
        e.setTypeface(Typeface.MONOSPACE);
        e.setTextSize(14);
        e.setSingleLine(true);
        GradientDrawable bg = rounded(Color.WHITE, 6);
        bg.setStroke(dp(1), Color.parseColor("#CBD5E1"));
        e.setBackground(bg);
        e.setPadding(dp(10), dp(8), dp(10), dp(8));
        return e;
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(r, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return r;
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#F8FAFC"));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(20));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("DA14585 電子紙時鐘控制台");
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.parseColor("#1E293B"));
        title.setPadding(0, 0, 0, dp(14));
        root.addView(title);

        // 1. 裝置連線
        LinearLayout c1 = card(root, "1. 裝置連線");
        statusBadge = new TextView(this);
        statusBadge.setText("未連線");
        statusBadge.setTextSize(13);
        statusBadge.setTypeface(Typeface.DEFAULT_BOLD);
        statusBadge.setPadding(dp(8), dp(3), dp(8), dp(3));
        statusBadge.setBackground(rounded(Color.parseColor("#E2E8F0"), 4));
        statusBadge.setTextColor(Color.parseColor("#334155"));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeLp.bottomMargin = dp(10);
        c1.addView(statusBadge, badgeLp);

        nameFilter = makeInput("裝置名稱前綴（留空則顯示全部裝置）", "DLG-");
        LinearLayout.LayoutParams filterLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        filterLp.bottomMargin = dp(10);
        c1.addView(nameFilter, filterLp);

        LinearLayout r1 = row(c1);
        btnConnect = makeButton("搜尋並連線", Color.parseColor("#2563EB"));
        btnDisconnect = makeButton("中斷連線", Color.parseColor("#DC2626"));
        r1.addView(btnConnect);
        r1.addView(btnDisconnect);

        deviceAdapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>());
        deviceList = new ListView(this);
        deviceList.setAdapter(deviceAdapter);
        deviceList.setVisibility(View.GONE);
        c1.addView(deviceList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(220)));
        deviceList.setOnItemClickListener((parent, view, pos, id) -> {
            if (pos < foundDevices.size()) connectTo(foundDevices.get(pos));
        });
        btnConnect.setOnClickListener(v -> {
            if (scanning) stopScan(true); else startScanFlow();
        });
        btnDisconnect.setOnClickListener(v -> disconnect());

        // 2. 時鐘控制指令
        LinearLayout c2 = card(root, "2. 時鐘控制指令（0x1F10 / 特徵值 0x1F1F）");
        btnSyncTime = makeButton("一鍵對時並刷新螢幕 (DD + E2)", Color.parseColor("#059669"));
        btnTimeMode = makeButton("切換至時間模式 (E1 02 + E2)", Color.parseColor("#2563EB"));
        btnRefresh = makeButton("僅刷新螢幕 (E2)", Color.parseColor("#475569"));
        c2.addView(btnSyncTime);
        c2.addView(btnTimeMode);
        c2.addView(btnRefresh);
        btnSyncTime.setOnClickListener(v -> syncTime());
        btnTimeMode.setOnClickListener(v -> timeMode());
        btnRefresh.setOnClickListener(v -> {
            try { writeChar(charCtrl, new byte[]{(byte) 0xE2}, "手動刷新螢幕"); }
            catch (Exception e) { log("刷新失敗: " + e.getMessage()); }
        });

        // 3. 自訂 Hex
        LinearLayout c3 = card(root, "3. 自訂 Hex 指令測試");
        targetChannel = new Spinner(this);
        ArrayAdapter<String> spinAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"0x1F10 / 0x1F1F (控制通道)", "0x221F / 0x331F (擴充通道)"});
        targetChannel.setAdapter(spinAdapter);
        c3.addView(targetChannel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        customHex = makeInput("輸入 Hex，例如: E1 02 或 DD 6B 1F 10 31", null);
        customHex.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        LinearLayout.LayoutParams hexLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hexLp.topMargin = dp(10);
        hexLp.bottomMargin = dp(10);
        c3.addView(customHex, hexLp);
        btnSendHex = makeButton("發送", Color.parseColor("#475569"));
        c3.addView(btnSendHex);
        btnSendHex.setOnClickListener(v -> sendCustomHex());

        // 4. 日誌
        LinearLayout c4 = card(root, "4. 執行日誌");
        logScroll = new ScrollView(this);
        logScroll.setBackground(rounded(Color.parseColor("#0F172A"), 6));
        logView = new TextView(this);
        logView.setTextColor(Color.parseColor("#E2E8F0"));
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextSize(13);
        logView.setPadding(dp(12), dp(12), dp(12), dp(12));
        logScroll.addView(logView);
        c4.addView(logScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(250)));
        Button btnCopy = makeButton("複製日誌", Color.parseColor("#2563EB"));
        LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        copyLp.topMargin = dp(8);
        c4.addView(btnCopy, copyLp);
        btnCopy.setOnClickListener(v -> {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText("log", logView.getText()));
                Toast.makeText(this, "日誌已複製", Toast.LENGTH_SHORT).show();
            }
        });
        Button btnClear = makeButton("清除日誌", Color.parseColor("#475569"));
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clearLp.gravity = Gravity.END;
        clearLp.topMargin = dp(8);
        c4.addView(btnClear, clearLp);
        btnClear.setOnClickListener(v -> logView.setText(""));

        setContentView(scroll);
    }

    private void updateUI() {
        btnConnect.setEnabled(!connected);
        btnConnect.setText(scanning ? "停止搜尋" : "搜尋並連線");
        btnDisconnect.setEnabled(connected);
        btnSyncTime.setEnabled(connected && charCtrl != null);
        btnTimeMode.setEnabled(connected && charCtrl != null);
        btnRefresh.setEnabled(connected && charCtrl != null);
        targetChannel.setEnabled(connected);
        customHex.setEnabled(connected);
        btnSendHex.setEnabled(connected);
        for (Button b : new Button[]{btnConnect, btnDisconnect, btnSyncTime, btnTimeMode, btnRefresh, btnSendHex})
            styleButton(b);
        if (connected && currentDevice != null) {
            String name = safeName(currentDevice);
            statusBadge.setText("已連線：" + (name != null ? name : currentDevice.getAddress()));
            statusBadge.setBackground(rounded(Color.parseColor("#DCFCE7"), 4));
            statusBadge.setTextColor(Color.parseColor("#166534"));
        } else {
            statusBadge.setText("未連線");
            statusBadge.setBackground(rounded(Color.parseColor("#E2E8F0"), 4));
            statusBadge.setTextColor(Color.parseColor("#334155"));
        }
    }

    private void log(String msg) {
        ui.post(() -> {
            String now = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
            logView.append("[" + now + "] " + msg + "\n");
            logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    // ---------- Permissions ----------
    private boolean hasPermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestPermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            requestPermissions(new String[]{
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT}, REQ_PERM);
        } else {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, REQ_PERM);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERM) {
            if (hasPermissions()) startScanFlow();
            else log("錯誤：未取得藍牙權限，無法搜尋裝置。請在系統設定中允許藍牙（及舊版 Android 的位置）權限。");
        }
    }

    // ---------- Scanning ----------
    private void startScanFlow() {
        if (adapter == null) { log("錯誤：此裝置不支援藍牙。"); return; }
        if (!hasPermissions()) { requestPermissions(); return; }
        if (!adapter.isEnabled()) {
            log("藍牙未開啟，請求開啟藍牙...");
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_ENABLE_BT);
            return;
        }
        startScan();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ENABLE_BT) {
            if (resultCode == RESULT_OK) startScanFlow();
            else log("錯誤：藍牙未開啟，無法搜尋裝置。");
        }
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            BluetoothDevice device = result.getDevice();
            String name = null;
            if (result.getScanRecord() != null) name = result.getScanRecord().getDeviceName();
            if (name == null) name = safeName(device);
            String prefix = nameFilter.getText().toString().trim();
            if (!prefix.isEmpty() && (name == null || !name.startsWith(prefix))) return;
            String addr = device.getAddress();
            String label = (name != null ? name : "未命名") + "  " + addr + "  RSSI " + result.getRssi() + " dBm";
            ui.post(() -> {
                Integer idx = deviceIndex.get(addr);
                if (idx == null) {
                    deviceIndex.put(addr, foundDevices.size());
                    foundDevices.add(device);
                    deviceAdapter.add(label);
                    log("找到裝置: " + label);
                } else {
                    foundDevices.set(idx, device);
                    deviceAdapter.remove(deviceAdapter.getItem(idx));
                    deviceAdapter.insert(label, idx);
                }
                deviceAdapter.notifyDataSetChanged();
                deviceList.setVisibility(View.VISIBLE);
            });
        }

        @Override
        public void onScanFailed(int errorCode) {
            ui.post(() -> {
                scanning = false;
                log("搜尋失敗，錯誤代碼: " + errorCode);
                updateUI();
            });
        }
    };

    private void startScan() {
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) { log("錯誤：無法取得 BLE 掃描器。"); return; }
        foundDevices.clear();
        deviceIndex.clear();
        deviceAdapter.clear();
        deviceList.setVisibility(View.GONE);
        String prefix = nameFilter.getText().toString().trim();
        log("請求藍牙設備..." + (prefix.isEmpty() ? "（顯示全部裝置）" : "（名稱前綴: " + prefix + "）"));
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
        try {
            scanner.startScan(null, settings, scanCallback);
        } catch (SecurityException e) {
            log("搜尋失敗: " + e.getMessage());
            return;
        }
        scanning = true;
        updateUI();
        ui.postDelayed(() -> { if (scanning) stopScan(true); }, 15000);
    }

    private void stopScan(boolean announce) {
        if (scanner != null && scanning) {
            try { scanner.stopScan(scanCallback); } catch (SecurityException ignored) {}
        }
        scanning = false;
        if (announce) log("搜尋結束，共找到 " + foundDevices.size() + " 個裝置，點選裝置即可連線。");
        updateUI();
    }

    private String safeName(BluetoothDevice d) {
        try { return d.getName(); } catch (SecurityException e) { return null; }
    }

    // ---------- Connection ----------
    private void connectTo(BluetoothDevice device) {
        stopScan(false);
        currentDevice = device;
        String name = safeName(device);
        log("設備已找到: " + (name != null ? name : "未命名") + "，連線中...");
        try {
            gatt = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE);
        } catch (SecurityException e) {
            log("連線失敗: " + e.getMessage());
        }
    }

    private void disconnect() {
        if (gatt != null) {
            try { gatt.disconnect(); } catch (SecurityException ignored) {}
        }
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                log("GATT伺服器連接成功");
                try { g.discoverServices(); } catch (SecurityException e) { log("連線失敗: " + e.getMessage()); }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                log("設備已斷開連接");
                ui.post(() -> {
                    connected = false;
                    charCtrl = null;
                    charAux = null;
                    currentDevice = null;
                    synchronized (opQueue) { opQueue.clear(); opBusy = false; }
                    if (gatt != null) { try { gatt.close(); } catch (Exception ignored) {} gatt = null; }
                    updateUI();
                });
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                log("連線失敗: 服務探索失敗，狀態碼 " + status);
                disconnect();
                return;
            }
            log("裝置提供的服務清單：");
            for (BluetoothGattService svc : g.getServices()) {
                StringBuilder sb = new StringBuilder("服務 " + svc.getUuid());
                for (BluetoothGattCharacteristic c : svc.getCharacteristics()) {
                    sb.append("\n  特徵值 ").append(c.getUuid())
                      .append(" 屬性 0x").append(Integer.toHexString(c.getProperties()));
                }
                log(sb.toString());
            }
            BluetoothGattService ctrlService = g.getService(CTRL_SVC);
            if (ctrlService == null) {
                log("連線失敗: 找不到主控制服務 0x1F10");
                disconnect();
                return;
            }
            charCtrl = firstWritable(ctrlService);
            if (charCtrl == null) {
                log("連線失敗: 找不到 0x1F10 的可寫入特徵值");
                disconnect();
                return;
            }
            log("主控制通道連接成功 (特徵值: " + shortUuid(charCtrl.getUuid()) + ")");

            BluetoothGattService auxService = g.getService(AUX_SVC);
            if (auxService != null) {
                charAux = firstWritable(auxService);
                for (BluetoothGattCharacteristic c : auxService.getCharacteristics()) {
                    if ((c.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                        enableNotify(c);
                    }
                }
            }
            for (BluetoothGattService svc : g.getServices()) {
                for (BluetoothGattCharacteristic c : svc.getCharacteristics()) {
                    if ((c.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                        final BluetoothGattCharacteristic rc = c;
                        enqueue(() -> {
                            boolean started = false;
                            try { started = gatt.readCharacteristic(rc); }
                            catch (SecurityException ignored) {}
                            if (!started) nextOp();
                        });
                    }
                }
            }
            ui.post(() -> {
                connected = true;
                log("連接成功！");
                updateUI();
            });
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            byte[] v = c.getValue();
            String text = "";
            if (v != null) {
                try { text = new String(v, "UTF-8").trim(); } catch (Exception ignored) {}
                log("讀取 " + shortUuid(c.getUuid()) + ": " + bytesToHex(v)
                        + (text.isEmpty() ? "" : "  \"" + text + "\""));
            }
            nextOp();
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS)
                log("寫入失敗，狀態碼: " + status);
            nextOp();
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            nextOp();
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] v = c.getValue();
            if (v != null) log("收到回應: " + bytesToHex(v));
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            log("收到回應: " + bytesToHex(value));
        }
    };

    private BluetoothGattCharacteristic firstWritable(BluetoothGattService s) {
        for (BluetoothGattCharacteristic c : s.getCharacteristics()) {
            int p = c.getProperties();
            if ((p & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                    || (p & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) return c;
        }
        return null;
    }

    private String shortUuid(UUID u) {
        return u.toString().substring(4, 8).toUpperCase(Locale.US);
    }

    private void enableNotify(BluetoothGattCharacteristic c) {
        enqueue(() -> {
            try {
                gatt.setCharacteristicNotification(c, true);
                BluetoothGattDescriptor d = c.getDescriptor(CCCD);
                if (d == null) { nextOp(); return; }
                if (Build.VERSION.SDK_INT >= 33) {
                    int r = gatt.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    if (r != BluetoothGatt.GATT_SUCCESS) nextOp();
                } else {
                    d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    if (!gatt.writeDescriptor(d)) nextOp();
                }
            } catch (SecurityException e) {
                log("啟用通知失敗: " + e.getMessage());
                nextOp();
            }
        });
    }

    // ---------- GATT queue ----------
    private void enqueue(Runnable op) {
        synchronized (opQueue) {
            opQueue.add(op);
            if (!opBusy) {
                opBusy = true;
                Runnable first = opQueue.poll();
                if (first != null) first.run();
            }
        }
    }

    private void nextOp() {
        synchronized (opQueue) {
            Runnable next = opQueue.poll();
            if (next == null) opBusy = false;
            else next.run();
        }
    }

    // ---------- Writing ----------
    private void writeChar(BluetoothGattCharacteristic ch, byte[] data, String desc) {
        if (ch == null) throw new IllegalStateException("目標特徵值未就緒");
        if (gatt == null) throw new IllegalStateException("尚未連線");
        int props = ch.getProperties();
        boolean onlyNoResponse = (props & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                && (props & BluetoothGattCharacteristic.PROPERTY_WRITE) == 0;
        int writeType = onlyNoResponse
                ? BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                : BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
        enqueue(() -> {
            boolean started;
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    started = gatt.writeCharacteristic(ch, data, writeType) == BluetoothGatt.GATT_SUCCESS;
                } else {
                    ch.setWriteType(writeType);
                    ch.setValue(data);
                    started = gatt.writeCharacteristic(ch);
                }
            } catch (SecurityException e) {
                log("發送失敗: " + e.getMessage());
                nextOp();
                return;
            }
            if (!started) {
                log("發送失敗: 無法啟動寫入");
                nextOp();
                return;
            }
            log("發送數據: " + bytesToHex(data) + (desc != null && !desc.isEmpty() ? " (" + desc + ")" : ""));
            if (onlyNoResponse) ui.postDelayed(this::nextOp, 50);
            // with-response writes advance in onCharacteristicWrite
        });
    }

    // ---------- Commands ----------
    private void syncTime() {
        try {
            long nowMs = System.currentTimeMillis();
            long utcSec = nowMs / 1000;
            long offsetSec = TimeZone.getDefault().getOffset(nowMs) / 1000;
            long localSec = utcSec + offsetSec; // == utcSec - getTimezoneOffset()*60 in JS
            log("當前時間戳: " + utcSec + "，本地時區調整後: " + localSec);
            byte[] buf = new byte[5];
            buf[0] = (byte) 0xDD;
            buf[1] = (byte) (localSec >>> 24);
            buf[2] = (byte) (localSec >>> 16);
            buf[3] = (byte) (localSec >>> 8);
            buf[4] = (byte) localSec;
            writeChar(charCtrl, buf, "設定時間");
            ui.postDelayed(() -> {
                try {
                    writeChar(charCtrl, new byte[]{(byte) 0xE2}, "更新螢幕");
                    log("對時與更新完成！");
                } catch (Exception e) { log("對時失敗: " + e.getMessage()); }
            }, 150);
        } catch (Exception e) {
            log("對時失敗: " + e.getMessage());
        }
    }

    private void timeMode() {
        try {
            writeChar(charCtrl, new byte[]{(byte) 0xE1, 0x02}, "切換到時間模式");
            ui.postDelayed(() -> {
                try {
                    writeChar(charCtrl, new byte[]{(byte) 0xE2}, "更新螢幕");
                    log("模式切換完成！");
                } catch (Exception e) { log("切換失敗: " + e.getMessage()); }
            }, 150);
        } catch (Exception e) {
            log("切換失敗: " + e.getMessage());
        }
    }

    private void sendCustomHex() {
        try {
            byte[] bytes = hexToBytes(customHex.getText().toString());
            BluetoothGattCharacteristic target =
                    targetChannel.getSelectedItemPosition() == 1 ? charAux : charCtrl;
            writeChar(target, bytes, "自訂指令");
        } catch (Exception e) {
            log("發送失敗: " + e.getMessage());
        }
    }

    // ---------- Helpers ----------
    static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format(Locale.US, "%02X", bytes[i]));
        }
        return sb.toString();
    }

    static byte[] hexToBytes(String hexStr) {
        String clean = hexStr.replaceAll("[^0-9a-fA-F]", "");
        if (clean.isEmpty() || clean.length() % 2 != 0)
            throw new IllegalArgumentException("請輸入偶數長度的有效 Hex 字串");
        byte[] bytes = new byte[clean.length() / 2];
        for (int i = 0; i < clean.length(); i += 2) {
            bytes[i / 2] = (byte) Integer.parseInt(clean.substring(i, i + 2), 16);
        }
        return bytes;
    }

    @Override
    protected void onDestroy() {
        stopScan(false);
        if (gatt != null) {
            try { gatt.disconnect(); gatt.close(); } catch (Exception ignored) {}
        }
        super.onDestroy();
    }
}
