package com.example.pageturner;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.view.KeyEvent;

/**
 * Manifest-declared ACTION_MEDIA_BUTTON receiver.
 *
 * MediaKeyPreempt registers this receiver as the system media-button receiver.
 * No fake MediaSession is used, so the media center never shows a "now playing"
 * card. Every captured key funnels into BridgeService, which de-duplicates it.
 */
public final class PageKeyReceiver extends BroadcastReceiver {
    private static final String TAG = "PageKeyReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        KeyEvent key = MediaKeys.extract(intent);
        if (key == null || key.getAction() != KeyEvent.ACTION_DOWN) {
            return;
        }
        if (MediaKeys.pageDirection(key.getKeyCode()) == 0) {
            return;
        }
        Intent serviceIntent = new Intent(context, BridgeService.class);
        serviceIntent.setAction(BridgeService.ACTION_MEDIA_KEY);
        serviceIntent.putExtra(BridgeService.EXTRA_KEY_CODE, key.getKeyCode());
        try {
            context.startService(serviceIntent);
            Log.d(TAG, "media key forwarded to service: " + key.getKeyCode());
        } catch (IllegalStateException e) {
            // Android blocks startService from background on O+, but this path
            // only matters while our foreground service is already running.
            Log.w(TAG, "cannot start service from receiver", e);
        }
    }
}
