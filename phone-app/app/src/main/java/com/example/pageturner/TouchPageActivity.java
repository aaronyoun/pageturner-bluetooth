package com.example.pageturner;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.PowerManager;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

/**
 * v2.0 — full-screen OLED-friendly touch page turner.
 *
 * The ENTIRE screen is one touch surface. Only two large arrows are drawn:
 *   - Tap the left half  -> previous page
 *   - Tap the right half -> next page
 *   - Swipe right -> previous page; swipe left -> next page
 * Both work identically in portrait and landscape. This reuses the exact same
 * classic-Bluetooth-HID pipeline as the v1.0 screen-off gesture mode.
 *
 * OLED friendly:
 *   - Pure #000000 background, dim-gray arrows, no ripple highlight.
 *   - Immersive full screen (no status/nav bar).
 *   - Screen held on by a WakeLock for a configurable time (or indefinitely),
 *     no WRITE_SETTINGS permission needed.
 */
public class TouchPageActivity extends Activity {
    private static final String TAG = "TouchPage";

    public static final String EXTRA_TIMEOUT_MINUTES = "timeout_minutes";
    /** 0 = keep screen on indefinitely while this screen is open. */
    private static final int KEEP_ON = 0;
    /** Minimum horizontal swipe distance (dp) to count as a swipe. */
    private static final float SWIPE_MIN_DP = 40f;

    private int timeoutMinutes = 5;
    private PowerManager.WakeLock wakeLock;
    private final Handler handler = new Handler();
    private View decorView;

    private float swipeMinPx;
    private float downX;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        timeoutMinutes = getIntent() != null
                ? getIntent().getIntExtra(EXTRA_TIMEOUT_MINUTES, 5)
                : 5;
        swipeMinPx = SWIPE_MIN_DP * getResources().getDisplayMetrics().density;

        setContentView(R.layout.activity_touch_page);

        decorView = getWindow().getDecorView();
        enterImmersive();

        // Whole screen is one touch surface: tap left/right half, or swipe.
        // Left half = previous page, right half = next page (decided by where the
        // finger went DOWN). Swipe left -> next, swipe right -> previous.
        // Only the two arrows are drawn; leave via the system Back key.
        findViewById(R.id.touchRoot).setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getX();
                        return true;
                    case MotionEvent.ACTION_UP:
                        float dx = event.getX() - downX;
                        if (Math.abs(dx) >= swipeMinPx) {
                            turnPage(dx < 0); // swipe left -> next, right -> prev
                        } else {
                            turnPage(downX >= v.getWidth() / 2f); // tap: DOWN side
                        }
                        return true;
                    default:
                        return true;
                }
            }
        });

        ((ArrowView) findViewById(R.id.leftArrow)).setLeft(true);
        ((ArrowView) findViewById(R.id.rightArrow)).setLeft(false);

        acquireWakeLock();
        Log.i(TAG, "touch page mode started, timeoutMinutes=" + timeoutMinutes);
    }

    /** Send a page turn through the same pipeline the screen-off gesture uses. */
    private void turnPage(boolean next) {
        Intent intent = new Intent(this, BridgeService.class);
        intent.setAction(BridgeService.ACTION_MEDIA_KEY);
        intent.putExtra(BridgeService.EXTRA_KEY_CODE, next
                ? KeyEvent.KEYCODE_MEDIA_NEXT : KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        try {
            startService(intent);
            Log.i(TAG, "page turn: " + (next ? "NEXT" : "PREV"));
        } catch (IllegalStateException e) {
            Log.w(TAG, "cannot deliver page turn", e);
            Toast.makeText(this, "翻页服务未启动，请回主界面点「启动桥接服务」",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void enterImmersive() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            decorView.setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
    }

    /**
     * Keep the screen on. For a fixed timeout we additionally schedule a release;
     * the screen then falls back to the system timeout. KEEP_ON holds until exit.
     */
    private void acquireWakeLock() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm == null) {
            return;
        }
        wakeLock = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "PageTurner:TouchRead");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire();

        if (timeoutMinutes != KEEP_ON) {
            long ms = timeoutMinutes * 60L * 1000L;
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    releaseWakeLock();
                    Log.i(TAG, "screen wake lock released after " + timeoutMinutes + " min");
                }
            }, ms);
            Log.i(TAG, "screen will stay bright for " + timeoutMinutes + " min");
        } else {
            Log.i(TAG, "screen kept on indefinitely (until exit)");
        }
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        releaseWakeLock();
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            enterImmersive();
        }
    }
}
