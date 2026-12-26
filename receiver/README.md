# HID Remote Receiver (Windows Wi-Fi UDP)

Lightweight, zero-dependency Windows system-tray helper that receives mouse, keyboard, and media reports from the Android app over LAN UDP (port `53535`) at **250 Hz** — completely unaffected by Bluetooth audio (A2DP/HFP) or 2.4 GHz Bluetooth congestion.

## Quick Setup
1. Run `HidRemoteReceiver.exe` (a cyan cursor icon appears in the system tray).
2. Right-click the tray icon and choose **Allow UDP 53535 in Windows Firewall** (one-time admin prompt).
3. Optional: check **Start with Windows** in the tray menu.
4. On your phone, open **HID Remote → Devices**. Your PC should appear automatically under **Wi-Fi (Low Latency)** — tap it to connect, or type the IP shown in the tray menu.

## Rebuild & Self-Test
Compiled with Windows' built-in .NET Framework 4.8 C# compiler (`csc.exe`) — no SDK or NuGet packages needed:

```powershell
.\receiver\build.ps1
```

## Notes
- Bluetooth HID mode in the Android app remains untouched as a zero-setup fallback for TVs or PCs without the receiver.
- Use `--port <N>` to run on a different UDP port if needed.
- On disconnect or 15 s of silence, all held buttons and keys are automatically released.
