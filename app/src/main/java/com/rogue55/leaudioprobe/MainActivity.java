package com.rogue55.leaudioprobe;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothLeAudio;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

public class MainActivity extends Activity {
    private static final int REQUEST_BLUETOOTH_CONNECT = 1001;
    private TextView output;
    private Button probeButton;
    private BluetoothAdapter adapter;
    private boolean waitingForProfile = false;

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
        probeButton.setText("检查 LE Audio Profile");
        probeButton.setOnClickListener(v -> startProbe());
        layout.addView(probeButton);

        ScrollView scroll = new ScrollView(this);
        output = new TextView(this);
        output.setTextSize(15);
        output.setTextIsSelectable(true);
        output.setPadding(0, 24, 0, 0);
        scroll.addView(output);
        layout.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(layout);
        append("设备系统 API: " + android.os.Build.VERSION.SDK_INT);
        append("BluetoothAdapter: " + (adapter == null ? "不可用" : "可用"));
        append("本工具只读取 Profile 状态，不修改蓝牙配置。");
    }

    private void startProbe() {
        if (adapter == null) {
            append("结果：系统未提供 BluetoothAdapter。");
            return;
        }
        if (android.os.Build.VERSION.SDK_INT < 31) {
            append("结果：系统版本低于 Android 12，不支持公开 LE Audio Profile API。");
            return;
        }
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},
                    REQUEST_BLUETOOTH_CONNECT);
            return;
        }
        requestProfile();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_BLUETOOTH_CONNECT) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                requestProfile();
            } else {
                append("未授予附近设备权限，无法读取蓝牙 Profile。");
            }
        }
    }

    private void requestProfile() {
        if (waitingForProfile) {
            append("正在等待上一次 Profile 查询，请稍候。");
            return;
        }
        waitingForProfile = true;
        probeButton.setEnabled(false);
        append("");
        append("正在调用 BluetoothAdapter.getProfileProxy(..., LE_AUDIO)……");

        boolean accepted;
        try {
            accepted = adapter.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
                @Override
                public void onServiceConnected(int profile, BluetoothProfile proxy) {
                    waitingForProfile = false;
                    probeButton.setEnabled(true);
                    append("回调已触发，profile=" + profile);
                    append("Proxy 类型: " + proxy.getClass().getName());

                    if (profile == BluetoothProfile.LE_AUDIO && proxy instanceof BluetoothLeAudio) {
                        BluetoothLeAudio leAudio = (BluetoothLeAudio) proxy;
                        try {
                            List<android.bluetooth.BluetoothDevice> devices =
                                    leAudio.getConnectedDevices();
                            append("LE Audio Proxy: 已取得");
                            append("已连接 LE Audio 设备数: " + devices.size());
                            for (android.bluetooth.BluetoothDevice device : devices) {
                                append("设备: " + safeName(device) + " / " + safeAddress(device));
                            }
                            if (devices.isEmpty()) {
                                append("说明：Profile Proxy 可用，但当前没有通过 LE Audio Profile 连接的设备。");
                            }
                        } catch (SecurityException e) {
                            append("Proxy 已取得，但读取连接列表被系统拒绝: " + e);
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
            waitingForProfile = false;
            probeButton.setEnabled(true);
            append("调用异常: " + t.getClass().getName() + ": " + t.getMessage());
            return;
        }

        append("getProfileProxy 返回: " + accepted);
        if (!accepted) {
            waitingForProfile = false;
            probeButton.setEnabled(true);
            append("系统拒绝创建 LE Audio Profile Proxy（返回 false）。");
        } else {
            append("请求已提交；若系统未回调，可能是厂商蓝牙栈未向普通应用开放该 Profile。");
        }
    }

    private String safeName(android.bluetooth.BluetoothDevice device) {
        try { return String.valueOf(device.getName()); }
        catch (SecurityException e) { return "(无权读取名称)"; }
    }

    private String safeAddress(android.bluetooth.BluetoothDevice device) {
        try { return String.valueOf(device.getAddress()); }
        catch (SecurityException e) { return "(无权读取地址)"; }
    }

    private void append(String line) {
        output.append(line + "\n");
    }
}
