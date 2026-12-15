package com.pockethub.print

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import java.io.File
import java.io.FileInputStream

object UsbPrinterManager {
    const val ACTION_USB_PERMISSION = "com.pockethub.print.USB_PERMISSION"
    private const val CANON_VENDOR_ID = 0x04A9 // 1193

    fun findPrinter(context: Context): UsbDevice? {
        return runCatching {
            val um = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return null
            val list = um.deviceList?.values ?: return null
            list.firstOrNull { it.vendorId == CANON_VENDOR_ID }
                ?: list.firstOrNull { dev ->
                    (0 until dev.interfaceCount).any { idx ->
                        dev.getInterface(idx).interfaceClass == UsbConstants.USB_CLASS_PRINTER
                    }
                }
        }.getOrNull()
    }

    fun hasPermission(context: Context, device: UsbDevice): Boolean {
        return runCatching {
            val um = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return false
            um.hasPermission(device)
        }.getOrDefault(false)
    }

    fun requestPermission(context: Context, device: UsbDevice) {
        runCatching {
            val um = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            // Android 14+ requires explicit package on FLAG_MUTABLE PendingIntent
            val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
            val pi = PendingIntent.getBroadcast(context, 0, intent, flags)
            um.requestPermission(device, pi)
        }
    }

    fun describeDevice(device: UsbDevice?): String {
        if (device == null) return "未检测到 USB 打印机"
        val name = runCatching { device.productName }.getOrNull() ?: "Canon USB 打印机"
        return "$name (VID:${device.vendorId} PID:${device.productId})"
    }

    private fun findPrinterBulkOut(device: UsbDevice): Pair<UsbInterface, UsbEndpoint>? {
        // 优先匹配标准 USB_CLASS_PRINTER (class 7) 接口，避免误发到多功能机的扫描/控制接口
        for (pass in 0..1) {
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (pass == 0 && intf.interfaceClass != UsbConstants.USB_CLASS_PRINTER) continue
                for (e in 0 until intf.endpointCount) {
                    val ep = intf.getEndpoint(e)
                    if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK && ep.direction == UsbConstants.USB_DIR_OUT) {
                        return intf to ep
                    }
                }
            }
        }
        return null
    }

    fun sendFileToPrinter(
        context: Context,
        device: UsbDevice,
        prnFile: File,
        onProgress: (Int) -> Unit
    ): Result<Long> {
        val um = context.getSystemService(Context.USB_SERVICE) as? UsbManager
            ?: return Result.failure(IllegalStateException("USB 服务不可用"))
        if (!hasPermission(context, device)) {
            return Result.failure(IllegalStateException("尚未获得 USB 权限"))
        }

        val pair = findPrinterBulkOut(device)
            ?: return Result.failure(IllegalStateException("未找到打印机 BULK OUT 端点"))
        val intf = pair.first
        val epOut = pair.second

        val conn = runCatching { um.openDevice(device) }.getOrNull()
            ?: return Result.failure(IllegalStateException("无法打开 USB 打印机连接"))

        return try {
            if (!conn.claimInterface(intf, true)) {
                return Result.failure(IllegalStateException("占用 USB 接口失败 (if=${intf.id})"))
            }
            val total = prnFile.length().coerceAtLeast(1L)
            var sent = 0L
            val buf = ByteArray(16 * 1024)
            FileInputStream(prnFile).use { fis ->
                while (true) {
                    val read = fis.read(buf)
                    if (read <= 0) break
                    var off = 0
                    while (off < read) {
                        val chunkLen = read - off
                        val chunk = if (off == 0 && chunkLen == buf.size) buf else buf.copyOfRange(off, read)
                        val n = conn.bulkTransfer(epOut, chunk, chunkLen, 20_000)
                        if (n <= 0) {
                            return Result.failure(IllegalStateException("USB 传输中断 (sent=$sent/$total, ret=$n)"))
                        }
                        off += n
                        sent += n
                    }
                    onProgress(((sent * 100L) / total).toInt().coerceIn(0, 100))
                }
            }
            Result.success(sent)
        } catch (e: Throwable) {
            Result.failure(e)
        } finally {
            runCatching { conn.releaseInterface(intf) }
            runCatching { conn.close() }
        }
    }
}
