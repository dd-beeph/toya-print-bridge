package com.toya.printbridge

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build

class UsbPrinterManager(private val context: Context) {

    companion object {
        private const val ACTION_USB_PERMISSION = "com.toya.printbridge.USB_PERMISSION"
        private const val CHUNK_SIZE = 512
        private const val TIMEOUT_MS = 45000
        private const val MAX_RETRIES_PER_CHUNK = 3
    }

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager

    fun findConnectedPrinter(): UsbDevice? {
        val devices = usbManager.deviceList.values
        if (devices.isEmpty()) return null

        // Prioritaskan perangkat kelas Printer (USB Class 7) atau vendor Epson (0x04B8)
        return devices.firstOrNull { device ->
            device.vendorId == 0x04B8 || hasPrinterInterface(device)
        } ?: devices.firstOrNull { device ->
            findBulkOutEndpoint(device) != null
        }
    }

    fun getPrinterStatusText(): String {
        val device = findConnectedPrinter() ?: return "Printer USB: Tidak terdeteksi (periksa kabel OTG)"
        val name = device.productName ?: "Printer USB (${device.vendorId}:${device.productId})"
        val permStatus = if (usbManager.hasPermission(device)) "Siap cetak" else "Perlu izin USB"
        return "Printer USB: $name [$permStatus]"
    }

    fun ensurePermissionAndPrint(
        data: ByteArray,
        onProgress: (String) -> Unit,
        onResult: (Result<String>) -> Unit
    ) {
        val device = findConnectedPrinter()
        if (device == null) {
            onResult(Result.failure(IllegalStateException("Printer Epson LX-310 tidak terdeteksi di port USB.")))
            return
        }

        if (usbManager.hasPermission(device)) {
            sendBytesToDevice(device, data, onProgress, onResult)
            return
        }

        onProgress("Meminta izin akses USB ke printer...")
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.action != ACTION_USB_PERMISSION) return
                try {
                    context.unregisterReceiver(this)
                } catch (_: Exception) {
                }

                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                if (granted) {
                    Thread {
                        sendBytesToDevice(device, data, onProgress, onResult)
                    }.start()
                } else {
                    onResult(Result.failure(SecurityException("Izin akses USB ke printer ditolak.")))
                }
            }
        }

        val filter = IntentFilter(ACTION_USB_PERMISSION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }

        val permissionIntent = Intent(ACTION_USB_PERMISSION).apply {
            setPackage(context.packageName)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE
        } else {
            0
        }
        val pendingIntent = PendingIntent.getBroadcast(context, 0, permissionIntent, flags)
        usbManager.requestPermission(device, pendingIntent)
    }

    private fun isDeviceStillConnected(targetDevice: UsbDevice): Boolean {
        return usbManager.deviceList.values.any { it.deviceId == targetDevice.deviceId }
    }

    private fun sendBytesToDevice(
        device: UsbDevice,
        data: ByteArray,
        onProgress: (String) -> Unit,
        onResult: (Result<String>) -> Unit
    ) {
        val target = findBulkOutEndpoint(device)
        if (target == null) {
            onResult(Result.failure(IllegalStateException("Endpoint komunikasi cetak USB tidak ditemukan.")))
            return
        }

        val (usbInterface, outEndpoint) = target
        val connection = usbManager.openDevice(device)
        if (connection == null) {
            onResult(Result.failure(IllegalStateException("Gagal membuka koneksi USB ke printer.")))
            return
        }

        try {
            if (!connection.claimInterface(usbInterface, true)) {
                onResult(Result.failure(IllegalStateException("Port USB printer sedang digunakan aplikasi lain.")))
                return
            }

            var offset = 0
            val total = data.size
            while (offset < total) {
                val length = (total - offset).coerceAtMost(CHUNK_SIZE)
                val chunk = data.copyOfRange(offset, offset + length)

                var transferred = -1
                var attempt = 0

                while (attempt < MAX_RETRIES_PER_CHUNK) {
                    transferred = connection.bulkTransfer(outEndpoint, chunk, length, TIMEOUT_MS)
                    if (transferred > 0) {
                        break
                    }

                    if (!isDeviceStillConnected(device)) {
                        onResult(Result.failure(IllegalStateException("Kabel USB/OTG terlepas saat mencetak pada byte ke-$offset.")))
                        return
                    }

                    attempt++
                    onProgress("Printer sedang memproses baris... menunggu buffer ($attempt/$MAX_RETRIES_PER_CHUNK)")
                    try {
                        Thread.sleep(600)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                }

                if (transferred <= 0) {
                    onResult(Result.failure(IllegalStateException("Printer tidak merespons setelah menunggu (byte ke-$offset dari $total). Periksa lampu Pause/Paper Out.")))
                    return
                }

                offset += transferred
                val percent = ((offset.toLong() * 100L) / total.toLong()).toInt()
                onProgress("Mengirim data cetak ke LX-310... $percent%")
            }

            onResult(Result.success("Faktur berhasil dikirim ke printer (${total / 1024} KB)."))
        } catch (e: Exception) {
            onResult(Result.failure(e))
        } finally {
            try {
                connection.releaseInterface(usbInterface)
                connection.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun hasPrinterInterface(device: UsbDevice): Boolean {
        for (i in 0 until device.interfaceCount) {
            if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_PRINTER) {
                return true
            }
        }
        return false
    }

    private fun findBulkOutEndpoint(device: UsbDevice): Pair<UsbInterface, UsbEndpoint>? {
        for (i in 0 until device.interfaceCount) {
            val usbInterface = device.getInterface(i)
            for (j in 0 until usbInterface.endpointCount) {
                val endpoint = usbInterface.getEndpoint(j)
                if (endpoint.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                    endpoint.direction == UsbConstants.USB_DIR_OUT
                ) {
                    return Pair(usbInterface, endpoint)
                }
            }
        }
        return null
    }
}
