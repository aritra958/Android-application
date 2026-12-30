package com.example.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * USB-C OTG Serial client using usb-serial-for-android (115200 baud, 8N1).
 * Reads newline-delimited JSON telemetry and supports sending "Z\n".
 */
class SerialUsbClient(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onLineReceived: (String) -> Unit,
    private val onConnected: (UsbDeviceInfo) -> Unit,
    private val onDisconnected: (String?) -> Unit,
    private val onDevicesChanged: (List<UsbDeviceInfo>) -> Unit,
    private val onError: (String) -> Unit
) {
    private val usbManager: UsbManager? =
        context.getSystemService(Context.USB_SERVICE) as? UsbManager

    private val actionUsbPermission = "${context.packageName}.USB_PERMISSION"

    private var serialPort: UsbSerialPort? = null
    private var usbConnection: UsbDeviceConnection? = null
    private var readJob: Job? = null
    private var pendingDeviceId: Int? = null
    private var receiverRegistered: Boolean = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                actionUsbPermission -> {
                    val device = IntentCompat.getParcelableExtra(
                        intent,
                        UsbManager.EXTRA_DEVICE,
                        UsbDevice::class.java
                    )
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    if (device != null && device.deviceId == pendingDeviceId) {
                        pendingDeviceId = null
                        if (granted) {
                            openDriverForDevice(device.deviceId)
                        } else {
                            onError("USB permission denied for ${device.productName ?: device.deviceName}.")
                        }
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    onDevicesChanged(listSerialDevices())
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val detached = IntentCompat.getParcelableExtra(
                        intent,
                        UsbManager.EXTRA_DEVICE,
                        UsbDevice::class.java
                    )
                    if (detached != null && serialPort?.driver?.device?.deviceId == detached.deviceId) {
                        disconnect("USB device detached")
                    }
                    onDevicesChanged(listSerialDevices())
                }
            }
        }
    }

    val isConnected: Boolean
        get() = serialPort != null

    fun registerReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(actionUsbPermission)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(
            context,
            usbReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true
    }

    fun unregisterReceiver() {
        if (!receiverRegistered) return
        runCatching { context.unregisterReceiver(usbReceiver) }
        receiverRegistered = false
    }

    fun listSerialDevices(): List<UsbDeviceInfo> {
        val manager = usbManager ?: return emptyList()
        val drivers = runCatching {
            UsbSerialProber.getDefaultProber().findAllDrivers(manager)
        }.getOrDefault(emptyList())
        return drivers.map { it.device.toInfo() }
    }

    fun connect(deviceId: Int?) {
        val manager = usbManager
        if (manager == null) {
            onError("USB Host service is unavailable on this device.")
            return
        }
        val drivers = runCatching {
            UsbSerialProber.getDefaultProber().findAllDrivers(manager)
        }.getOrDefault(emptyList())

        if (drivers.isEmpty()) {
            onError("No USB-C serial device found. Enable OTG in Settings and plug in your controller.")
            return
        }

        val targetDriver: UsbSerialDriver = if (deviceId != null) {
            drivers.firstOrNull { it.device.deviceId == deviceId } ?: drivers.first()
        } else {
            drivers.first()
        }

        val device = targetDriver.device
        if (manager.hasPermission(device)) {
            openDriverForDevice(device.deviceId)
        } else {
            registerReceiver()
            pendingDeviceId = device.deviceId
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val intent = Intent(actionUsbPermission).apply {
                setPackage(context.packageName)
            }
            val pi = PendingIntent.getBroadcast(context, 0, intent, flags)
            manager.requestPermission(device, pi)
        }
    }

    private fun openDriverForDevice(deviceId: Int) {
        val manager = usbManager ?: return
        disconnectInternal(notify = false, reason = null)

        val driver = runCatching {
            UsbSerialProber.getDefaultProber().findAllDrivers(manager)
                .firstOrNull { it.device.deviceId == deviceId }
        }.getOrNull()

        if (driver == null) {
            onError("Selected USB device is no longer attached.")
            return
        }

        val connection = manager.openDevice(driver.device)
        if (connection == null) {
            onError("Could not open USB device connection.")
            return
        }

        val port = driver.ports.firstOrNull()
        if (port == null) {
            runCatching { connection.close() }
            onError("No serial port interface available on USB device.")
            return
        }

        try {
            port.open(connection)
            port.setParameters(
                BatshieldConstants.DEFAULT_USB_BAUD,
                8,
                UsbSerialPort.STOPBITS_1,
                UsbSerialPort.PARITY_NONE
            )
            runCatching { port.dtr = true }
            runCatching { port.rts = true }
        } catch (exc: Exception) {
            runCatching { port.close() }
            runCatching { connection.close() }
            onError("USB serial init failed: ${exc.message ?: "unknown error"}")
            return
        }

        serialPort = port
        usbConnection = connection
        val info = driver.device.toInfo()
        onConnected(info)

        readJob = scope.launch(Dispatchers.IO) {
            val readBuf = ByteArray(1024)
            val lineBuf = StringBuilder()
            var errorMessage: String? = null
            try {
                while (isActive && serialPort === port) {
                    val count = port.read(readBuf, 500)
                    if (count > 0) {
                        val chunk = String(readBuf, 0, count, Charsets.UTF_8)
                        lineBuf.append(chunk)
                        while (true) {
                            val nlIndex = lineBuf.indexOf('\n')
                            if (nlIndex < 0) break
                            val line = lineBuf.substring(0, nlIndex).trim()
                            lineBuf.delete(0, nlIndex + 1)
                            if (line.startsWith("{")) {
                                onLineReceived(line)
                            }
                        }
                        if (lineBuf.length > 8192) {
                            lineBuf.clear()
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Normal shutdown
            } catch (io: IOException) {
                errorMessage = "USB read error: ${io.message ?: "link lost"}"
            } catch (exc: Exception) {
                errorMessage = "USB error: ${exc.message ?: "link lost"}"
            } finally {
                if (serialPort === port) {
                    disconnectInternal(notify = true, reason = errorMessage)
                }
            }
        }
    }

    suspend fun writeZeroCommand(): Result<Unit> = withContext(Dispatchers.IO) {
        val port = serialPort
            ?: return@withContext Result.failure(IllegalStateException("USB serial port is not open."))
        runCatching {
            port.write("Z\n".toByteArray(Charsets.UTF_8), 1000)
            Unit
        }
    }

    fun disconnect(reason: String? = null) {
        disconnectInternal(notify = true, reason = reason)
    }

    private fun disconnectInternal(notify: Boolean, reason: String?) {
        pendingDeviceId = null
        val jobToCancel = readJob
        readJob = null
        val portToClose = serialPort
        serialPort = null
        val connToClose = usbConnection
        usbConnection = null

        jobToCancel?.cancel()
        if (portToClose != null) {
            runCatching { portToClose.close() }
        }
        if (connToClose != null) {
            runCatching { connToClose.close() }
        }
        if (notify && (portToClose != null || reason != null)) {
            onDisconnected(reason)
        }
    }

    fun release() {
        disconnectInternal(notify = false, reason = null)
        unregisterReceiver()
    }

    private fun UsbDevice.toInfo(): UsbDeviceInfo {
        val labelName = runCatching { productName }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: "USB Serial"
        return UsbDeviceInfo(
            deviceId = deviceId,
            deviceName = deviceName,
            vendorId = vendorId,
            productId = productId,
            productName = labelName
        )
    }
}
