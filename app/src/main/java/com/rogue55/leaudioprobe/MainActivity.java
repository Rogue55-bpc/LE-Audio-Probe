package com.rogue55.leaudioprobe;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothLeAudio;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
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
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {
    private static final int REQUEST_BLUETOOTH_CONNECT = 1001;
    private static final long PROFILE_TIMEOUT_MS = 10000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView output;
    private Button probeButton;
    private BluetoothAdapter adapter;
    private boolean waitingForProfile = false;
    private long requestGeneration = 0;
    private boolean receiverRegistered = false;

    private final BroadcastReceiver leAudioStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || output == null) return;
            String action = intent.getAction();
            if (!BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED.equals(action)) return;
            int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
            int previous = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1);
            BluetoothDevice device = null;
            if (Build.VERSION.SDK_INT >= 33) {
                device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
            } else {
                device = (BluetoothDevice) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            }
            append("[LE Audio 状态广播] " + (device == null ? "未知设备" : safeName(device) + " / " + safeAddress(device))
                    + "：" + profileState(previous) + " → " + profileState(state));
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
        probeButton.setText("执行完整 LE Audio 检查");
        probeButton.setOnClickListener(v -> startProbe());
        layout.addView(probeButton);

        ScrollView scroll = new ScrollView(this);
        output = new TextView(this);
        output.setTextSize(14);
        output.setTextIsSelectable(true);
        output.setPadding(0, 24, 0, 0);
        scroll.addView(output);
        layout.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(layout);
        registerLeAudioStateReceiver();
        append("LE Audio Probe（只读诊断）");
        append("系统 API: " + Build.VERSION.SDK_INT);
        append("BluetoothAdapter: " + (adapter == null ? "不可用" : "可用"));
        append("不会修改蓝牙配置、配对关系或连接状态。");
        append("提示：测试时让 i7 保持当前蓝牙连接状态。");
    }

    private void startProbe() {
        if (adapter == null) {
            append("结果：系统未提供 BluetoothAdapter。");
            return;
        }
        if (Build.VERSION.SDK_INT < 31) {
            append("结果：系统版本低于 Android 12，不支持公开 LE Audio Profile API。");
            return;
        }
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},
                    REQUEST_BLUETOOTH_CONNECT);
            return;
        }
        if (waitingForProfile) {
            append("上一次 Profile 查询仍在等待，请稍候。");
            return;
        }

        output.setText("");
        append("========== 系统能力 ==========");
        append("Bluetooth 开关: " + (adapter.isEnabled() ? "已开启" : "未开启"));

        if (Build.VERSION.SDK_INT >= 33) {
            try {
                int status = adapter.isLeAudioSupported();
                append("系统 LE Audio 能力: " + featureStatus(status));
            } catch (Throwable t) {
                append("读取 LE Audio 能力异常: " + describe(t));
            }
            try {
                int status = adapter.isLeAudioBroadcastAssistantSupported();
                append("LE Audio Broadcast Assistant: " + featureStatus(status));
            } catch (Throwable t) {
                append("读取 Broadcast Assistant 能力异常: " + describe(t));
            }
            try {
                int status = adapter.isLeAudioBroadcastSourceSupported();
                append("LE Audio Broadcast Source: " + featureStatus(status));
            } catch (Throwable t) {
                append("读取 Broadcast Source 能力异常: " + describe(t));
            }
        } else {
            append("系统能力查询：isLeAudioSupported 等接口要求 Android 13 / API 33 及以上。");
        }

        append("");
        append("========== 已配对设备 ==========");
        try {
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            append("系统已配对蓝牙设备数: " + bonded.size());
            for (BluetoothDevice device : bonded) {
                append("已配对: " + safeName(device) + " / " + safeAddress(device));
            }
        } catch (Throwable t) {
            append("读取已配对设备失败: " + describe(t));
        }

        requestProfile();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_BLUETOOTH_CONNECT) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startProbe();
            } else {
                append("未授予附近设备权限，无法读取蓝牙状态。");
            }
        }
    }

    private void requestProfile() {
        waitingForProfile = true;
        probeButton.setEnabled(false);
        append("");
        append("========== LE Audio Profile ==========");
        append("正在调用 BluetoothAdapter.getProfileProxy(..., LE_AUDIO)……");

        final long requestId = ++requestGeneration;
        final Runnable timeout = () -> {
            if (requestId == requestGeneration && waitingForProfile) {
                waitingForProfile = false;
                probeButton.setEnabled(true);
                append("等待 Profile 回调超过 10 秒，已超时。");
                append("说明：请求已被接受但未收到回调；可能是系统蓝牙服务响应异常或厂商实现问题。");
                append("若稍后收到迟到回调，将安全关闭 Proxy 并忽略该结果。");
            }
        };
        handler.postDelayed(timeout, PROFILE_TIMEOUT_MS);

        boolean accepted;
        try {
            accepted = adapter.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
                @Override
                public void onServiceConnected(int profile, BluetoothProfile proxy) {
                    handler.removeCallbacks(timeout);
                    if (requestId != requestGeneration || !waitingForProfile
                            || isFinishing() || isDestroyed()) {
                        append("收到过期查询的迟到回调，忽略结果并关闭 Proxy。");
                        if (proxy != null) adapter.closeProfileProxy(profile, proxy);
                        return;
                    }
                    waitingForProfile = false;
                    probeButton.setEnabled(true);
                    if (proxy == null) {
                        append("系统回调了 Profile，但 Proxy 为空。");
                        return;
                    }
                    append("回调已触发，profile=" + profile);
                    append("Proxy 类型: " + proxy.getClass().getName());

                    if (profile == BluetoothProfile.LE_AUDIO && proxy instanceof BluetoothLeAudio) {
                        BluetoothLeAudio leAudio = (BluetoothLeAudio) proxy;
                        append("LE Audio Proxy: 已取得");
                        try {
                            List<BluetoothDevice> connected = leAudio.getConnectedDevices();
                            append("LE Audio 已连接设备数: " + connected.size());
                            for (BluetoothDevice device : connected) {
                                append("LE Audio 已连接: " + safeName(device) + " / " + safeAddress(device));
                            }

                            append("");
                            append("========== 已配对设备的 LE Audio Profile 状态 ==========");
                            try {
                                Set<BluetoothDevice> bonded = adapter.getBondedDevices();
                                int connectedCount = 0;
                                for (BluetoothDevice device : bonded) {
                                    int state = leAudio.getConnectionState(device);
                                    append(safeName(device) + "： " + profileState(state)
                                            + " / " + safeAddress(device));
                                    if (Build.VERSION.SDK_INT >= 33) {
                                        try {
                                            int groupId = leAudio.getGroupId(device);
                                            append("  LE Audio Group ID: " + groupId
                                                    + (groupId == BluetoothLeAudio.GROUP_ID_INVALID
                                                    ? "（无有效 LE Audio 组）" : "（已分组）"));
                                        } catch (Throwable groupError) {
                                            append("  LE Audio Group ID 查询失败: " + describe(groupError));
                                        }
                                    }
                                    if (state == BluetoothProfile.STATE_CONNECTED) {
                                        connectedCount++;
                                    }
                                }
                                append("配对设备中 LE Audio 已连接数: " + connectedCount);
                            } catch (Throwable t) {
                                append("逐设备查询 LE Audio 状态失败: " + describe(t));
                            }

                            if (connected.isEmpty()) {
                                append("");
                                append("结论：Profile Proxy 可用，但当前没有设备通过 LE Audio Profile 连接。");
                            }
                        } catch (Throwable t) {
                            append("读取 LE Audio Profile 状态失败: " + describe(t));
                        } finally {
                            adapter.closeProfileProxy(BluetoothProfile.LE_AUDIO, leAudio);
                            append("已关闭 Profile Proxy。");
                        }
                    } else {
                        append("系统返回的不是 LE Audio Proxy。");
                        adapter.closeProfileProxy(profile, proxy);
                    }
                }

                @Override
                public void onServiceDisconnected(int profile) {
                    append("Profile 服务断开，profile=" + profile);
                }
            }, BluetoothProfile.LE_AUDIO);
        } catch (Throwable t) {
            handler.removeCallbacks(timeout);
            if (requestId == requestGeneration) {
                waitingForProfile = false;
                probeButton.setEnabled(true);
            }
            append("调用异常: " + describe(t));
            return;
        }

        append("getProfileProxy 返回: " + accepted);
        if (!accepted) {
            handler.removeCallbacks(timeout);
            if (requestId == requestGeneration) {
                waitingForProfile = false;
                probeButton.setEnabled(true);
            }
            append("系统拒绝创建 LE Audio Profile Proxy（返回 false）。");
        } else {
            append("请求已提交，等待系统回调（最长 10 秒）。");
        }
    }

    private void registerLeAudioStateReceiver() {
        if (receiverRegistered) return;
        IntentFilter filter = new IntentFilter(BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(leAudioStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(leAudioStateReceiver, filter);
            }
            receiverRegistered = true;
            append("已监听 LE Audio 连接状态广播（仅记录状态，不发起连接）。");
        } catch (Throwable t) {
            append("注册 LE Audio 状态监听失败: " + describe(t));
        }
    }

    private String featureStatus(int status) {
        if (status == BluetoothStatusCodes.FEATURE_SUPPORTED) return "支持（FEATURE_SUPPORTED）";
        if (status == BluetoothStatusCodes.FEATURE_NOT_SUPPORTED) return "不支持（FEATURE_NOT_SUPPORTED）";
        if (status == BluetoothStatusCodes.ERROR_BLUETOOTH_NOT_ENABLED) return "蓝牙未开启";
        if (status == BluetoothStatusCodes.ERROR_UNKNOWN) return "未知错误（ERROR_UNKNOWN）";
        return "其他状态码: " + status;
    }

    private String profileState(int state) {
        switch (state) {
            case BluetoothProfile.STATE_CONNECTED: return "已连接";
            case BluetoothProfile.STATE_CONNECTING: return "连接中";
            case BluetoothProfile.STATE_DISCONNECTED: return "未连接";
            case BluetoothProfile.STATE_DISCONNECTING: return "断开中";
            default: return "未知状态(" + state + ")";
        }
    }

    private String safeName(BluetoothDevice device) {
        try {
            String name = device.getName();
            return name == null ? "(无设备名称)" : name;
        } catch (SecurityException e) {
            return "(无权读取名称)";
        }
    }

    private String safeAddress(BluetoothDevice device) {
        try {
            return String.valueOf(device.getAddress());
        } catch (SecurityException e) {
            return "(无权读取地址)";
        }
    }

    private String describe(Throwable t) {
        return t.getClass().getName() + ": " + t.getMessage();
    }

    private void append(String line) {
        output.append(line + "\n");
    }

    @Override
    protected void onDestroy() {
        requestGeneration++;
        waitingForProfile = false;
        if (receiverRegistered) {
            try { unregisterReceiver(leAudioStateReceiver); } catch (Throwable ignored) { }
            receiverRegistered = false;
        }
        super.onDestroy();
    }
}