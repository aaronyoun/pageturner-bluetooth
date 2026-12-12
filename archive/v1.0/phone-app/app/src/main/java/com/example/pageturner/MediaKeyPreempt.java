package com.example.pageturner;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.PowerManager;
import android.util.Log;
import android.view.KeyEvent;

/**
 * Captures the realme screen-off gesture media keys.
 *
 * Root cause of the "no response" bug:
 *   Android 8+ dispatches KEYCODE_MEDIA_NEXT/PREVIOUS only to the *last app that
 *   played audio locally* with an active MediaSession. A clean session in
 *   STATE_NONE is ignored and the key is simply dropped — which is why neither
 *   HID mode ever fired. (Earlier adb "verification" injected the broadcast
 *   directly, bypassing the system dispatcher, so it was a false positive.)
 *
 * The fix, without showing a permanent "now playing" card:
 *   - SCREEN OFF: hold a silent AudioTrack (real local audio) and set the session
 *     to STATE_PLAYING. The system now routes gesture keys to us. No card is
 *     visible because the screen is dark.
 *   - SCREEN ON: stop the silent track, reset the session to STATE_NONE/inactive.
 *     The media center stays completely clean while the user can see the phone.
 *
 * No metadata, no audio focus (never ducks real music), no MediaStyle notification.
 * Both the session callback and the legacy receiver funnel into the same listener;
 * BridgeService de-duplicates within 350 ms.
 */
final class MediaKeyPreempt {
    interface Listener {
        /** direction: 1 = next, -1 = previous. */
        void onPageKey(int direction, int keyCode);
    }

    private static final String TAG = "MediaKeyPreempt";

    private final Context app;
    private final AudioManager audioManager;
    private final ComponentName receiverComponent;
    private final Listener listener;

    private MediaSession mediaSession;
    private AudioTrack silenceTrack;
    private boolean active;
    private boolean screenOff;
    private boolean screenRegistered;

    MediaKeyPreempt(Context context, Listener listener) {
        this.listener = listener;
        this.app = context.getApplicationContext();
        this.audioManager = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        this.receiverComponent = new ComponentName(app, PageKeyReceiver.class);
    }

    void activate() {
        if (active) {
            return;
        }

        // Path A: legacy broadcast receiver (OEM fallback).
        try {
            if (audioManager != null) {
                audioManager.registerMediaButtonEventReceiver(receiverComponent);
                Log.i(TAG, "legacy media button receiver registered");
            }
        } catch (Throwable t) {
            Log.w(TAG, "registerMediaButtonEventReceiver failed", t);
        }

        // The session starts IDLE/clean; it only goes PLAYING while the screen is
        // off (see enableCapture).
        try {
            MediaSession session = new MediaSession(app, "息屏翻页");
            session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS);

            Intent buttonIntent = new Intent(Intent.ACTION_MEDIA_BUTTON);
            buttonIntent.setComponent(receiverComponent);
            PendingIntent buttonPi = PendingIntent.getBroadcast(
                    app, 0, buttonIntent,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            session.setMediaButtonReceiver(buttonPi);

            session.setCallback(new MediaSession.Callback() {
                @Override
                public boolean onMediaButtonEvent(Intent mediaButtonIntent) {
                    KeyEvent key = MediaKeys.extract(mediaButtonIntent);
                    if (key == null || key.getAction() != KeyEvent.ACTION_DOWN) {
                        return false;
                    }
                    int direction = MediaKeys.pageDirection(key.getKeyCode());
                    if (direction == 0) {
                        return false;
                    }
                    Log.i(TAG, "onMediaButtonEvent got media key: " + key.getKeyCode());
                    listener.onPageKey(direction, key.getKeyCode());
                    return true; // consume so a music app doesn't also skip
                }
            });

            session.setPlaybackState(new PlaybackState.Builder()
                    .setState(PlaybackState.STATE_NONE, 0, 0f)
                    .build());
            session.setActive(false);
            mediaSession = session;
            Log.i(TAG, "MediaSession created (idle, no metadata, no audio focus)");
        } catch (Throwable t) {
            Log.w(TAG, "MediaSession setup failed", t);
        }

        // Watch screen state so capture is enabled only while the screen is dark.
        try {
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            app.registerReceiver(screenReceiver, filter);
            screenRegistered = true;
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            screenOff = pm != null && !pm.isInteractive();
            Log.i(TAG, "screen receiver registered, initial screenOff=" + screenOff);
        } catch (Throwable t) {
            Log.w(TAG, "screen receiver failed", t);
        }

        if (screenOff) {
            enableCapture();
        }
        active = true;
    }

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                screenOff = true;
                enableCapture();
            } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                screenOff = false;
                disableCapture();
            }
        }
    };

    /** Screen off: hold silent local audio + PLAYING so the system routes keys here. */
    private void enableCapture() {
        startSilence();
        if (mediaSession != null) {
            try {
                mediaSession.setPlaybackState(new PlaybackState.Builder()
                        .setState(PlaybackState.STATE_PLAYING, 0, 1.0f)
                        .build());
                mediaSession.setActive(true);
                Log.i(TAG, "capture ENABLED (screen off, silent PLAYING)");
            } catch (Throwable t) {
                Log.w(TAG, "enable session failed", t);
            }
        }
    }

    /** Screen on: stop silent audio and go idle so the media center stays clean. */
    private void disableCapture() {
        stopSilence();
        if (mediaSession != null) {
            try {
                mediaSession.setPlaybackState(new PlaybackState.Builder()
                        .setState(PlaybackState.STATE_NONE, 0, 0f)
                        .build());
                mediaSession.setActive(false);
                Log.i(TAG, "capture DISABLED (screen on, idle)");
            } catch (Throwable t) {
                Log.w(TAG, "disable session failed", t);
            }
        }
    }

    private void startSilence() {
        if (silenceTrack != null) {
            return;
        }
        try {
            int rate = 8000;
            int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) {
                min = 1024;
            }
            byte[] silence = new byte[min]; // all zeros = silence
            AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, rate,
                    AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    silence.length, AudioTrack.MODE_STATIC);
            track.write(silence, 0, silence.length);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                track.setLoopPoints(0, silence.length / 2, -1);
            }
            track.play();
            silenceTrack = track;
            Log.i(TAG, "silent AudioTrack started, state=" + track.getState());
        } catch (Throwable t) {
            Log.w(TAG, "startSilence failed", t);
        }
    }

    private void stopSilence() {
        if (silenceTrack != null) {
            try {
                silenceTrack.stop();
                silenceTrack.release();
            } catch (Throwable t) {
                Log.w(TAG, "stopSilence failed", t);
            }
            silenceTrack = null;
            Log.i(TAG, "silent AudioTrack stopped");
        }
    }

    void deactivate() {
        if (!active) {
            return;
        }
        stopSilence();
        if (mediaSession != null) {
            try {
                mediaSession.setActive(false);
                mediaSession.release();
            } catch (Throwable t) {
                Log.w(TAG, "session release failed", t);
            }
            mediaSession = null;
        }
        if (screenRegistered) {
            try {
                app.unregisterReceiver(screenReceiver);
            } catch (Throwable t) {
                Log.w(TAG, "unregister screen receiver failed", t);
            }
            screenRegistered = false;
        }
        try {
            if (audioManager != null) {
                audioManager.unregisterMediaButtonEventReceiver(receiverComponent);
            }
        } catch (Throwable t) {
            Log.w(TAG, "unregisterMediaButtonEventReceiver failed", t);
        }
        active = false;
    }

    void release() {
        deactivate();
    }
}
