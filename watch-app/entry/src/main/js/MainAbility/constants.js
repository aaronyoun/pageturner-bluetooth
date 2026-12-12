// ---------------------------------------------------------------------------
// IMPORTANT: fill these two values before building the watch app.
// See docs/DEPLOY.md for how to obtain them.
// ---------------------------------------------------------------------------

// The applicationId (package name) of the Android phone app you build in this repo.
export const PHONE_APP_PACKAGE_NAME = 'com.example.pageturner';

// The SHA-256 signing certificate fingerprint of the Android phone app,
// UPPERCASE, no colons. Huawei Wear Engine uses this to authenticate the peer.
// Get it with: keytool -list -v -keystore <your.jks> -alias <alias>
export const PHONE_APP_FINGERPRINT = 'REPLACE_WITH_PHONE_CERT_SHA256';

export default {
    PHONE_APP_PACKAGE_NAME,
    PHONE_APP_FINGERPRINT
};
