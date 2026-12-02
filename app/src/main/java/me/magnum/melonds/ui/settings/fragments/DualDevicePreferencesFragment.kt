package me.magnum.melonds.ui.settings.fragments

import android.os.Bundle
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.magnum.melonds.R
import me.magnum.melonds.domain.model.DualDeviceMode
import me.magnum.melonds.ui.settings.PreferenceFragmentTitleProvider
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

class DualDevicePreferencesFragment : BasePreferenceFragment(), PreferenceFragmentTitleProvider {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.pref_dual_device, rootKey)

        val testConnectionPref: Preference? = findPreference("dual_device_test_connection")
        testConnectionPref?.setOnPreferenceClickListener {
            val modeStr = preferenceManager.sharedPreferences?.getString("dual_device_mode", "OFF") ?: "OFF"
            val mode = try { DualDeviceMode.valueOf(modeStr) } catch (e: Exception) { DualDeviceMode.OFF }
            val transport = preferenceManager.sharedPreferences?.getString("dual_device_transport", "WIFI") ?: "WIFI"

            if (transport == "BLUETOOTH") {
                Toast.makeText(
                    context,
                    "Bluetooth: pair both phones in Android Settings, launch this device as MAIN, then launch the other as SECONDARY.",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnPreferenceClickListener true
            }

            when (mode) {
                DualDeviceMode.MAIN -> testAsServer()
                DualDeviceMode.SECONDARY -> testAsClient()
                DualDeviceMode.OFF -> Toast.makeText(context, "Please select MAIN or SECONDARY mode first.", Toast.LENGTH_SHORT).show()
            }
            true
        }
    }

    private fun testAsServer() {
        Toast.makeText(context, "MAIN: Listening for secondary device...", Toast.LENGTH_LONG).show()
        lifecycleScope.launch(Dispatchers.IO) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket(12348)
                socket.soTimeout = 10000 // 10 seconds timeout
                val buffer = ByteArray(1024)
                val packet = DatagramPacket(buffer, buffer.size)
                
                socket.receive(packet)
                val msg = String(packet.data, 0, packet.length)
                
                if (msg == "MELONDS_TEST_PING") {
                    val response = "MELONDS_TEST_PONG".toByteArray()
                    socket.send(DatagramPacket(response, response.size, packet.address, packet.port))
                    
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Success! Found SECONDARY device at ${packet.address.hostAddress}", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: SocketTimeoutException) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Timeout: No secondary device found.", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                socket?.close()
            }
        }
    }

    private fun testAsClient() {
        Toast.makeText(context, "SECONDARY: Searching for main device...", Toast.LENGTH_LONG).show()
        lifecycleScope.launch(Dispatchers.IO) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket()
                socket.broadcast = true
                socket.soTimeout = 5000 // 5 seconds timeout
                
                val ping = "MELONDS_TEST_PING".toByteArray()
                val packet = DatagramPacket(ping, ping.size, InetAddress.getByName("255.255.255.255"), 12348)
                socket.send(packet)
                
                val buffer = ByteArray(1024)
                val responsePacket = DatagramPacket(buffer, buffer.size)
                socket.receive(responsePacket)
                
                val msg = String(responsePacket.data, 0, responsePacket.length)
                if (msg == "MELONDS_TEST_PONG") {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Success! Found MAIN device at ${responsePacket.address.hostAddress}", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: SocketTimeoutException) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Timeout: No main device found.", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                socket?.close()
            }
        }
    }

    override fun getTitle(): String = getString(R.string.dual_device)
}
