# 🍉 DualMelon (melonDS Android Fork)

DualMelon is a custom, feature-rich fork of [melonDS-android](https://github.com/rafaelvcaetano/melonDS-android) (originally by rafaelvcaetano), which is an Android port of the popular [melonDS](https://melonds.kuribo64.net/) DS and DSi emulator.

---

## 🌟 What makes DualMelon different? (Dual-Screen Setup)
Unlike the official melonDS port where you are forced to fit both DS screens onto a single phone display, **DualMelon allows you to use two separate Android phones as one single Nintendo DS console over a local connection!**

* **Top Screen Mode:** One phone displays only the upper screen of the DS.
* **Bottom Screen Mode:** The other phone displays only the lower touchscreen of the DS (where you can touch and interact).
* **Immersive Layout:** Place the two phones together to get a realistic, large dual-screen console experience with no layout compromises.

---

# Performance
Performance is solid on 64-bit devices with thread rendering and JIT enabled, and it runs at full speed on flagship devices. Performance on older devices, especially 32-bit devices, is limited due to the lack of JIT support.

---

# Integration with third-party frontends
You can launch DualMelon from third-party frontends. The ROMs you want to launch must already be scanned by DualMelon. Configure your frontend with:
*  **Package name:** `com.liprax.dualmelon`
*  **Activity name:** `me.magnum.melonds.ui.emulator.EmulatorActivity`
*  **Parameters:**
    * Intent data (preferred) - a URI of the NDS ROM (ZIP and 7z supported). Ensure read permission is granted.

---

# Building
To build the project locally, you will need the Android SDK, Android NDK, and CMake.

## Build steps:
1. Clone the project including all submodules:
   ```bash
   git clone --recurse-submodules https://github.com/Liprax/DualMelon.git
   ```
2. Open the project in Android Studio or use the command line.
3. To build a **Release APK** (with signing configured in `local.properties`):
   * **Windows:** `gradlew.bat assembleGitHubProdRelease`
   * **Unix:** `./gradlew assembleGitHubProdRelease`
4. The generated signed APK can be found at:  
   `app/build/outputs/apk/gitHubProd/release/app-gitHub-prod-release.apk`

### Signing Configuration (for Release builds):
To build a signed release, create/modify a `local.properties` file in the root directory and add:
```properties
MELONDS_KEYSTORE=<path_to_your_keystore.jks>
MELONDS_KEYSTORE_PASSWORD=<keystore_password>
MELONDS_KEY_ALIAS=<key_alias>
MELONDS_KEY_PASSWORD=<key_password>
```

---

## ⚖️ License & Attribution
* **Original Project:** [melonDS Android Port](https://github.com/rafaelvcaetano/melonDS-android) by rafaelvcaetano.
* **Core Emulator:** [melonDS](https://melonds.kuribo64.net/) by Arresim.
* **License:** This project is licensed under the **GNU General Public License v3.0 (GPL-3.0)**. You can find the full license text in the `LICENSE` file. All modifications made for DualMelon are open-source under the same license terms.
