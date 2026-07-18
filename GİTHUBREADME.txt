# DualMelon

A fork of melonDS Android with dual-device screen sharing, touch support, and Turbo Mode — made for a better Nintendo DS experience on Android.

---

## ✨ Features

### 🔗 Dual-Device Screen Sharing
- One device acts as the **Host**, the other as the **Client**
- **Host device** displays the top screen and uses an on-screen controller
- **Client device** displays the bottom screen and handles all touch input
- Both devices connect over a local network

### ⚡ Turbo Mode (Optimization Mode)
A performance mode designed for lower-end devices. *(Still under development — not fully optimized yet)*

When enabled:
- Software renderer is forced for reduced GPU overhead
- Video filters are disabled
- Threaded rendering is enabled
- Internal resolution scaling is locked to 1x
- Audio interpolation is disabled
- Audio bitrate is reduced (10-bit)
- Rewind is disabled
- Fast-forward multiplier is set to 2.0x

---

## 📥 Download

You can download the latest APK from the [Releases](https://github.com/Liprax/DualMelon/releases) page.

---

## 🔧 Build Instructions

1. Clone the repository:
   ```
   git clone https://github.com/Liprax/DualMelon.git
   ```
2. Open the project in Android Studio.
3. Build and run on your device.

---

## 📋 Changes

See [CHANGES.txt](CHANGES.txt) for a full list of modifications made to the original project.

---

## ⚖️ License

This project is licensed under the **GNU General Public License v3 (GPL-3.0)**.
See the [LICENSE](LICENSE) file for details.

---

## 🙏 Based On

This project is a fork of [melonDS Android](https://github.com/melonDS-emu/melonDS-android).  
Original project © melonDS contributors, licensed under GPL-3.0.  
Modifications made by **Liprax**.
