# LE Audio Probe

A read-only Android diagnostic app for investigating the public Bluetooth LE Audio APIs exposed by the device.

## Diagnostics
- Bluetooth adapter availability and power state.
- LE Audio feature support status (Android 13 / API 33+).
- LE Audio Broadcast Assistant and Broadcast Source support status (API 33+).
- Bonded Bluetooth device list.
- LE Audio profile proxy availability and callback behavior.
- Connected LE Audio devices.
- Per-bonded-device LE Audio profile connection state.
- A 10-second timeout if the LE Audio profile callback does not arrive.

## Safety
The app does not enable or disable Bluetooth, change codec preferences, modify pairing records, initiate or terminate device connections, or change system configuration. It only reads public framework state and requests the LE Audio profile proxy.

## Build
Use the included GitHub Actions workflow (`Build APK`) to build the debug APK. The workflow uploads the APK as an artifact.

## Requirements
- Android 12 (API 31) or newer.
- Android 13 (API 33) or newer for the LE Audio feature-support status APIs.

Results depend on the device manufacturer's Bluetooth stack and framework implementation. A supported feature or an available profile proxy does not by itself prove that an audio stream is currently using the LC3 codec.
