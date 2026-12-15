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

data class UsbSendResult(
    val bytesSent: Long,
    val portStatus: Int,
    val backChannelBytes: Int,
    val replySummary: String
)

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

    private data class PrinterEndpoints(
        val intf: UsbInterface,
        val epOut: UsbEndpoint,
        val epIn: UsbEndpoint?
    )

    private fun findPrinterEndpoints(device: UsbDevice): PrinterEndpoints? {
        for (pass in 0..1) {
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (pass == 0 && intf.interfaceClass != UsbConstants.USB_CLASS_PRINTER) continue
                var outEp: UsbEndpoint? = null
                var inEp: UsbEndpoint? = null
                for (e in 0 until intf.endpointCount) {
                    val ep = intf.getEndpoint(e)
                    if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                        if (ep.direction == UsbConstants.USB_DIR_OUT && outEp == null) outEp = ep
                        if (ep.direction == UsbConstants.USB_DIR_IN && inEp == null) inEp = ep
                    }
                }
                if (outEp != null) return PrinterEndpoints(intf, outEp, inEp)
            }
        }
        return null
    }

    /**
     * 单线程顺序双向 USB 传输（彻底避免 Android 多线程并发 bulkTransfer 冲突与 setInterface 触发端点翻转）：
     * 1. claimInterface(intf, true)
     * 2. 读取 GET_PORT_STATUS 并先排空 BULK IN 旧缓冲
     * 3. 4 KB 分块顺序稳定发送全部光栅数据
     * 4. 发送完毕后顺序排空 BULK IN 应答约 1.2 秒，让佳能打印机完成 EndJob 握手
     */
    fun sendFileToPrinter(
        context: Context,
        device: UsbDevice,
        prnFile: File,
        onProgress: (Int) -> Unit
    ): Result<UsbSendResult> {
        val um = context.getSystemService(Context.USB_SERVICE) as? UsbManager
            ?: return Result.failure(IllegalStateException("USB 服务不可用"))
        if (!hasPermission(context, device)) {
            return Result.failure(IllegalStateException("尚未获得 USB 权限"))
        }

        val eps = findPrinterEndpoints(device)
            ?: return Result.failure(IllegalStateException("未找到打印机 BULK OUT 端点"))

        val conn = runCatching { um.openDevice(device) }.getOrNull()
            ?: return Result.failure(IllegalStateException("无法打开 USB 打印机连接"))

        return try {
            if (!conn.claimInterface(eps.intf, true)) {
                return Result.failure(IllegalStateException("占用 USB 接口失败 (if=${eps.intf.id})"))
            }

            // 读取 USB Printer Class GET_PORT_STATUS
            val statusBuf = ByteArray(1)
            val stRet = runCatching {
                conn.controlTransfer(0xA1, 0x01, 0, eps.intf.id, statusBuf, 1, 1000)
            }.getOrDefault(-1)
            val portStatus = if (stRet == 1) (statusBuf[0].toInt() and 0xFF) else -1

            val inEp = eps.epIn
            val inBuf = ByteArray(512)
            var backTotal = 0
            val replySb = StringBuilder()

            fun drainOnce(timeoutMs: Int) {
                if (inEp == null) return
                val n = runCatching { conn.bulkTransfer(inEp, inBuf, inBuf.size, timeoutMs) }.getOrDefault(-1)
                if (n > 0) {
                    backTotal += n
                    if (replySb.length < 160) {
                        val txt = String(inBuf, 0, n, Charsets.US_ASCII)
                            .map { ch -> if (ch in ' '..'~') ch else ' ' }
                            .joinToString("")
                            .trim()
                        if (txt.isNotEmpty()) replySb.append(txt).append(' ')
                    }
                }
            }

            // 发送前先快速排空旧的回传缓冲
            drainOnce(120)

            val total = prnFile.length().coerceAtLeast(1L)
            var sent = 0L
            val buf = ByteArray(4 * 1024)
            FileInputStream(prnFile).use { fis ->
                while (true) {
                    val read = fis.read(buf)
                    if (read <= 0) break
                    var off = 0
                    while (off < read) {
                        val chunkLen = read - off
                        val chunk = if (off == 0 && chunkLen == buf.size) buf else buf.copyOfRange(off, read)
                        val n = conn.bulkTransfer(eps.epOut, chunk, chunkLen, 25_000)
                        if (n <= 0) {
                            return Result.failure(IllegalStateException("USB 传输中断 (sent=$sent/$total, ret=$n)"))
                        }
                        off += n
                        sent += n
                    }
                    onProgress(((sent * 100L) / total).toInt().coerceIn(0, 100))
                }
            }

            // 发送完 EndJob 后顺序排空打印机应答，留足缓冲时间再释放接口
            for (k in 0 until 6) {
                drainOnce(200)
            }

            val snippet = replySb.toString().trim().take(80)
            Result.success(UsbSendResult(sent, portStatus, backTotal, snippet))
        } catch (e: Throwable) {
            Result.failure(e)
        } finally {
            runCatching { conn.releaseInterface(eps.intf) }
            runCatching { conn.close() }
        }
    }
}
