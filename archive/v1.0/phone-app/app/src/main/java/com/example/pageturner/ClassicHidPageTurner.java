package com.example.pageturner;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Build;
import android.util.Log;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Classic Bluetooth HID keyboard peripheral (BR/EDR HID Profile), replacing the
 * previous BLE HID approach. The iReader Smart X only pairs with classic HID
 * keyboards (it saw the phone as "neo5"), not BLE HID peripherals.
 *
 * The report descriptor below is byte-for-byte copied from 陶海理's 遥控助手
 * (com.android.superli.btremote), which is already proven to work with the
 * Smart X: Report ID 2 = boot keyboard, Report ID 3 = consumer control.
 */
final class ClassicHidPageTurner {
    private static final String TAG = "ClassicHidPageTurner";

    /** Polled by MainActivity to show connection/registration state. */
    static volatile String status = "未启动";

    private static final int REPORT_ID_KEYBOARD = 2;
    private static final int REPORT_ID_CONSUMER = 3;

    private static final int KEY_PAGE_UP = 0x4B;
    private static final int KEY_PAGE_DOWN = 0x4E;
    private static final int CONSUMER_VOLUME_UP = 0xE9;
    private static final int CONSUMER_VOLUME_DOWN = 0xEA;

    /** The paired iReader Smart X (HID host). Used to pick the right report target. */
    private static final String READER_ADDRESS = "B8:C3:BF:A2:D1:3A";

    /** Keyboard (Report ID 2) + Consumer Control (Report ID 3) descriptor. */
    private static final byte[] HID_DESCRIPTOR = new byte[] {
            (byte)0x05, (byte)0x01, (byte)0x09, (byte)0x06, (byte)0xA1, (byte)0x01, (byte)0x85, (byte)0x02,
            (byte)0x05, (byte)0x07, (byte)0x19, (byte)0xE0, (byte)0x29, (byte)0xE7, (byte)0x15, (byte)0x00,
            (byte)0x25, (byte)0x01, (byte)0x75, (byte)0x01, (byte)0x95, (byte)0x08, (byte)0x81, (byte)0x02,
            (byte)0x95, (byte)0x01, (byte)0x75, (byte)0x08, (byte)0x81, (byte)0x03, (byte)0x95, (byte)0x05,
            (byte)0x75, (byte)0x01, (byte)0x05, (byte)0x08, (byte)0x19, (byte)0x01, (byte)0x29, (byte)0x05,
            (byte)0x91, (byte)0x02, (byte)0x95, (byte)0x01, (byte)0x75, (byte)0x03, (byte)0x91, (byte)0x03,
            (byte)0x95, (byte)0x06, (byte)0x75, (byte)0x08, (byte)0x15, (byte)0x00, (byte)0x25, (byte)0x65,
            (byte)0x05, (byte)0x07, (byte)0x19, (byte)0x00, (byte)0x29, (byte)0x65, (byte)0x81, (byte)0x00,
            (byte)0xC0, (byte)0x05, (byte)0x0C, (byte)0x09, (byte)0x01, (byte)0xA1, (byte)0x01, (byte)0x85,
            (byte)0x03, (byte)0x1A, (byte)0x00, (byte)0x00, (byte)0x2A, (byte)0x9C, (byte)0x02, (byte)0x16,
            (byte)0x00, (byte)0x00, (byte)0x26, (byte)0x9C, (byte)0x02, (byte)0x75, (byte)0x10, (byte)0x95,
            (byte)0x01, (byte)0x81, (byte)0x00, (byte)0xC0
    };

    enum KeyMode { KEYBOARD, CONSUMER }

    private BluetoothAdapter adapter;
    private BluetoothHidDevice hidDevice;
    private BluetoothDevice connectedDevice;
    private BluetoothDevice pairedReader;
    private final ExecutorService sendExecutor = Executors.newSingleThreadExecutor();
    private KeyMode keyMode = KeyMode.KEYBOARD;
    private boolean started = false;

    boolean start(Context context) {
        if (started) {
            return true;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            status = "系统过低，不支持经典HID";
            return false;
        }
        adapter = ((android.bluetooth.BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE))
                .getAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            status = "蓝牙未开启";
            return false;
        }
        // Remember the paired reader from the bonded list so we can reconnect when idle.
        try {
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            if (bonded != null) {
                for (BluetoothDevice d : bonded) {
                    if (READER_ADDRESS.equalsIgnoreCase(d.getAddress())
                            || (d.getName() != null && d.getName().toLowerCase().contains("smart x"))) {
                        pairedReader = d;
                        Log.i(TAG, "paired reader found: " + d.getAddress() + " " + d.getName());
                        break;
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "scan bonded devices failed", t);
        }
        status = "正在获取 HID profile...";
        boolean ok = adapter.getProfileProxy(
                context.getApplicationContext(), serviceListener, BluetoothProfile.HID_DEVICE);
        Log.i(TAG, "getProfileProxy returned " + ok);
        if (!ok) {
            status = "获取 HID profile 失败";
            return false;
        }
        started = true;
        return true;
    }

    void setKeyMode(KeyMode mode) {
        if (mode != null) {
            keyMode = mode;
            Log.i(TAG, "key mode = " + keyMode);
        }
    }

    /**
     * Resolve the real HID host to send reports to. onAppStatusChanged()'s device
     * parameter is unreliable on this ROM (it reported the Huawei watch, which is
     * connected via the health app, not an HID host). We instead query the HID
     * profile's connected devices and prefer the known reader address.
     */
    private BluetoothDevice resolveTarget() {
        if (hidDevice == null) {
            return null;
        }
        try {
            List<BluetoothDevice> devices = hidDevice.getConnectedDevices();
            if (devices != null && !devices.isEmpty()) {
                Log.i(TAG, "HID connected devices: " + devices);
                for (BluetoothDevice d : devices) {
                    if (READER_ADDRESS.equalsIgnoreCase(d.getAddress())) {
                        return d;
                    }
                }
                // Not the known reader by address; try matching by cached name.
                for (BluetoothDevice d : devices) {
                    String name = d.getName();
                    if (name != null && name.toLowerCase().contains("smart x")) {
                        return d;
                    }
                }
                // Fallback: first connected HID device (single-host case).
                return devices.get(0);
            }
        } catch (Throwable t) {
            Log.w(TAG, "resolveTarget failed", t);
        }
        return connectedDevice;
    }

    boolean isConnected() {
        return hidDevice != null && resolveTarget() != null;
    }

    void pageNext() {
        final int code = keyMode == KeyMode.KEYBOARD ? KEY_PAGE_DOWN : CONSUMER_VOLUME_DOWN;
        sendExecutor.execute(new Runnable() {
            @Override public void run() { tap(code); }
        });
    }

    void pagePrevious() {
        final int code = keyMode == KeyMode.KEYBOARD ? KEY_PAGE_UP : CONSUMER_VOLUME_UP;
        sendExecutor.execute(new Runnable() {
            @Override public void run() { tap(code); }
        });
    }

    private void tap(int code) {
        BluetoothDevice target = resolveTarget();
        if (target == null && hidDevice != null && pairedReader != null) {
            // Reader drops the link after ~2 min idle to save power. Re-connect on demand.
            Log.i(TAG, "reader idle-disconnected, reconnecting " + pairedReader.getAddress());
            try {
                hidDevice.connect(pairedReader);
            } catch (Throwable t) {
                Log.w(TAG, "connect failed", t);
            }
            for (int i = 0; i < 12 && target == null; i++) {
                try {
                    Thread.sleep(150);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    break;
                }
                target = resolveTarget();
            }
        }
        if (hidDevice == null || target == null) {
            Log.w(TAG, "not connected, skip press (status=" + status + ")");
            status = "掌阅未连接（在掌阅里选 neo5，或靠近后重试）";
            return;
        }
        connectedDevice = target;
        status = "掌阅已连接 ✓ (" + target.getAddress() + ")";

        boolean ok;
        if (keyMode == KeyMode.KEYBOARD) {
            ok = hidDevice.sendReport(target, REPORT_ID_KEYBOARD,
                    new byte[] { 0, 0, (byte) code, 0, 0, 0, 0, 0 });
        } else {
            ok = hidDevice.sendReport(target, REPORT_ID_CONSUMER,
                    new byte[] { (byte) code, (byte) (code >> 8) });
        }
        Log.i(TAG, "sendReport press code=0x" + Integer.toHexString(code) + " ok=" + ok
                + " device=" + target.getAddress() + " name=" + target.getName());
        try {
            Thread.sleep(40);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        if (keyMode == KeyMode.KEYBOARD) {
            hidDevice.sendReport(target, REPORT_ID_KEYBOARD, new byte[8]);
        } else {
            hidDevice.sendReport(target, REPORT_ID_CONSUMER, new byte[2]);
        }
    }

    void stop() {
        if (hidDevice != null && adapter != null) {
            try {
                hidDevice.unregisterApp();
                adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hidDevice);
            } catch (Throwable t) {
                Log.w(TAG, "stop failed", t);
            }
        }
        hidDevice = null;
        connectedDevice = null;
        started = false;
        status = "已停止";
    }

    private final BluetoothProfile.ServiceListener serviceListener = new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (profile != BluetoothProfile.HID_DEVICE) {
                return;
            }
            hidDevice = (BluetoothHidDevice) proxy;
            Log.i(TAG, "HID profile connected");
            registerApp();
        }

        @Override
        public void onServiceDisconnected(int profile) {
            hidDevice = null;
            connectedDevice = null;
            Log.i(TAG, "HID profile disconnected");
        }
    };

    private void registerApp() {
        try {
            BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                    "PageTurner",
                    "Bluetooth page turner",
                    "WorkBuddy",
                    BluetoothHidDevice.SUBCLASS1_KEYBOARD,
                    HID_DESCRIPTOR);
            boolean ok = hidDevice.registerApp(
                    sdp, null, null, Executors.newSingleThreadExecutor(), hidCallback);
            Log.i(TAG, "registerApp returned " + ok);
            status = ok ? "已注册HID，等待掌阅连接" : "注册失败：HID通道被占用";
        } catch (Throwable t) {
            Log.e(TAG, "registerApp threw", t);
            status = "注册异常: " + t.getClass().getSimpleName();
        }
    }

    private final BluetoothHidDevice.Callback hidCallback = new BluetoothHidDevice.Callback() {
        @Override
        public void onAppStatusChanged(BluetoothDevice device, boolean registered) {
            Log.i(TAG, "onAppStatusChanged registered=" + registered + " device=" + device);
            if (registered) {
                // Don't trust device here: on this ROM it reported the Huawei watch
                // (health app), not the HID host. Resolve via getConnectedDevices().
                BluetoothDevice target = resolveTarget();
                connectedDevice = target;
                status = target != null
                        ? "掌阅已连接 ✓ 可直接翻页 (" + target.getAddress() + ")"
                        : "已注册HID，等待掌阅连接";
            } else {
                status = "HID注册已注销";
                connectedDevice = null;
            }
        }

        @Override
        public void onConnectionStateChanged(BluetoothDevice device, int state) {
            Log.i(TAG, "onConnectionStateChanged state=" + state + " device=" + device);
            if (state == BluetoothProfile.STATE_CONNECTED) {
                BluetoothDevice target = resolveTarget();
                connectedDevice = target;
                status = target != null
                        ? "掌阅已连接 ✓ 可直接翻页 (" + target.getAddress() + ")"
                        : "HID 已连接，正在识别设备...";
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                BluetoothDevice target = resolveTarget();
                connectedDevice = target;
                status = target != null
                        ? "掌阅已连接 ✓ 可直接翻页 (" + target.getAddress() + ")"
                        : "等待掌阅连接（在掌阅里选 neo5）";
            }
        }
    };
}
