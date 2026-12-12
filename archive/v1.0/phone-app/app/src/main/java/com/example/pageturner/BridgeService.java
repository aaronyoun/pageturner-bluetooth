package com.example.pageturner;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.Nullable;

/**
 * Foreground service: realme screen-off gesture -> media key -> classic Bluetooth HID page turn.
 *
 * Flow: draw < or > with screen off (single finger) -> system injects MEDIA_PREVIOUS / MEDIA_NEXT
 *       -> MediaKeyPreempt (media button receiver, NO fake MediaSession)
 *       -> PageKeyReceiver -> this service -> ClassicHidPageTurner -> iReader Smart X.
 *
 * The iReader Smart X only accepts classic Bluetooth HID keyboards (seen as "neo5"),
 * not BLE HID peripherals, so the HID Transport is BR/EDR (BluetoothHidDevice).
 * No Huawei account, no watch app, no Wear Engine involved.
 */
public class BridgeService extends Service {
    private static final String TAG = "PageTurnerBridge";
    private static final String CHANNEL_ID = "pageturner_bridge";
    private static final int NOTIFICATION_ID = 1001;

    public static final String ACTION_START = "com.example.pageturner.START";
    public static final String ACTION_STOP = "com.example.pageturner.STOP";
    public static final String ACTION_SET_MODE = "com.example.pageturner.SET_MODE";
    public static final String ACTION_MEDIA_KEY = "com.example.pageturner.MEDIA_KEY";
    public static final String EXTRA_KEY_MODE = "key_mode";
    public static final String EXTRA_KEY_CODE = "key_code";

    /** Debug state polled by MainActivity so the user can verify key capture on-device. */
    static volatile String lastKeyLabel = "尚未收到";
    static volatile long lastKeyTime = 0L;

    /** Set through ACTION_SET_MODE: PageUp/Down for most readers, volume keys as fallback. */
    private boolean consumerVolumeMode = false;

    private ClassicHidPageTurner pageTurner;
    private MediaKeyPreempt mediaKeys;

    // Some ROMs deliver the same key to both the session callback and the receiver.
    private long lastKeyAt = 0L;
    private int lastKeyCode = 0;

    @Override
    public void onCreate() {
        super.onCreate();
        startAsForeground();
        Log.i(TAG, "service created");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            // 系统在服务被杀后重启（START_STICKY），此时必须重新拉起两半链路
            initHid();
            initMediaKeys();
            return START_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_SET_MODE.equals(action) && intent.hasExtra(EXTRA_KEY_MODE)) {
            consumerVolumeMode = intent.getBooleanExtra(EXTRA_KEY_MODE, false);
            applyKeyMode();
            return START_STICKY;
        }
        if (ACTION_MEDIA_KEY.equals(action)) {
            onPageKey(MediaKeys.pageDirection(intent.getIntExtra(EXTRA_KEY_CODE, 0)),
                    intent.getIntExtra(EXTRA_KEY_CODE, 0));
            return START_STICKY;
        }
        // ACTION_START or a restarted sticky service: bring up both halves.
        initHid();
        initMediaKeys();
        return START_STICKY;
    }

    private void applyKeyMode() {
        if (pageTurner != null) {
            pageTurner.setKeyMode(consumerVolumeMode
                    ? ClassicHidPageTurner.KeyMode.CONSUMER
                    : ClassicHidPageTurner.KeyMode.KEYBOARD);
            Log.i(TAG, "key mode = " + (consumerVolumeMode ? "CONSUMER volume" : "KEYBOARD PageUp/Down"));
        }
    }

    private void initHid() {
        if (pageTurner != null) {
            return;
        }
        // Android 12+ throws SecurityException on Bluetooth calls without BLUETOOTH_CONNECT.
        if (!hasBluetoothPermissions()) {
            Log.e(TAG, "Bluetooth permission (CONNECT) not granted");
            return;
        }
        try {
            pageTurner = new ClassicHidPageTurner();
            applyKeyMode();
            pageTurner.start(this);
            Log.i(TAG, "classic HID page turner started");
        } catch (SecurityException e) {
            Log.e(TAG, "cannot start classic HID", e);
            pageTurner = null;
        }
    }

    private boolean hasBluetoothPermissions() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return true;
        }
        return checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private void initMediaKeys() {
        if (mediaKeys != null) {
            return;
        }
        mediaKeys = new MediaKeyPreempt(this, new MediaKeyPreempt.Listener() {
            @Override
            public void onPageKey(int direction, int keyCode) {
                // 必须显式指向外部类，否则同名方法会无限递归
                BridgeService.this.onPageKey(direction, keyCode);
            }
        });
        mediaKeys.activate();
    }

    /**
     * Single entry point for both delivery paths (session callback + receiver).
     * De-duplicates a key delivered twice within 350 ms by the same ROM.
     */
    private void onPageKey(int direction, int keyCode) {
        if (direction == 0) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (keyCode == lastKeyCode && now - lastKeyAt < 350L) {
            Log.d(TAG, "duplicate key ignored: " + keyCode);
            return;
        }
        lastKeyAt = now;
        lastKeyCode = keyCode;
        lastKeyLabel = (direction > 0 ? "MEDIA_NEXT → 下一页" : "MEDIA_PREV → 上一页");
        lastKeyTime = now;
        Log.i(TAG, "page command: " + lastKeyLabel);

        if (pageTurner == null) {
            initHid();
            if (pageTurner == null) {
                Log.w(TAG, "HID not ready, dropping page command");
                return;
            }
        }
        if (direction > 0) {
            pageTurner.pageNext();
        } else {
            pageTurner.pagePrevious();
        }
    }

    private void startAsForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "翻页桥接服务", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.createNotificationChannel(channel);
            }
        }
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, openIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification notification = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("息屏翻页运行中")
                .setContentText("锁屏画 < / > 翻页 · 需在掌阅连接 neo5")
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        startForeground(NOTIFICATION_ID, notification);
    }

    @Override
    public void onDestroy() {
        if (mediaKeys != null) {
            mediaKeys.release();
            mediaKeys = null;
        }
        if (pageTurner != null) {
            pageTurner.stop();
            pageTurner = null;
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
