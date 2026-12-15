package com.rogue55.leaudioprobe;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothLeAudio;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.util.SparseArray;
import java.util.Map;
import android.bluetooth.BluetoothStatusCodes;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {
    private static final int REQUEST_BLUETOOTH_CONNECT = 1001;
    private static final int REQUEST_BLE_SCAN = 1002;
    private static final long SCAN_DURATION_MS = 10000L;
    private BluetoothLeScanner bleScanner;
    private ScanCallback bleScanCallback;
    private boolean scanRunning = false;
    private final Map<String, ScanResult> bleResults = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Set<String> i7Addresses = new HashSet<>();
    private static final long PROFILE_TIMEOUT_MS = 12000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView output;
    private Button probeButton;
    private BluetoothAdapter adapter;
    private long requestGeneration = 0;
    private int pendingProfiles = 0;
    private boolean receiverRegistered = false;

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || output == null) return;
            String action = intent.getAction();
            if (!BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED.equals(action)
                    && !BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action)
                    && !BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED.equals(action)) return;

            BluetoothDevice device = getDeviceExtra(intent);
            String name = device == null ? "未知设备" : safeName(device) + " / " + safeAddress(device);
            int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
            int previous = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1);

            if (BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED.equals(action)) {
                append("[LE Audio 连接事件] " + name + "：" + profileState(previous) + " → " + profileState(state));
            } else if (BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action)) {
                append("[A2DP 连接事件] " + name + "：" + profileState(previous) + " → " + profileState(state));
            } else {
                append("[A2DP 播放事件] " + name + "：" + a2dpPlayingState(previous) + " → " + a2dpPlayingState(state));
            }
        }
    };

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        adapter = manager == null ? null : manager.getAdapter();

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(32, 32, 32, 32);

        TextView title = new TextView(this);
        title.setText("LE Audio Probe");
        title.setTextSize(24);
        layout.addView(title);

        probeButton = new Button(this);
        probeButton.setText("执行完整蓝牙诊断");
        probeButton.setOnClickListener(v -> startProbe());
        layout.addView(probeButton);

        Button scanButton = new Button(this);
        scanButton.setText("扫描 i7 BLE 广播（10 秒）");
        scanButton.setOnClickListener(v -> startBleEvidenceScan());
        layout.addView(scanButton);

        ScrollView scroll = new ScrollView(this);
        output = new TextView(this);
        output.setTextSize(14);
        output.setTextIsSelectable(true);
        output.setPadding(0, 24, 0, 0);
        scroll.addView(output);
        layout.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(layout);
        registerStateReceiver();
        append("LE Audio Probe v5（只读诊断）");
        append("系统 API: " + Build.VERSION.SDK_INT);
        append("只读诊断：不会主动连接/断开设备，不修改系统设置。");
        append("建议：保持 i7 当前连接状态；先播放音乐，再点完整诊断。");
    }

    private void startProbe() {
        if (adapter == null) {
            append("系统未提供 BluetoothAdapter。");
            return;
        }
        if (Build.VERSION.SDK_INT < 31) {
            append("系统版本低于 Android 12，不支持本工具所需的 LE Audio API。");
            return;
        }
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQUEST_BLUETOOTH_CONNECT);
            return;
        }
        if (pendingProfiles > 0) {
            append("上一次检查尚未结束，请稍候。");
            return;
        }

        output.setText("");
        append("========== 基础状态 ==========");
        append("Bluetooth 开关: " + (adapter.isEnabled() ? "已开启" : "未开启"));
        append("系统 API: " + Build.VERSION.SDK_INT);

        if (Build.VERSION.SDK_INT >= 33) {
            append("系统 LE Audio 能力: " + queryFeature(adapter.isLeAudioSupported()));
            append("Broadcast Assistant: " + queryFeature(adapter.isLeAudioBroadcastAssistantSupported()));
            append("Broadcast Source: " + queryFeature(adapter.isLeAudioBroadcastSourceSupported()));
        } else {
            append("LE Audio 能力接口需要 API 33+，当前只检测 Profile 状态。");
        }

        Set<BluetoothDevice> bonded;
        try {
            bonded = adapter.getBondedDevices();
        } catch (Throwable t) {
            append("读取已配对设备失败: " + describe(t));
            return;
        }

        append("");
        append("========== 已配对设备与缓存信息 ==========");
        append("已配对设备数: " + bonded.size());
        for (BluetoothDevice device : bonded) {
            appendDeviceBasics(device);
        }

        append("");
        append("========== Profile 并行检查 ==========");
        append("同时读取 LE Audio 与传统 A2DP 状态；不发起设备连接。");
        final long generation = ++requestGeneration;
        pendingProfiles = 2;
        probeButton.setEnabled(false);
        requestProfile(BluetoothProfile.LE_AUDIO, generation);
        requestProfile(BluetoothProfile.A2DP, generation);
    }


    private void startBleEvidenceScan() {
        if (adapter == null || !adapter.isEnabled()) { append("请先开启蓝牙。"); return; }
        if (Build.VERSION.SDK_INT < 31) { append("BLE 扫描需要 Android 12+。"); return; }
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.ACCESS_FINE_LOCATION}, REQUEST_BLE_SCAN);
            return;
        }
        if (scanRunning) { append("扫描已经在进行。"); return; }
        bleScanner = adapter.getBluetoothLeScanner();
        if (bleScanner == null) { append("系统没有提供 BluetoothLeScanner。"); return; }

        output.setText("");
        bleResults.clear();
        i7Addresses.clear();
        try {
            for (BluetoothDevice bonded : adapter.getBondedDevices()) {
                if (isI7Name(safeName(bonded))) i7Addresses.add(safeAddress(bonded));
            }
        } catch (Throwable ignored) { }

        append("正在扫描 i7，10 秒。扫描期间不刷屏，结束后只显示匹配结果。");
        bleScanCallback = new ScanCallback() {
            @Override public void onScanResult(int callbackType, ScanResult result) {
                if (result != null) cacheScanResult(result);
            }
            @Override public void onBatchScanResults(List<ScanResult> results) {
                if (results != null) for (ScanResult result : results) cacheScanResult(result);
            }
            @Override public void onScanFailed(int errorCode) {
                scanRunning = false;
                append("BLE 扫描失败，错误码：" + errorCode);
                renderBleResults();
            }
        };
        try {
            ScanSettings settings = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
            bleScanner.startScan(null, settings, bleScanCallback);
            scanRunning = true;
            handler.postDelayed(() -> stopBleEvidenceScan(), SCAN_DURATION_MS);
        } catch (Throwable t) { scanRunning = false; append("启动 BLE 扫描失败：" + describe(t)); }
    }

    private void cacheScanResult(ScanResult result) {
        String address = safeAddress(result.getDevice());
        int sid = Build.VERSION.SDK_INT >= 26 ? result.getAdvertisingSid() : 255;
        // A single Bluetooth address may expose multiple advertising sets.
        // Keep each SID independently so a LE Audio announcement is not overwritten.
        String key = address + "#" + sid;
        synchronized (bleResults) {
            ScanResult previous = bleResults.get(key);
            if (previous == null && bleResults.size() >= 256) return;
            int newLength = result.getScanRecord() == null ? 0 : result.getScanRecord().getBytes().length;
            int oldLength = previous == null || previous.getScanRecord() == null
                    ? 0 : previous.getScanRecord().getBytes().length;
            if (previous == null || newLength > oldLength
                    || (newLength == oldLength && result.getRssi() > previous.getRssi())) {
                bleResults.put(key, result);
            }
        }
    }

    private void stopBleEvidenceScan() {
        if (!scanRunning || bleScanner == null || bleScanCallback == null) return;
        try { bleScanner.stopScan(bleScanCallback); }
        catch (Throwable t) { append("停止扫描时出现异常：" + describe(t)); }
        scanRunning = false;
        renderBleResults();
    }

    private void renderBleResults() {
        List<ScanResult> all;
        synchronized (bleResults) { all = new ArrayList<>(bleResults.values()); }
        List<ScanResult> matches = new ArrayList<>();
        for (ScanResult result : all) if (isI7ScanResult(result)) matches.add(result);

        append("");
        append("========== i7 BLE 扫描结果 ==========");
        append("收集到 " + all.size() +  " 组不同的 MAC / Advertising SID 记录。");
        if (!matches.isEmpty()) {
            append("匹配到 " + matches.size() + " 组疑似 i7 广播：");
            for (ScanResult result : matches) appendDetailedScanResult(result);
        } else {
            all.sort((a, b) -> Integer.compare(b.getRssi(), a.getRssi()));
            append("暂时没能从名称识别 i7。只列出信号最强的 8 个设备供定位：");
            int count = Math.min(8, all.size());
            for (int i = 0; i < count; i++) {
                ScanResult result = all.get(i);
                ScanRecord record = result.getScanRecord();
                String name = record != null && record.getDeviceName() != null
                        ? record.getDeviceName() : safeName(result.getDevice());
                List<ParcelUuid> uuids = record == null ? null : record.getServiceUuids();
                append("[候选] " + name + " / " + safeAddress(result.getDevice())
                        + " RSSI=" + result.getRssi()
                        + " UUID=" + (uuids == null ? "无" : uuids.toString()));
            }
            if (all.isEmpty()) append("没有收到 BLE 广播。请确认 i7 已开机并靠近手机。");
        }
        append("========== 扫描结束 ==========");
    }

    private boolean isI7ScanResult(ScanResult result) {
        String address = safeAddress(result.getDevice());
        if (i7Addresses.contains(address)) return true;
        ScanRecord record = result.getScanRecord();
        String name = record == null ? "" : record.getDeviceName();
        if (name == null || name.isEmpty()) name = safeName(result.getDevice());
        return isI7Name(name);
    }

    private boolean isI7Name(String name) {
        if (name == null) return false;
        String normalized = name.toLowerCase(java.util.Locale.ROOT).replace(" ", "");
        return normalized.contains("i7") || normalized.contains("earfeel")
                || normalized.contains("rose") || normalized.contains("弱水");
    }

    private void appendDetailedScanResult(ScanResult result) {
        ScanRecord record = result.getScanRecord();
        BluetoothDevice device = result.getDevice();
        String name = record != null && record.getDeviceName() != null
                ? record.getDeviceName() : safeName(device);
        append("");
        append("[i7 BLE] " + name + " / " + safeAddress(device) + " RSSI=" + result.getRssi()
                + " connectable=" + result.isConnectable()
                + " PHY=" + result.getPrimaryPhy() + "/" + result.getSecondaryPhy()
                + " SID=" + result.getAdvertisingSid());
        if (record == null) { append("  ScanRecord=null"); return; }
        byte[] raw = record.getBytes();
        append("  Raw AD (" + (raw == null ? 0 : raw.length) + " bytes): " + hex(raw));
        append("  广播名称: " + record.getDeviceName());
        List<ParcelUuid> uuids = record.getServiceUuids();
        append("  Service UUIDs: " + (uuids == null ? "无" : uuids.toString()));
        SparseArray<byte[]> manufacturers = record.getManufacturerSpecificData();
        if (manufacturers != null) for (int i = 0; i < manufacturers.size(); i++)
            append("  Manufacturer ID=0x" + Integer.toHexString(manufacturers.keyAt(i)) + " Data=" + hex(manufacturers.valueAt(i)));
        Map<ParcelUuid, byte[]> serviceData = record.getServiceData();
        if (serviceData != null) for (Map.Entry<ParcelUuid, byte[]> entry : serviceData.entrySet())
            append("  Service Data " + entry.getKey() + ": " + hex(entry.getValue()));
        append("  Tx Power=" + record.getTxPowerLevel() + " dBm");
    }

    private String hex(byte[] data) {
        if (data == null || data.length == 0) return "(空)";
        StringBuilder out = new StringBuilder();
        for (byte b : data) out.append(String.format(java.util.Locale.US, "%02X ", b & 0xff));
        return out.toString().trim();
    }

    private void appendDeviceBasics(BluetoothDevice device) {
        append("");
        append("设备: " + safeName(device) + " / " + safeAddress(device));
        try {
            int type = device.getType();
            String label;
            switch (type) {
                case BluetoothDevice.DEVICE_TYPE_CLASSIC: label = "CLASSIC"; break;
                case BluetoothDevice.DEVICE_TYPE_LE: label = "LE"; break;
                case BluetoothDevice.DEVICE_TYPE_DUAL: label = "DUAL"; break;
                default: label = "UNKNOWN(" + type + ")";
            }
            append("设备类型: " + label);
        } catch (Throwable t) {
            append("设备类型读取失败: " + describe(t));
        }

        try {
            ParcelUuid[] uuids = device.getUuids();
            if (uuids == null || uuids.length == 0) {
                append("缓存 UUID: 无（未缓存/系统未提供；本工具不会主动发起发现）");
            } else {
                append("缓存 UUID 数: " + uuids.length);
                for (ParcelUuid uuid : uuids) append("  UUID: " + uuid);
            }
        } catch (Throwable t) {
            append("缓存 UUID 读取失败: " + describe(t));
        }
    }

    private void requestProfile(int profileId, long generation) {
        String profileName = profileId == BluetoothProfile.LE_AUDIO ? "LE Audio" : "A2DP";
        final boolean[] completed = {false};
        final Runnable timeout = () -> {
            if (generation != requestGeneration || completed[0]) return;
            completed[0] = true;
            append(profileName + " Profile：等待系统回调超过 " + (PROFILE_TIMEOUT_MS / 1000) + " 秒，超时。");
            finishOneProfile(generation);
        };
        handler.postDelayed(timeout, PROFILE_TIMEOUT_MS);

        boolean accepted;
        try {
            accepted = adapter.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
                @Override
                public void onServiceConnected(int profile, BluetoothProfile proxy) {
                    handler.removeCallbacks(timeout);
                    if (generation != requestGeneration || completed[0] || isFinishing() || isDestroyed()) {
                        if (proxy != null) adapter.closeProfileProxy(profile, proxy);
                        return;
                    }
                    completed[0] = true;
                    append("");
                    append("[" + profileName + "] Proxy 回调成功，profile=" + profile
                            + "，类型=" + (proxy == null ? "null" : proxy.getClass().getName()));

                    if (profileId == BluetoothProfile.LE_AUDIO && proxy instanceof BluetoothLeAudio) {
                        inspectLeAudio((BluetoothLeAudio) proxy);
                    } else if (profileId == BluetoothProfile.A2DP && proxy instanceof BluetoothA2dp) {
                        inspectA2dp((BluetoothA2dp) proxy);
                    } else {
                        append(profileName + "：系统返回的 Proxy 类型不匹配或为空。");
                    }

                    if (proxy != null) {
                        try { adapter.closeProfileProxy(profile, proxy); }
                        catch (Throwable t) { append(profileName + " Proxy 关闭异常: " + describe(t)); }
                    }
                    finishOneProfile(generation);
                }

                @Override
                public void onServiceDisconnected(int profile) {
                    append("[" + profileName + "] Profile 服务断开，profile=" + profile);
                }
            }, profileId);
        } catch (Throwable t) {
            handler.removeCallbacks(timeout);
            if (!completed[0] && generation == requestGeneration) {
                completed[0] = true;
                append(profileName + " getProfileProxy 异常: " + describe(t));
                finishOneProfile(generation);
            }
            return;
        }

        append(profileName + " getProfileProxy 返回: " + accepted);
        if (!accepted) {
            handler.removeCallbacks(timeout);
            if (!completed[0] && generation == requestGeneration) {
                completed[0] = true;
                append(profileName + "：系统拒绝创建 Profile Proxy。");
                finishOneProfile(generation);
            }
        }
    }

    private void inspectLeAudio(BluetoothLeAudio leAudio) {
        try {
            List<BluetoothDevice> connected = leAudio.getConnectedDevices();
            append("LE Audio 已连接设备数: " + connected.size());
            for (BluetoothDevice d : connected) append("  LE Audio 已连接: " + safeName(d) + " / " + safeAddress(d));

            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            append("已配对设备 LE Audio 状态:");
            for (BluetoothDevice d : bonded) {
                int state = leAudio.getConnectionState(d);
                append("  " + safeName(d) + ": " + profileState(state));
                if (Build.VERSION.SDK_INT >= 33) {
                    try {
                        int group = leAudio.getGroupId(d);
                        append("    Group ID: " + group + (group == BluetoothLeAudio.GROUP_ID_INVALID
                                ? "（无有效 LE Audio 组）" : "（有效分组）"));
                    } catch (Throwable t) {
                        append("    Group ID 查询失败: " + describe(t));
                    }
                }
            }
        } catch (Throwable t) {
            append("LE Audio 状态读取失败: " + describe(t));
        }
    }

    private void inspectA2dp(BluetoothA2dp a2dp) {
        try {
            List<BluetoothDevice> connected = a2dp.getConnectedDevices();
            append("A2DP 已连接设备数: " + connected.size());
            for (BluetoothDevice d : connected) {
                append("  A2DP 已连接: " + safeName(d) + " / " + safeAddress(d));
                try { append("    A2DP 正在播放: " + a2dp.isA2dpPlaying(d)); }
                catch (Throwable t) { append("    A2DP 播放状态读取失败: " + describe(t)); }
            }

            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            append("已配对设备 A2DP 状态:");
            for (BluetoothDevice d : bonded) {
                int state = a2dp.getConnectionState(d);
                append("  " + safeName(d) + ": " + profileState(state));
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    try { append("    正在播放: " + a2dp.isA2dpPlaying(d)); }
                    catch (Throwable t) { append("    播放状态读取失败: " + describe(t)); }
                }
            }
        } catch (Throwable t) {
            append("A2DP 状态读取失败: " + describe(t));
        }
    }

    private void finishOneProfile(long generation) {
        if (generation != requestGeneration) return;
        pendingProfiles = Math.max(0, pendingProfiles - 1);
        if (pendingProfiles == 0) {
            probeButton.setEnabled(true);
            append("");
            append("========== 本次诊断结束 ==========");
            append("注意：A2DP 已连接/正在播放 + LE Audio 未连接，说明当前系统媒体链路仍走经典 A2DP；");
            append("LE Audio Group ID=-1 表示系统未给该设备分配有效 LE Audio 组。");
            append("以上状态不能单独证明音频流的实际 Codec，也不能单独证明存在厂商白名单拦截。");
        }
    }

    private void registerStateReceiver() {
        if (receiverRegistered) return;
        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED);
        filter.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        filter.addAction(BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(stateReceiver, filter);
            }
            receiverRegistered = true;
        } catch (Throwable t) {
            append("注册连接状态监听失败: " + describe(t));
        }
    }

    private BluetoothDevice getDeviceExtra(Intent intent) {
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
            }
            return (BluetoothDevice) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private String queryFeature(int status) {
        if (status == BluetoothStatusCodes.FEATURE_SUPPORTED) return "支持";
        if (status == BluetoothStatusCodes.FEATURE_NOT_SUPPORTED) return "不支持";
        if (status == BluetoothStatusCodes.ERROR_BLUETOOTH_NOT_ENABLED) return "蓝牙未开启";
        return "未知状态(" + status + ")";
    }

    private String profileState(int state) {
        switch (state) {
            case BluetoothProfile.STATE_CONNECTED: return "已连接";
            case BluetoothProfile.STATE_CONNECTING: return "连接中";
            case BluetoothProfile.STATE_DISCONNECTED: return "未连接";
            case BluetoothProfile.STATE_DISCONNECTING: return "断开中";
            default: return "未知(" + state + ")";
        }
    }

    private String a2dpPlayingState(int state) {
        if (state == BluetoothA2dp.STATE_PLAYING) return "正在播放";
        if (state == BluetoothA2dp.STATE_NOT_PLAYING) return "未播放";
        return "未知(" + state + ")";
    }

    private String safeName(BluetoothDevice device) {
        try {
            String name = device.getName();
            return name == null ? "(无设备名称)" : name;
        } catch (Throwable e) {
            return "(名称不可读)";
        }
    }

    private String safeAddress(BluetoothDevice device) {
        try { return String.valueOf(device.getAddress()); }
        catch (Throwable e) { return "(地址不可读)"; }
    }

    private String describe(Throwable t) {
        return t.getClass().getSimpleName() + ": " + t.getMessage();
    }

    private void append(String line) {
        if (output != null) output.append(line + "\n");
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_BLE_SCAN) {
            if (grantResults.length >= 3 && grantResults[0] == PackageManager.PERMISSION_GRANTED
                    && grantResults[1] == PackageManager.PERMISSION_GRANTED
                    && grantResults[2] == PackageManager.PERMISSION_GRANTED) startBleEvidenceScan();
            else append("未授予附近设备/扫描/定位权限，无法筛选已配对耳机。");
        } else if (requestCode == REQUEST_BLUETOOTH_CONNECT) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) startProbe();
            else append("未授予附近设备权限，无法读取蓝牙状态。");
        }
    }

    @Override
    protected void onDestroy() {
        requestGeneration++;
        pendingProfiles = 0;
        if (receiverRegistered) {
            try { unregisterReceiver(stateReceiver); } catch (Throwable ignored) { }
            receiverRegistered = false;
        }
        super.onDestroy();
    }
}