
# NSYNC — Android TV Remote

NSYNC is an Android remote-control app built with Capacitor, JavaScript, and native Kotlin.

The current implementation targets compatible Android TV and Google TV devices using the Android TV Remote Protocol.

## Features

- Premium remote-control interface
- Android TV / Google TV discovery
- Manual TV IP address connection
- Secure TV pairing with PIN
- Paired TV certificate storage
- Secure remote connection
- D-pad and OK controls
- Home and Back buttons
- Volume and media controls
- Power command
- App-launch requests for YouTube, Netflix, Hotstar, and VLC

**Important:** These features are implemented in the project code but still require real-TV testing. App-launch requests do not guarantee that an app opens.

## Requirements

- Android phone
- Compatible Android TV or Google TV
- Phone and TV on the same Wi-Fi network
- TV must support Android TV Remote Protocol
- TV pairing approval

## How to Connect

1. Connect the phone and TV to the same Wi-Fi.
2. Open NSYNC.
3. Scan for compatible TVs.
4. If the TV is not found, enter its IP address manually.
5. Start pairing.
6. Approve the pairing request on the TV.
7. Enter the PIN displayed by the TV.
8. Connect to the TV and use the remote.

## Android Build

Run these commands from the repository root:

```bash
npm install
npm run build
npx cap sync android
```

Build the APK:

```bash
cd android
./gradlew assembleDebug
```

APK output:

```text
android/app/build/outputs/apk/debug/app-debug.apk
```

## GitHub Actions APK

1. Open the Actions tab.
2. Select the latest successful Android workflow.
3. Find the Artifacts section.
4. Download NSYNC-Android-APK.
5. Extract the ZIP and install the APK.

## Project Structure

- index.html — App interface
- style.css — App design
- script.js — Frontend functionality
- android/app/src/main/java/com/nsync/app/NsyncRemotePlugin.kt — Native Capacitor plugin
- android/app/src/main/java/com/nsync/app/ — Android TV discovery, pairing and remote protocol
- .github/workflows/android-apk.yml — Android APK workflow
- .github/workflows/ios-build.yml — iOS workflow

## Platform Support

| Platform | Status |
|---|---|
| Android | APK build configured |
| Android TV | Target platform; real-device testing required |
| Google TV | Target platform; real-device testing required |
| Roku | Not implemented |
| Samsung Tizen | Not implemented |
| LG webOS | Not implemented |
| Fire TV | Not confirmed |
| iOS | Build setup incomplete |

## Troubleshooting

### TV Not Found
- Check that both devices use the same Wi-Fi.
- Avoid guest Wi-Fi networks.
- Enter the TV IP address manually.

### Pairing Failed
- Check the pairing prompt on the TV.
- Enter the correct PIN.
- Confirm TV protocol compatibility.

### Remote Not Responding
- Confirm pairing completed.
- Reconnect to the TV.
- Check the network connection.

### App Shortcut Not Working
- Confirm the app is installed on the TV.
- App package identifiers may vary.
- The TV must support the app-launch feature.

## Development Status

NSYNC is an actively developing project.

A successful Android APK build confirms that the Android project compiled. It does not guarantee that every TV, remote command, or app-launch feature works.

Real-device testing is required.

---

**NSYNC Universal TV Remote**
