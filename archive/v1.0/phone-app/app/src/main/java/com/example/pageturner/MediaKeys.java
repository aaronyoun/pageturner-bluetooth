package com.example.pageturner;

import android.content.Intent;
import android.os.Build;
import android.view.KeyEvent;

/** Shared helpers for extracting and classifying Android media-button events. */
final class MediaKeys {

    /** 1 = next page, -1 = previous page, 0 = not a page key. */
    static int pageDirection(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) {
            return 1;
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
            return -1;
        }
        return 0;
    }

    /** API-33-safe extraction of the KeyEvent carried by ACTION_MEDIA_BUTTON. */
    static KeyEvent extract(Intent intent) {
        if (intent == null) {
            return null;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.class);
        }
        return legacyExtract(intent);
    }

    @SuppressWarnings("deprecation")
    private static KeyEvent legacyExtract(Intent intent) {
        return intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
    }

    private MediaKeys() {
    }
}
