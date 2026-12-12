import { Builder, Message, P2pClient } from '../wearenginesdk/wearengine';
import { PHONE_APP_PACKAGE_NAME, PHONE_APP_FINGERPRINT } from '../../constants.js';

// Uses the exact API from Huawei's official sportwatch-wear-engine sample:
//   var p2pClient = new P2pClient();
//   p2pClient.setPeerPkgName(...); p2pClient.setPeerFingerPrint(...);
//   var builder = new Builder(); builder.setPayload(arrayBuffer);
//   var msg = new Message(); msg.builder = builder;
//   p2pClient.send(msg, {onSuccess, onFailure, onSendResult});
// Everything stays ES5 for the JerryScript ~48 KB heap on Lite Wearable.

var p2pClient = new P2pClient();
var ready = false;
var touchX = -1;
var lastSentAt = 0;
var SEND_COOLDOWN_MS = 350;
var SWIPE_MIN_DISTANCE = 45;

function log(msg) {
    console.info('[PageTurner] ' + msg);
}

function start(that) {
    if (ready) {
        return;
    }
    try {
        p2pClient.setPeerPkgName(PHONE_APP_PACKAGE_NAME);
        if (PHONE_APP_FINGERPRINT.indexOf('REPLACE_') !== 0) {
            p2pClient.setPeerFingerPrint(PHONE_APP_FINGERPRINT);
        }
        ready = true;
        that.status = '已就绪 · 滑动翻页';
        log('ready');
    } catch (e) {
        that.status = '通讯模块不可用';
        log('setup exception: ' + e);
    }
}

function vibrate() {
    try {
        var vibrator = requireModule('@system.vibrator');
        vibrator.vibrate({ mode: 'short' });
    } catch (e) {
        // vibration is optional
    }
}

// Encode an ASCII string into the ArrayBuffer shape Huawei's setBufferPlayload expects.
// Payload is kept ASCII-only on purpose: {"t":"page","dir":"next"} / "prev".
function toBuffer(str) {
    var len = str.length;
    var buf = new ArrayBuffer(len * 2);
    var view = new Uint16Array(buf);
    for (var i = 0; i < len; i++) {
        view[i] = str.charCodeAt(i);
    }
    return buf;
}

function deliver(dir, that) {
    var now = Date.now();
    if (now - lastSentAt < SEND_COOLDOWN_MS) {
        return;
    }
    lastSentAt = now;

    if (!ready) {
        that.status = '未连接手机，请稍候';
        return;
    }

    try {
        var payload = '{"t":"page","dir":"' + dir + '"}';
        var builder = new Builder();
        builder.setDescription('page turn');
        builder.setPayload(toBuffer(payload));
        var message = new Message();
        message.builder = builder;

        p2pClient.send(message, {
            onSuccess: function () {
                that.sentText = dir === 'next' ? '下一页 ✓' : '上一页 ✓';
                vibrate();
            },
            onFailure: function () {
                that.status = '发送失败，请检查手机App';
            },
            onSendResult: function (resultCode) {
                log('send result: ' + (resultCode && resultCode.data));
            }
        });
    } catch (e) {
        that.status = '发送异常';
        log('deliver exception: ' + e);
    }
}

export default {
    data: {
        status: '正在连接手机…',
        sentText: ''
    },

    onInit() {
        try {
            var brightness = requireModule('@system.brightness');
            brightness.setKeepScreenOn({ keepScreenOn: true });
        } catch (e) {
            // keep-screen-on is optional
        }
    },

    onShow() {
        start(this);
    },

    onNext() {
        deliver('next', this);
    },

    onPrev() {
        deliver('prev', this);
    },

    // Swipe left -> next page, swipe right -> previous page.
    onSwipe(e) {
        if (!e || !e.direction) {
            return;
        }
        if (e.direction === 'left') {
            this.onNext();
        } else if (e.direction === 'right') {
            this.onPrev();
        }
    },

    // Touch fallback for firmwares that do not emit onswipe.
    onTouchStart(e) {
        try {
            var touches = e.touches || [];
            if (touches.length > 0) {
                touchX = touches[0].clientX;
            }
        } catch (err) {
            touchX = -1;
        }
    },

    onTouchEnd(e) {
        if (touchX < 0) {
            return;
        }
        try {
            var touches = e.touches || [];
            var endX = touches.length > 0 ? touches[0].clientX : touchX;
            var delta = endX - touchX;
            touchX = -1;
            if (delta <= -SWIPE_MIN_DISTANCE) {
                this.onNext();
            } else if (delta >= SWIPE_MIN_DISTANCE) {
                this.onPrev();
            }
        } catch (err) {
            touchX = -1;
        }
    }
};
