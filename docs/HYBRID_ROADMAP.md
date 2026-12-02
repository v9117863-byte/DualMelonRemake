# Nintendo DS Hybrid — Development Roadmap

This fork is the working base for **Nintendo DS Hybrid**. The emulator core remains melonDS; ROM files are selected by the user and are not bundled with the app.

## Product goals

- One Android device runs the emulator and can display the top screen.
- A second Android device can join as a companion and display the bottom touchscreen.
- The companion sends stylus/touch input to the main device.
- Keep a normal single-device mode with both DS screens.
- Allow either device to take either role.
- Work offline; no cloud relay or account is required.

## Transport targets

1. **Wi-Fi on the same LAN / phone hotspot** — primary transport for full-quality screen frames and input.
2. **Wi-Fi Direct** — direct device-to-device connection where Android device support permits it.
3. **Bluetooth Classic (RFCOMM)** — fallback transport; use a reduced frame size and frame rate.
4. **Bluetooth Low Energy (GATT)** — discovery, pairing, status and input channel. Continuous screen video over BLE is not a realistic default because of its limited throughput; only attempt a very low-bandwidth preview if measurements justify it.
5. **QR/manual pairing** — exchange connection details without requiring internet access.
6. **Automatic discovery and reconnect** — discover peers, negotiate capabilities, detect disconnects and retry safely.

## Audit of the inherited dual-device prototype

The current `DualDeviceManager.kt` is an early Wi-Fi prototype:
- UDP broadcast discovery uses fixed ports 12345–12347.
- Touch and release events are sent as UDP datagrams.
- A TCP socket is used for frame transfer.
- JPEG encoding is currently fixed at quality 70.
- The implementation has no Bluetooth transport, QR pairing, transport negotiation, or explicit capability handshake.
- The TCP server's accepted-socket loop currently reads from the socket to detect closure; the frame sender exists separately, so the render pipeline must be traced and connected before frame delivery can be considered complete.
- The settings screen only has MAIN / SECONDARY / OFF and a basic Wi-Fi connection test.

The manifest currently declares Wi-Fi/network permissions but does not yet declare the Bluetooth permissions needed for Classic and BLE on modern Android versions.

## Implementation phases

### Phase 1 — Stabilize Wi-Fi dual-screen mode
- Trace the emulator render callback and connect the top-screen frame source to the transport.
- Use a single framed protocol with message type, version, dimensions, sequence number and payload length.
- Validate incoming frame sizes before allocation/decode.
- Keep network I/O off the UI/render thread and avoid launching one coroutine per frame.
- Route stylus down/move/up with normalized DS-screen coordinates and preserve touch state.
- Add connection state, timeout, reconnect and clean lifecycle handling.
- Test on two phones using the same Wi-Fi and a phone hotspot.

### Phase 2 — Pairing and role management
- Add a clear Main / Companion / Single-device choice.
- Add QR pairing and manual address/code entry.
- Negotiate screen orientation, resolution, frame rate and protocol version.
- Permit role switching without losing the ROM session.

### Phase 3 — Bluetooth
- Add Bluetooth Classic RFCOMM as a low-bandwidth fallback for screen frames and input.
- Add BLE GATT for discovery, pairing, status and low-latency input.
- Measure throughput and automatically select conservative frame limits for Bluetooth.
- Keep Bluetooth video optional and clearly show its quality/latency limits.

### Phase 4 — Performance and release
- Adaptive JPEG quality, resolution and FPS based on measured throughput.
- Frame pacing, dropped-frame handling and latency diagnostics.
- Test ARM64 first, then other supported ABIs.
- Build and verify release APKs through GitHub Actions.

## Engineering constraints

- Preserve the upstream melonDS emulator core and existing ROM/save compatibility.
- Do not bundle copyrighted game ROMs or firmware.
- Do not claim Bluetooth or two-phone streaming is complete until both devices have been tested.
- Keep the project GPL-3.0 compliant and retain upstream attribution.
