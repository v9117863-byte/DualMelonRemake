package me.magnum.melonds.network

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.*
import me.magnum.melonds.MelonEmulator
import me.magnum.melonds.domain.model.DualDeviceMode
import java.io.*
import java.net.*
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Two-phone DS link. Wi-Fi uses TCP for frames + UDP for touch; Bluetooth uses
 * one full-duplex RFCOMM stream with small typed packets in both directions.
 * Bluetooth peers must be paired in Android Bluetooth settings first.
 */
class DualDeviceManager(
    private val mode: DualDeviceMode,
    private val transport: String = "WIFI",
    private val onFrameReceived: (Bitmap) -> Unit = {},
    private val onConnectionStateChanged: (Boolean) -> Unit = {}
) {
    companion object {
        private const val TAG = "DualDeviceManager"
        private const val DISCOVERY_PORT = 12345
        private const val DATA_PORT = 12346
        private const val INPUT_PORT = 12347
        private val SERVICE_UUID: UUID = UUID.fromString("f4e7b2d0-7a6c-4f0d-9b1a-2d5e6f708192")
        private const val MAX_FRAME_SIZE = 512 * 1024
        private const val BT_FRAME = 1
        private const val BT_TOUCH = 2
        private const val BT_RELEASE = 3
    }

    private var serverSocket: ServerSocket? = null
    private var clientSocket: Socket? = null
    private var bluetoothServer: BluetoothServerSocket? = null
    private var bluetoothSocket: BluetoothSocket? = null
    @Volatile private var frameOutput: DataOutputStream? = null
    @Volatile private var bluetoothOutput: DataOutputStream? = null
    private val outputLock = Any()
    private val frameSendInProgress = AtomicBoolean(false)
    @Volatile private var lastFrameSentAt = 0L
    private var inputSocket: DatagramSocket? = null
    private var discoverySocket: DatagramSocket? = null
    private var bluetoothInputSocket: BluetoothSocket? = null
    private var scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    @Volatile private var isRunning = false
    @Volatile private var targetAddress: InetAddress? = null

    var isConnected: Boolean = false
        private set(value) {
            if (field != value) {
                field = value
                scope.launch(Dispatchers.Main) { onConnectionStateChanged(value) }
            }
        }

    fun start() {
        if (isRunning) return
        if (!scope.isActive) scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        isRunning = true
        Log.i(TAG, "Starting $mode over $transport")
        if (transport.equals("BLUETOOTH", true)) {
            startBluetooth()
        } else {
            when (mode) {
                DualDeviceMode.MAIN -> startWifiServer()
                DualDeviceMode.SECONDARY -> startWifiClient()
                else -> Unit
            }
        }
    }

    private fun startWifiServer() {
        try { inputSocket = DatagramSocket() } catch (e: Exception) { Log.e(TAG, "Input socket", e) }
        scope.launch {
            try {
                discoverySocket = DatagramSocket(DISCOVERY_PORT)
                val buffer = ByteArray(1024)
                while (isRunning) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    discoverySocket?.receive(packet)
                    if (String(packet.data, 0, packet.length) == "MELONDS_CLIENT_HELLO") {
                        targetAddress = packet.address
                        val response = "MELONDS_SERVER_HELLO".toByteArray()
                        discoverySocket?.send(DatagramPacket(response, response.size, packet.address, packet.port))
                    }
                }
            } catch (e: Exception) { if (isRunning) Log.e(TAG, "Wi-Fi discovery", e) }
        }
        scope.launch {
            try {
                serverSocket = ServerSocket(DATA_PORT)
                while (isRunning) {
                    val socket = serverSocket?.accept() ?: break
                    socket.tcpNoDelay = true
                    socket.keepAlive = true
                    clientSocket = socket
                    frameOutput = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
                    isConnected = true
                    try {
                        val input = DataInputStream(socket.getInputStream())
                        while (isRunning && input.read() != -1) { }
                    } catch (e: Exception) { if (isRunning) Log.w(TAG, "Wi-Fi client disconnected", e) }
                    finally {
                        isConnected = false
                        frameOutput = null
                        runCatching { socket.close() }
                    }
                }
            } catch (e: Exception) { if (isRunning) Log.e(TAG, "Wi-Fi server", e) }
        }
        scope.launch {
            try {
                val receiver = DatagramSocket(INPUT_PORT)
                val buffer = ByteArray(16)
                while (isRunning) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    receiver.receive(packet)
                    handleTouchPacket(packet.data, packet.length)
                }
            } catch (e: Exception) { if (isRunning) Log.e(TAG, "Wi-Fi touch receiver", e) }
        }
    }

    private fun startWifiClient() {
        try { inputSocket = DatagramSocket() } catch (e: Exception) { Log.e(TAG, "Input socket", e) }
        scope.launch {
            try {
                discoverySocket = DatagramSocket().apply { broadcast = true; soTimeout = 1800 }
                val hello = "MELONDS_CLIENT_HELLO".toByteArray()
                val buffer = ByteArray(1024)
                while (isRunning && targetAddress == null) {
                    try {
                        discoverySocket?.send(DatagramPacket(hello, hello.size, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT))
                        val response = DatagramPacket(buffer, buffer.size)
                        discoverySocket?.receive(response)
                        if (String(response.data, 0, response.length) == "MELONDS_SERVER_HELLO") targetAddress = response.address
                    } catch (_: SocketTimeoutException) { }
                    catch (e: Exception) { if (isRunning) Log.w(TAG, "Wi-Fi discovery retry", e); delay(700) }
                }
                val address = targetAddress ?: return@launch
                while (isRunning) {
                    try {
                        val socket = Socket(address, DATA_PORT).apply { tcpNoDelay = true; keepAlive = true }
                        clientSocket = socket
                        isConnected = true
                        val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
                        while (isRunning) {
                            val size = input.readInt()
                            if (size !in 1..MAX_FRAME_SIZE) throw IOException("Invalid frame size: $size")
                            val data = ByteArray(size)
                            input.readFully(data)
                            BitmapFactoryCompat.decode(data)?.let(onFrameReceived)
                        }
                    } catch (e: Exception) {
                        if (isRunning) Log.w(TAG, "Wi-Fi frame stream lost", e)
                        isConnected = false
                        runCatching { clientSocket?.close() }
                        clientSocket = null
                        delay(900)
                    }
                }
            } catch (e: Exception) { if (isRunning) Log.e(TAG, "Wi-Fi client", e) }
        }
    }

    private fun startBluetooth() {
        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null) {
            Log.e(TAG, "This device has no Bluetooth adapter")
            isRunning = false
            return
        }
        scope.launch {
            try {
                if (!adapter.isEnabled) {
                    Log.e(TAG, "Bluetooth is disabled; enable it and pair both phones first")
                    isRunning = false
                    return@launch
                }
                if (mode == DualDeviceMode.MAIN) {
                    bluetoothServer = adapter.listenUsingRfcommWithServiceRecord("DualMelon DS Link", SERVICE_UUID)
                    while (isRunning) {
                        val socket = bluetoothServer?.accept() ?: break
                        bluetoothSocket = socket
                        runBluetoothMain(socket)
                    }
                } else if (mode == DualDeviceMode.SECONDARY) {
                    val peers = adapter.bondedDevices.orEmpty()
                    if (peers.isEmpty()) {
                        Log.e(TAG, "No paired Bluetooth devices. Pair the phones in Android Settings.")
                        isRunning = false
                        return@launch
                    }
                    while (isRunning && !isConnected) {
                        var connected = false
                        for (device in peers) {
                            if (!isRunning) break
                            try {
                                adapter.cancelDiscovery()
                                val socket = device.createRfcommSocketToServiceRecord(SERVICE_UUID)
                                socket.connect()
                                bluetoothSocket = socket
                                connected = true
                                runBluetoothSecondary(socket)
                                break
                            } catch (e: Exception) {
                                Log.d(TAG, "Bluetooth peer ${device.address} not hosting this session", e)
                                runCatching { bluetoothSocket?.close() }
                                bluetoothSocket = null
                            }
                        }
                        if (!connected && isRunning) delay(1500)
                    }
                }
            } catch (e: Exception) {
                if (isRunning) Log.e(TAG, "Bluetooth transport failed", e)
            } finally {
                isConnected = false
            }
        }
    }

    private suspend fun runBluetoothMain(socket: BluetoothSocket) {
        val input = DataInputStream(BufferedInputStream(socket.inputStream))
        bluetoothOutput = DataOutputStream(BufferedOutputStream(socket.outputStream))
        isConnected = true
        try {
            while (isRunning && socket.isConnected) {
                when (input.readUnsignedByte()) {
                    BT_TOUCH -> MelonEmulator.onScreenTouch(input.readInt(), input.readInt())
                    BT_RELEASE -> MelonEmulator.onScreenRelease()
                    else -> throw IOException("Unknown Bluetooth input packet")
                }
            }
        } finally {
            isConnected = false
            bluetoothOutput = null
            runCatching { socket.close() }
        }
    }

    private suspend fun runBluetoothSecondary(socket: BluetoothSocket) {
        val input = DataInputStream(BufferedInputStream(socket.inputStream))
        bluetoothOutput = DataOutputStream(BufferedOutputStream(socket.outputStream))
        isConnected = true
        try {
            while (isRunning && socket.isConnected) {
                val type = input.readUnsignedByte()
                if (type != BT_FRAME) throw IOException("Unknown Bluetooth frame packet")
                val size = input.readInt()
                if (size !in 1..MAX_FRAME_SIZE) throw IOException("Invalid Bluetooth frame size: $size")
                val data = ByteArray(size)
                input.readFully(data)
                BitmapFactoryCompat.decode(data)?.let(onFrameReceived)
            }
        } finally {
            isConnected = false
            bluetoothOutput = null
            runCatching { socket.close() }
        }
    }

    fun sendFrame(bitmap: Bitmap) {
        if (mode != DualDeviceMode.MAIN || !isRunning || !isConnected) return
        val bluetooth = transport.equals("BLUETOOTH", true)
        val now = SystemClock.elapsedRealtime()
        val frameInterval = if (bluetooth) 200L else 33L
        if (now - lastFrameSentAt < frameInterval || !frameSendInProgress.compareAndSet(false, true)) return
        lastFrameSentAt = now
        scope.launch {
            try {
                val quality = if (bluetooth) 35 else 65
                val stream = ByteArrayOutputStream(24 * 1024)
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)) return@launch
                val data = stream.toByteArray()
                if (data.isEmpty() || data.size > MAX_FRAME_SIZE) return@launch
                if (bluetooth) {
                    val output = bluetoothOutput ?: return@launch
                    synchronized(outputLock) {
                        if (bluetoothOutput !== output || !isRunning) return@synchronized
                        output.writeByte(BT_FRAME)
                        output.writeInt(data.size)
                        output.write(data)
                        output.flush()
                    }
                } else {
                    val output = frameOutput ?: return@launch
                    synchronized(outputLock) {
                        if (frameOutput !== output || !isRunning) return@synchronized
                        output.writeInt(data.size)
                        output.write(data)
                        output.flush()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Frame send failed", e)
                runCatching { clientSocket?.close() }
                runCatching { bluetoothSocket?.close() }
                frameOutput = null
                bluetoothOutput = null
                isConnected = false
            } finally { frameSendInProgress.set(false) }
        }
    }

    fun sendTouch(x: Int, y: Int) {
        if (mode != DualDeviceMode.SECONDARY || !isConnected) return
        if (transport.equals("BLUETOOTH", true)) {
            sendBluetoothInput { writeByte(BT_TOUCH); writeInt(x); writeInt(y) }
        } else {
            val address = targetAddress ?: return
            scope.launch {
                try {
                    val buffer = ByteBuffer.allocate(9).put(1.toByte()).putInt(x).putInt(y)
                    inputSocket?.send(DatagramPacket(buffer.array(), buffer.position(), address, INPUT_PORT))
                } catch (e: Exception) { Log.e(TAG, "Touch send", e) }
            }
        }
    }

    fun sendRelease() {
        if (mode != DualDeviceMode.SECONDARY || !isConnected) return
        if (transport.equals("BLUETOOTH", true)) {
            sendBluetoothInput { writeByte(BT_RELEASE) }
        } else {
            val address = targetAddress ?: return
            scope.launch {
                try {
                    val buffer = byteArrayOf(2)
                    inputSocket?.send(DatagramPacket(buffer, buffer.size, address, INPUT_PORT))
                } catch (e: Exception) { Log.e(TAG, "Release send", e) }
            }
        }
    }

    private fun sendBluetoothInput(block: DataOutputStream.() -> Unit) {
        scope.launch {
            try {
                val output = bluetoothOutput ?: return@launch
                synchronized(outputLock) {
                    if (bluetoothOutput !== output || !isRunning) return@synchronized
                    output.block()
                    output.flush()
                }
            } catch (e: Exception) { Log.e(TAG, "Bluetooth input send", e) }
        }
    }

    private fun handleTouchPacket(data: ByteArray, length: Int) {
        if (length < 1) return
        when (data[0].toInt()) {
            1 -> if (length >= 9) {
                val buffer = ByteBuffer.wrap(data)
                buffer.get()
                MelonEmulator.onScreenTouch(buffer.int, buffer.int)
            }
            2 -> MelonEmulator.onScreenRelease()
        }
    }

    fun stop() {
        isRunning = false
        isConnected = false
        targetAddress = null
        scope.cancel()
        runCatching { serverSocket?.close() }
        runCatching { clientSocket?.close() }
        runCatching { bluetoothServer?.close() }
        runCatching { bluetoothSocket?.close() }
        runCatching { discoverySocket?.close() }
        runCatching { inputSocket?.close() }
        frameOutput = null
        bluetoothOutput = null
        serverSocket = null
        clientSocket = null
        bluetoothServer = null
        bluetoothSocket = null
        discoverySocket = null
        inputSocket = null
        Log.i(TAG, "Stopped")
    }

    private object BitmapFactoryCompat {
        fun decode(data: ByteArray): Bitmap? = android.graphics.BitmapFactory.decodeByteArray(data, 0, data.size)
    }
}
