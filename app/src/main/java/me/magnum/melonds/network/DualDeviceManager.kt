package me.magnum.melonds.network

import android.graphics.Bitmap
import android.util.Log
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.isActive
import me.magnum.melonds.MelonEmulator
import me.magnum.melonds.domain.model.DualDeviceMode
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.*
import java.util.concurrent.atomic.AtomicBoolean
import java.nio.ByteBuffer

class DualDeviceManager(
    private val mode: DualDeviceMode,
    private val onFrameReceived: (Bitmap) -> Unit = {},
    private val onConnectionStateChanged: (Boolean) -> Unit = {}
) {
    private val TAG = "DualDeviceManager"
    private val DISCOVERY_PORT = 12345
    private val DATA_PORT = 12346
    private val INPUT_PORT = 12347

    private var serverSocket: ServerSocket? = null
    private var clientSocket: Socket? = null
    @Volatile private var frameOutput: DataOutputStream? = null
    private val outputLock = Any()
    private val frameSendInProgress = AtomicBoolean(false)
    @Volatile private var lastFrameSentAt = 0L
    private var inputSocket: DatagramSocket? = null
    private var discoverySocket: DatagramSocket? = null

    private var scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var isRunning = false

    private var targetAddress: InetAddress? = null
    var isConnected: Boolean = false
        private set(value) {
            if (field != value) {
                field = value
                scope.launch(Dispatchers.Main) {
                    onConnectionStateChanged(value)
                }
            }
        }

    fun start() {
        if (isRunning) return
        if (!scope.isActive) scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        isRunning = true
        Log.d(TAG, "Starting DualDeviceManager in mode: $mode")

        when (mode) {
            DualDeviceMode.MAIN -> startServer()
            DualDeviceMode.SECONDARY -> startClient()
            else -> {}
        }
    }

    private fun startServer() {
        try {
            inputSocket = DatagramSocket()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create input socket", e)
        }

        // Discovery Responder
        scope.launch {
            try {
                discoverySocket = DatagramSocket(DISCOVERY_PORT)
                val buffer = ByteArray(1024)
                while (isRunning) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    discoverySocket?.receive(packet)
                    val message = String(packet.data, 0, packet.length)
                    if (message == "MELONDS_CLIENT_HELLO") {
                        targetAddress = packet.address
                        val response = "MELONDS_SERVER_HELLO".toByteArray()
                        discoverySocket?.send(DatagramPacket(response, response.size, packet.address, packet.port))
                        Log.d(TAG, "Discovered client at ${packet.address}")
                    }
                }
            } catch (e: Exception) {
                if (isRunning) Log.e(TAG, "Discovery error", e)
            }
        }

        // Data (Frames)
        scope.launch {
            try {
                serverSocket = ServerSocket(DATA_PORT)
                while (isRunning) {
                    val socket = serverSocket?.accept() ?: break
                    socket.tcpNoDelay = true
                    socket.keepAlive = true
                    clientSocket = socket
                    frameOutput = DataOutputStream(socket.getOutputStream())
                    isConnected = true
                    Log.d(TAG, "Client connected for data")
                    
                    try {
                        val input = DataInputStream(socket.getInputStream())
                        while (isRunning && socket.isConnected) {
                            input.read() // Blocking read to detect disconnect
                        }
                    } catch (e: Exception) {
                        if (isRunning) Log.e(TAG, "Data connection dropped", e)
                    } finally {
                        isConnected = false
                        frameOutput = null
                        clientSocket?.close()
                    }
                }
            } catch (e: Exception) {
                if (isRunning) Log.e(TAG, "Data server error", e)
            }
        }

        // Input (Touch)
        scope.launch {
            try {
                val inputServer = DatagramSocket(INPUT_PORT)
                val buffer = ByteArray(16)
                while (isRunning) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    inputServer.receive(packet)
                    val data = ByteBuffer.wrap(packet.data)
                    val type = data.get().toInt()
                    when (type) {
                        1 -> { // Touch
                            val x = data.getInt()
                            val y = data.getInt()
                            MelonEmulator.onScreenTouch(x, y)
                        }
                        2 -> { // Release
                            MelonEmulator.onScreenRelease()
                        }
                    }
                }
            } catch (e: Exception) {
                if (isRunning) Log.e(TAG, "Input server error", e)
            }
        }
    }

    private fun startClient() {
        try {
            inputSocket = DatagramSocket()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create input socket", e)
        }

        // Discovery
        scope.launch {
            try {
                discoverySocket = DatagramSocket()
                discoverySocket?.broadcast = true
                val hello = "MELONDS_CLIENT_HELLO".toByteArray()
                val buffer = ByteArray(1024)
                
                while (isRunning && targetAddress == null) {
                    try {
                        val packet = DatagramPacket(hello, hello.size, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT)
                        discoverySocket?.send(packet)
                        
                        discoverySocket?.soTimeout = 2000
                        val responsePacket = DatagramPacket(buffer, buffer.size)
                        discoverySocket?.receive(responsePacket)
                        val message = String(responsePacket.data, 0, responsePacket.length)
                        if (message == "MELONDS_SERVER_HELLO") {
                            targetAddress = responsePacket.address
                            Log.d(TAG, "Found server at $targetAddress")
                        }
                    } catch (e: SocketTimeoutException) {
                        // Try again
                    } catch (e: Exception) {
                        if (isRunning) Log.e(TAG, "Client discovery error", e)
                        delay(1000)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Discovery setup error", e)
            }

            // Once server is found, connect for data
            targetAddress?.let { addr ->
                scope.launch {
                    while (isRunning) {
                        try {
                            clientSocket = Socket(addr, DATA_PORT)
                            clientSocket?.tcpNoDelay = true
                            clientSocket?.keepAlive = true
                            isConnected = true
                            val input = DataInputStream(clientSocket?.getInputStream())
                            while (isRunning) {
                                val size = input.readInt()
                                if (size !in 1..(512 * 1024)) throw java.io.IOException("Invalid frame size: $size")
                                val data = ByteArray(size)
                                input.readFully(data)
                                val bitmap = android.graphics.BitmapFactory.decodeByteArray(data, 0, data.size)
                                if (bitmap != null) {
                                    onFrameReceived(bitmap)
                                }
                            }
                        } catch (e: Exception) {
                            if (isRunning) Log.e(TAG, "Client data error", e)
                            isConnected = false
                            clientSocket?.close()
                            delay(1000)
                        }
                    }
                }
            }
        }
    }

    fun sendFrame(bitmap: Bitmap) {
        if (mode != DualDeviceMode.MAIN || !isRunning || !isConnected) return
        val now = SystemClock.elapsedRealtime()
        // Do not queue JPEG encodes when the receiver is slower than the emulator.
        if (now - lastFrameSentAt < 33L || !frameSendInProgress.compareAndSet(false, true)) return
        lastFrameSentAt = now

        scope.launch {
            try {
                val output = frameOutput ?: return@launch
                val stream = ByteArrayOutputStream(32 * 1024)
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 65, stream)) return@launch
                val data = stream.toByteArray()
                if (data.isEmpty() || data.size > 512 * 1024) return@launch
                synchronized(outputLock) {
                    if (frameOutput !== output || !isRunning) return@synchronized
                    output.writeInt(data.size)
                    output.write(data)
                    output.flush()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error sending frame", e)
                try { clientSocket?.close() } catch (_: Exception) {}
                frameOutput = null
                clientSocket = null
                isConnected = false
            } finally {
                frameSendInProgress.set(false)
            }
        }
    }

    fun sendTouch(x: Int, y: Int) {
        if (mode != DualDeviceMode.SECONDARY || targetAddress == null) return

        scope.launch {
            try {
                val buffer = ByteBuffer.allocate(16)
                buffer.put(1.toByte()) // Touch
                buffer.putInt(x)
                buffer.putInt(y)
                val packet = DatagramPacket(buffer.array(), buffer.position(), targetAddress, INPUT_PORT)
                inputSocket?.send(packet)
            } catch (e: Exception) {
                Log.e(TAG, "Error sending touch", e)
            }
        }
    }

    fun sendRelease() {
        if (mode != DualDeviceMode.SECONDARY || targetAddress == null) return

        scope.launch {
            try {
                val buffer = ByteBuffer.allocate(1)
                buffer.put(2.toByte()) // Release
                val packet = DatagramPacket(buffer.array(), buffer.position(), targetAddress, INPUT_PORT)
                inputSocket?.send(packet)
            } catch (e: Exception) {
                Log.e(TAG, "Error sending release", e)
            }
        }
    }

    fun stop() {
        isRunning = false
        isConnected = false
        targetAddress = null
        scope.cancel()
        try { serverSocket?.close() } catch (e: Exception) {}
        try { clientSocket?.close() } catch (e: Exception) {}
        frameOutput = null
        try { discoverySocket?.close() } catch (e: Exception) {}
        try { inputSocket?.close() } catch (e: Exception) {}
        serverSocket = null
        clientSocket = null
        discoverySocket = null
        inputSocket = null
        Log.d(TAG, "Stopped DualDeviceManager")
    }
}
