package com.example.pageturner;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

/** Control panel: start/stop the bridge, switch HID key mode, verify media-key capture. */
public class MainActivity extends Activity {
    private static final String TAG = "PageTurnerMain";
    private static final int REQ_PERMISSIONS = 42;

    private TextView statusText;
    private TextView keyText;
    private TextView hidStatusText;
    private Button toggleButton;
    private Button modeButton;
    private boolean running = false;
    private boolean volumeMode = false;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable keyPoller = new Runnable() {
        @Override
        public void run() {
            updateKeyIndicator();
            hidStatusText.setText("经典蓝牙 HID：" + ClassicHidPageTurner.status);
            uiHandler.postDelayed(this, 500L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        statusText = findViewById(R.id.statusText);
        keyText = findViewById(R.id.lastKeyText);
        hidStatusText = findViewById(R.id.hidStatusText);
        toggleButton = findViewById(R.id.toggleButton);
        modeButton = findViewById(R.id.modeButton);

        toggleButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleBridge();
            }
        });

        modeButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                volumeMode = !volumeMode;
                if (running) {
                    Intent intent = new Intent(MainActivity.this, BridgeService.class);
                    intent.setAction(BridgeService.ACTION_SET_MODE);
                    intent.putExtra(BridgeService.EXTRA_KEY_MODE, volumeMode);
                    startService(intent);
                }
                updateModeLabel();
            }
        });

        // Permissions must be requested before any BluetoothAdapter state query:
        // on Android 12+ even isEnabled() throws SecurityException without BLUETOOTH_CONNECT.
        requestPermissionsIfNeeded();
        updateModeLabel();
        updateKeyIndicator();
        checkEnvironment();

        // Adb-triggerable autostart for headless verification:
        // am start -n .../.MainActivity --ez autostart true
        if (getIntent() != null && getIntent().getBooleanExtra("autostart", false) && !running) {
            toggleBridge();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        uiHandler.removeCallbacks(keyPoller);
        uiHandler.post(keyPoller);
    }

    @Override
    protected void onPause() {
        uiHandler.removeCallbacks(keyPoller);
        super.onPause();
    }

    private void updateKeyIndicator() {
        String label = BridgeService.lastKeyLabel;
        long at = BridgeService.lastKeyTime;
        if (at == 0L) {
            keyText.setText("最近媒体键：" + label + "\n（锁屏画 < / > 测试抢占是否生效）");
        } else {
            keyText.setText("最近媒体键：" + label);
        }
    }

    private void updateModeLabel() {
        modeButton.setText(volumeMode ? "按键模式：音量键（点我切换）" : "按键模式：翻页键（点我切换）");
        statusText.setText(buildStatus());
    }

    /** Safe Bluetooth state query: never call isEnabled() without BLUETOOTH_CONNECT on Android 12+. */
    private boolean isBluetoothOn() {
        if (!hasBtConnectPermission()) {
            return false;
        }
        try {
            BluetoothAdapter adapter = ((BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE)).getAdapter();
            return adapter != null && adapter.isEnabled();
        } catch (SecurityException e) {
            return false;
        }
    }

    private boolean hasBtConnectPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return true;
        }
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
    }

    private String buildStatus() {
        StringBuilder sb = new StringBuilder();
        sb.append("服务：").append(running ? "运行中" : "未启动").append("\n");
        if (!hasBtConnectPermission()) {
            sb.append("蓝牙：权限未授予\n");
        } else {
            sb.append("蓝牙：").append(isBluetoothOn() ? "已开启" : "未开启").append("\n");
        }
        sb.append("\n1. 启动服务（手机作为经典蓝牙键盘 neo5）\n");
        sb.append("2. 先停用陶海理遥控助手，释放 HID 通道\n");
        sb.append("3. 掌阅里连接手机 neo5（经典蓝牙）\n");
        sb.append("4. 锁屏后画 < / > 翻页");
        return sb.toString();
    }

    private void checkEnvironment() {
        if (hasBtConnectPermission() && !isBluetoothOn()) {
            Toast.makeText(this, "请先开启手机蓝牙", Toast.LENGTH_LONG).show();
        }
    }

    private void toggleBridge() {
        Intent intent = new Intent(this, BridgeService.class);
        if (running) {
            intent.setAction(BridgeService.ACTION_STOP);
            stopService(intent);
            running = false;
        } else {
            intent.setAction(BridgeService.ACTION_START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
            running = true;
        }
        statusText.setText(buildStatus());
        toggleButton.setText(running ? "停止桥接服务" : "启动桥接服务");
    }

    private void requestPermissionsIfNeeded() {
        String[] needed;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed = new String[]{
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.POST_NOTIFICATIONS
            };
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            needed = new String[]{
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_SCAN
            };
        } else {
            needed = new String[]{};
        }
        if (needed.length == 0) {
            return;
        }
        boolean allGranted = true;
        for (String p : needed) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                allGranted = false;
                break;
            }
        }
        if (!allGranted) {
            requestPermissions(needed, REQ_PERMISSIONS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_PERMISSIONS) {
            return;
        }
        boolean allGranted = grantResults.length > 0;
        for (int result : grantResults) {
            if (result != PackageManager.PERMISSION_GRANTED) {
                allGranted = false;
                break;
            }
        }
        if (!allGranted) {
            Toast.makeText(this, "需要蓝牙和通知权限才能工作", Toast.LENGTH_LONG).show();
            running = false;
            toggleButton.setText("启动桥接服务");
        }
        statusText.setText(buildStatus());
        Log.i(TAG, "permissions result received, allGranted=" + allGranted);
    }
}
