# LE Audio Probe

A read-only Android diagnostic app for checking whether the device exposes the Bluetooth LE Audio profile through the public Android framework API.

## Scope
- Requests the LE Audio profile proxy through `BluetoothAdapter.getProfileProxy()`.
- Reports whether the proxy is available and lists connected LE Audio devices.
- Does not change Bluetooth settings, connection policies, pairings, or device connections.

## Build
Use the included GitHub Actions workflow (`Build APK`) to build the debug APK. The workflow uploads the APK as an artifact.

## Requirements
- Android 12 (API 31) or newer.
- Shizuku for the optional shell-privileged probe path.

This project is experimental; results depend on the device manufacturer's Bluetooth stack and permissions.