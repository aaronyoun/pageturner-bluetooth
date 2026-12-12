package com.example.pageturner;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Build;
import android.util.Log;

import java.util.concurrent.Executors;

/**
 * Minimal probe: verify whether this phone allows a THIRD app to register a
 * classic Bluetooth HID device (BluetoothHidDevice), or whether the channel is
 * currently occupied by 陶海理's 遥控助手. No page-turn logic here — diagnostics only.
 */
final class ClassicHidProbe {
    private static final String TAG = "ClassicHidProbe";

    /** Standard boot keyboard HID report descriptor (from Android BluetoothHidDevice docs). */
    private static final byte[] KEYBOARD_DESCRIPTOR = new byte[] {
            (byte)0x05, (byte)0x01, (byte)0x09, (byte)0x06, (byte)0xA1, (byte)0x01, (byte)0x05, (byte)0x07,
            (byte)0x19, (byte)0xE0, (byte)0x29, (byte)0xE7, (byte)0x15, (byte)0x00, (byte)0x25, (byte)0x01,
            (byte)0x75, (byte)0x01, (byte)0x95, (byte)0x08, (byte)0x81, (byte)0x02, (byte)0x95, (byte)0x01,
            (byte)0x75, (byte)0x08, (byte)0x81, (byte)0x03, (byte)0x95, (byte)0x05, (byte)0x75, (byte)0x01,
            (byte)0x05, (byte)0x08, (byte)0x19, (byte)0x01, (byte)0x29, (byte)0x05, (byte)0x91, (byte)0x02,
            (byte)0x95, (byte)0x01, (byte)0x75, (byte)0x03, (byte)0x91, (byte)0x03, (byte)0x95, (byte)0x06,
            (byte)0x75, (byte)0x08, (byte)0x15, (byte)0x00, (byte)0x25, (byte)0x65, (byte)0x05, (byte)0x07,
            (byte)0x19, (byte)0x00, (byte)0x29, (byte)0x65, (byte)0x81, (byte)0x00, (byte)0xC0
    };

    static volatile String result = "未测试";
    private BluetoothHidDevice hidDevice;
    private BluetoothAdapter adapter;

    void run(Context context) {
        result = "正在获取 HID profile...";
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            result = "系统版本过低，不支持经典蓝牙 HID";
            return;
        }
        adapter = ((android.bluetooth.BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE)).getAdapter();
        if (adapter == null) {
            result = "BluetoothAdapter 为 null";
            return;
        }
        boolean ok = adapter.getProfileProxy(context.getApplicationContext(), listener, BluetoothProfile.HID_DEVICE);
        Log.i(TAG, "getProfileProxy returned " + ok);
        if (!ok) {
            result = "getProfileProxy 失败";
        }
    }

    private final BluetoothProfile.ServiceListener listener = new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (profile != BluetoothProfile.HID_DEVICE) {
                return;
            }
            hidDevice = (BluetoothHidDevice) proxy;
            Log.i(TAG, "HID profile connected: " + hidDevice);
            try {
                BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                        "PageTurnerProbe",
                        "Page turner probe",
                        "WorkBuddy",
                        BluetoothHidDevice.SUBCLASS1_KEYBOARD,
                        KEYBOARD_DESCRIPTOR);
                boolean registered = hidDevice.registerApp(
                        sdp, null, null, Executors.newSingleThreadExecutor(), callback);
                Log.i(TAG, "registerApp returned " + registered);
                result = registered ? "已提交注册，等待 onAppStatusChanged..." : "registerApp 返回 false（可能被占用）";
            } catch (Throwable t) {
                Log.e(TAG, "registerApp threw", t);
                result = "registerApp 异常: " + t.getClass().getSimpleName();
            }
        }

        @Override
        public void onServiceDisconnected(int profile) {
            Log.i(TAG, "HID profile disconnected");
            hidDevice = null;
        }
    };

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override
        public void onAppStatusChanged(BluetoothDevice device, boolean registered) {
            Log.i(TAG, "onAppStatusChanged registered=" + registered + " device=" + device);
            result = registered
                    ? "✅ 注册成功！经典蓝牙 HID 可用"
                    : "❌ 注册失败：通道可能被陶海理遥控助手占用（需先停用/断开它）";
        }

        @Override
        public void onConnectionStateChanged(BluetoothDevice device, int state) {
            Log.i(TAG, "onConnectionStateChanged state=" + state + " device=" + device);
        }
    };

    void close() {
        if (hidDevice != null && adapter != null) {
            try {
                hidDevice.unregisterApp();
                adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hidDevice);
            } catch (Throwable t) {
                Log.w(TAG, "close failed", t);
            }
            hidDevice = null;
        }
    }
}
