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
import java.util.concurrent.atomic.AtomicBoolean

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
     * 完整双向 USB 打印传输：
     * 1. 占用标准打印机接口并激活 alt-setting (setInterface)
     * 2. 读取 USB Printer Class GET_PORT_STATUS
     * 3. 开启独立 BULK IN 回传读取线程，实时排空佳能 iP2700/iP2780 的 IVEC 握手应答（防止双向管道阻塞）
     * 4. 以 4 KB 分块稳定发送全部光栅数据
     * 5. 发送完毕后保持连接 1.5 秒继续排空 EndJob 应答，再释放接口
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

        val stopReader = AtomicBoolean(false)
        val replySb = StringBuilder()
        var backTotal = 0
        var readerThread: Thread? = null

        return try {
            if (!conn.claimInterface(eps.intf, true)) {
                return Result.failure(IllegalStateException("占用 USB 接口失败 (if=${eps.intf.id})"))
            }
            runCatching { conn.setInterface(eps.intf) }

            // USB Printer Class GET_PORT_STATUS (bmRequestType=0xA1, bRequest=0x01)
            val statusBuf = ByteArray(1)
            val stRet = runCatching {
                conn.controlTransfer(0xA1, 0x01, 0, eps.intf.id, statusBuf, 1, 1500)
            }.getOrDefault(-1)
            val portStatus = if (stRet == 1) (statusBuf[0].toInt() and 0xFF) else -1

            // 开启并发 BULK IN 读取线程，持续排空佳能打印机的 IVEC 状态与握手应答
            val inEp = eps.epIn
            if (inEp != null) {
                readerThread = Thread({
                    val inBuf = ByteArray(512)
                    while (!stopReader.get()) {
                        val n = runCatching { conn.bulkTransfer(inEp, inBuf, inBuf.size, 250) }.getOrDefault(-1)
                        if (n > 0) {
                            backTotal += n
                            if (replySb.length < 256) {
                                val txt = String(inBuf, 0, n, Charsets.US_ASCII)
                                    .replace(Regex("[^\\x20-\\x7E]"), " ")
                                    .trim()
                                if (txt.isNotEmpty()) {
                                    synchronized(replySb) {
                                        if (replySb.length < 256) replySb.append(txt).append(' ')
                                    }
                                }
                            }
                        } else {
                            try { Thread.sleep(30L) } catch (_: InterruptedException) { break }
                        }
                    }
                }, "CanonUsb-BulkIn").apply {
                    isDaemon = true
                    start()
                }
            }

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

            // 发送完 EndJob 后留 1.5 秒让打印机完成握手与进纸缓冲，避免立刻 close 打断任务
            try { Thread.sleep(1500L) } catch (_: InterruptedException) {}
            stopReader.set()
            readerThread?.join(500L)

            val snippet = synchronized(replySb) {
                replySb.toString().replace(Regex("\\s+"), " ").trim().take(80)
            }
            Result.success(UsbSendResult(sent, portStatus, backTotal, snippet))
        } catch (e: Throwable) {
            Result.failure(e)
        } finally {
            stopReader.set()
            runCatching { readerThread?.join(300L) }
            runCatching { conn.releaseInterface(eps.intf) }
            runCatching { conn.close() }
        }
    }
}
