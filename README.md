# Vidlark
A small, simple YouTube client for Android 6+, built with NewPipeExtractor. Unofficial and not affiliated with YouTube or NewPipe.

Features: search, player (up to 720p), local subscriptions, history, watch later.

## Release
Push to `main`. GitHub Actions builds `Vidlark.apk` and publishes it under Releases.

## Signing (do this before sharing)
Without your own key, each build has a different debug signature, so updating means uninstalling first.

    keytool -genkeypair -keystore vidlark.jks -alias vidlark -keyalg RSA -keysize 4096 -validity 10000
    base64 -w0 vidlark.jks

Add repository secrets `KEYSTORE_BASE64` (that output) and `KEYSTORE_PASSWORD`. Back up the key and never commit it.

## License
GPL-3.0 (see LICENSE).
