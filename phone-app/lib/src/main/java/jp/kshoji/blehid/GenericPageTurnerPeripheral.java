package jp.kshoji.blehid;

import android.bluetooth.le.AdvertiseData;
import android.content.Context;

import androidx.annotation.NonNull;

/**
 * Generic BLE HID page turner for e-ink readers (iReader / BOOX / Kobo / etc.).
 *
 * Two key modes in one Report Map, selectable at runtime with {@link #setKeyMode(KeyMode)}:
 *  - KEYBOARD: standard HID keyboard Page Up / Page Down (0x4B / 0x4E)
 *  - CONSUMER: Consumer Control Volume Up / Volume Down (0xE9 / 0xEA),
 *    used by readers that map volume keys to page turning
 *
 * No vendor-specific manufacturer data: e-ink readers discover it as a plain BLE HID keyboard.
 */
public final class GenericPageTurnerPeripheral extends HidPeripheral {

    public enum KeyMode {
        KEYBOARD,
        CONSUMER
    }

    /**
     * Report ID 1: 8-byte boot keyboard report + 2-byte consumer report.
     * Keeping a single Report ID avoids host re-enumeration when switching modes.
     */
    private static final byte[] REPORT_MAP = {
            USAGE_PAGE(1),      0x01,       // Generic Desktop Controls
            USAGE(1),           0x06,       // Keyboard
            COLLECTION(1),      0x01,       // Application
            REPORT_ID(1),       0x01,

            USAGE_PAGE(1),      0x07,       // Keyboard/Keypad
            USAGE_MINIMUM(1), (byte) 0xE0,
            USAGE_MAXIMUM(1), (byte) 0xE7,
            LOGICAL_MINIMUM(1), 0x00,
            LOGICAL_MAXIMUM(1), 0x01,
            REPORT_SIZE(1),     0x01,
            REPORT_COUNT(1),    0x08,
            INPUT(1),           0x02,       // 1 byte modifier
            REPORT_COUNT(1),    0x01,
            REPORT_SIZE(1),     0x08,
            INPUT(1),           0x01,       // 1 byte reserved
            REPORT_COUNT(1),    0x06,
            REPORT_SIZE(1),     0x08,
            LOGICAL_MINIMUM(1), 0x00,
            LOGICAL_MAXIMUM(1), 0x65,
            USAGE_PAGE(1),      0x07,
            USAGE_MINIMUM(1),   0x00,
            USAGE_MAXIMUM(1),   0x65,
            INPUT(1),           0x00,       // 6 key codes

            USAGE_PAGE(1),      0x0C,       // Consumer Control
            LOGICAL_MINIMUM(1), 0x00,
            LOGICAL_MAXIMUM(2), (byte) 0xFF, 0x03,
            REPORT_SIZE(1),     0x10,
            REPORT_COUNT(1),    0x01,
            USAGE_MINIMUM(1),   0x00,
            USAGE_MAXIMUM(2), (byte) 0xFF, 0x03,
            INPUT(1),           0x00,       // 2 byte consumer usage
            END_COLLECTION(0),
    };

    // HID Keyboard/Keypad usages
    private static final int KEY_PAGE_UP = 0x4B;
    private static final int KEY_PAGE_DOWN = 0x4E;

    // HID Consumer usages
    private static final int CONSUMER_VOLUME_UP = 0xE9;
    private static final int CONSUMER_VOLUME_DOWN = 0xEA;

    private volatile KeyMode keyMode = KeyMode.KEYBOARD;
    private volatile int keyCode;
    private volatile int consumer;

    public GenericPageTurnerPeripheral(final Context context) throws UnsupportedOperationException {
        super(context.getApplicationContext(), true, false, false, 20);
    }

    @Override
    protected byte[] getReportMap() {
        return REPORT_MAP;
    }

    @Override
    protected int getReportId() {
        return 1;
    }

    @Override
    protected byte[] getPnpId() {
        // Bluetooth SIG VID 0x004C would look like an Apple device; use a generic computer VID instead.
        // VID source 0x0002 = USB Implementer's Forum, VID 0x1D6B = Linux Foundation.
        return new byte[]{0x02, 0x6B, 0x1D, 0x01, 0x00, 0x01, 0x00};
    }

    @Override
    protected String getFirmwareRevision() {
        return "PageTurner 1.0";
    }

    @Override
    protected void addAdvertiseData(@NonNull final AdvertiseData.Builder advertiseData) {
        // No manufacturer data on purpose: readers pair with any standard HID keyboard.
    }

    public void setKeyMode(final KeyMode mode) {
        if (mode != null) {
            keyMode = mode;
        }
    }

    public KeyMode getKeyMode() {
        return keyMode;
    }

    /** Next page. */
    public void pageNext() {
        tap(keyMode == KeyMode.KEYBOARD ? KEY_PAGE_DOWN : CONSUMER_VOLUME_DOWN);
    }

    /** Previous page. */
    public void pagePrevious() {
        tap(keyMode == KeyMode.KEYBOARD ? KEY_PAGE_UP : CONSUMER_VOLUME_UP);
    }

    private void tap(final int code) {
        press(code);
        // 20 ms gap matches the library's dataSendingRate; a short press is enough for readers.
        try {
            Thread.sleep(40);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        release();
    }

    private void press(final int code) {
        if (keyMode == KeyMode.KEYBOARD) {
            keyCode = code;
            consumer = 0;
        } else {
            keyCode = 0;
            consumer = code;
        }
        sendReport();
    }

    private void release() {
        keyCode = 0;
        consumer = 0;
        sendReport();
    }

    private void sendReport() {
        addInputReport(new byte[]{
                0, 0,
                (byte) keyCode, 0, 0, 0, 0, 0,
                (byte) consumer, (byte) (consumer >> 8)
        });
    }

    @Override
    protected void onOutputReport(final byte[] outputReport) {
        // No output reports used.
    }
}
