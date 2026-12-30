# Building the BATSHIELD Android APK

This project compiles cleanly to a universal APK (pure Kotlin/Java bytecode, no native `.so` restrictions), compatible with **Realme C53 (`arm64-v8a`)** and all Android 7.0+ (`minSdk 24`) devices.

## 1. Debug APK (Quick Install on Realme C53)

From the project root:

```bash
./gradlew assembleDebug
```

Output path:
```
app/build/outputs/apk/debug/app-debug.apk
```

Copy `app-debug.apk` to your Realme C53 (via USB, Nearby Share, or Google Drive), tap it, and allow "Install unknown apps" for your file manager/browser.

## 2. Signed Release APK

1. Generate an upload keystore (once):
   ```bash
   keytool -genkeypair -v -keystore my-upload-key.jks -alias upload \
     -keyalg RSA -keysize 2048 -validity 10000
   ```
2. Export signing environment variables and build:
   ```bash
   export KEYSTORE_PATH="$PWD/my-upload-key.jks"
   export STORE_PASSWORD="your-store-password"
   export KEY_PASSWORD="your-key-password"
   ./gradlew assembleRelease
   ```

Output path:
```
app/build/outputs/apk/release/app-release.apk
```

## 3. Connecting Hardware on Realme C53

- **USB-C OTG Serial (115200 baud):** Enable *OTG Connection* in Realme UI Settings → *Additional settings* → *OTG connection*. Plug in your ESP32/Arduino via a USB-C OTG adapter, tap **Link** → **Refresh Devices** → **Connect USB-C**, and accept the Android USB permission prompt.
- **Wi-Fi TCP (`192.168.4.1:23`):** Connect the phone to the ESP32 AP Wi-Fi network, tap **Link** → **Connect Wi-Fi**.
- **Visitor Demo:** Tap **Demo** on the top bar anytime to stream simulated 1 Hz telemetry with periodic fault injections.
