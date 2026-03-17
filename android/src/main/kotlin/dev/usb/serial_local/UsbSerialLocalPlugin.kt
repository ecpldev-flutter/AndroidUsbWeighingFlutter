package dev.usb.serial_local

import android.app.PendingIntent
import android.content.*
import android.hardware.usb.*
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.hoho.android.usbserial.driver.*
import io.flutter.embedding.engine.plugins.FlutterPlugin
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import kotlin.concurrent.thread

class UsbSerialLocalPlugin :
    FlutterPlugin,
    MethodChannel.MethodCallHandler,
    EventChannel.StreamHandler {

    companion object {
        private const val TAG = "UsbSerialLocal"
        private const val ACTION_USB_PERMISSION =
            "dev.usb.serial_local.USB_PERMISSION"
    }

    private lateinit var context: Context
    private lateinit var usbManager: UsbManager
    private lateinit var methodChannel: MethodChannel
    private lateinit var eventChannel: EventChannel

    private var serialPort: UsbSerialPort? = null
    private var readThread: Thread? = null
    private var eventSink: EventChannel.EventSink? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var permissionCallback: ((Boolean) -> Unit)? = null

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == ACTION_USB_PERMISSION) {
                val granted = intent.getBooleanExtra(
                    UsbManager.EXTRA_PERMISSION_GRANTED,
                    false
                )
                permissionCallback?.invoke(granted)
                permissionCallback = null
            }
        }
    }

    override fun onAttachedToEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        context = binding.applicationContext
        usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager

        methodChannel =
            MethodChannel(binding.binaryMessenger, "usb_serial_local")
        methodChannel.setMethodCallHandler(this)

        eventChannel =
            EventChannel(binding.binaryMessenger, "usb_serial_local_stream")
        eventChannel.setStreamHandler(this)

        context.registerReceiver(
            permissionReceiver,
            IntentFilter(ACTION_USB_PERMISSION)
        )
    }

    override fun onDetachedFromEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        try { context.unregisterReceiver(permissionReceiver) } catch (_: Exception) {}
        closeDevice()
    }

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {

            "listDevices" -> {
                val list = usbManager.deviceList.values.map {
                    mapOf(
                        "vendorId" to it.vendorId,
                        "productId" to it.productId,
                        "productName" to (it.productName ?: "Unknown"),
                        "deviceName" to it.deviceName
                    )
                }
                result.success(list)
            }

            "requestPermission" -> {
                val vid = call.argument<Int>("vid")
                val pid = call.argument<Int>("pid")

                val device = usbManager.deviceList.values.firstOrNull {
                    it.vendorId == vid && it.productId == pid
                }

                if (device == null) {
                    result.success(false)
                    return
                }

                if (usbManager.hasPermission(device)) {
                    result.success(true)
                    return
                }

                permissionCallback = { granted -> result.success(granted) }

                val intent = PendingIntent.getBroadcast(
                    context,
                    0,
                    Intent(ACTION_USB_PERMISSION),
                    PendingIntent.FLAG_IMMUTABLE
                )

                usbManager.requestPermission(device, intent)
            }

            "openUsbDevice" -> {
                val vid = call.argument<Int>("vid")
                val pid = call.argument<Int>("pid")
                result.success(openSerialDevice(vid, pid))
            }

            "closeDevice" -> {
                closeDevice()
                result.success(true)
            }

            else -> result.notImplemented()
        }
    }

    // ================= SERIAL OPEN (CRITICAL FIX) =================

    private fun openSerialDevice(vid: Int?, pid: Int?): Boolean {
        if (vid == null || pid == null) return false
        closeDevice()

        val drivers = UsbSerialProber
            .getDefaultProber()
            .findAllDrivers(usbManager)

        val driver = drivers.firstOrNull {
            it.device.vendorId == vid && it.device.productId == pid
        } ?: return false

        val connection = usbManager.openDevice(driver.device) ?: return false

        serialPort = driver.ports.first()
        serialPort?.open(connection)

        // 🔥 MOST WEIGHING SCALES USE THIS
        serialPort?.setParameters(
            9600, // baud rate
            8,
            UsbSerialPort.STOPBITS_1,
            UsbSerialPort.PARITY_NONE
        )

        serialPort?.dtr = true
        serialPort?.rts = true

        startReader()
        return true
    }

    private fun startReader() {
        readThread?.interrupt()
        readThread = thread {
            val buffer = ByteArray(64)
            while (!Thread.interrupted()) {
                try {
                    val len = serialPort?.read(buffer, 1000) ?: -1
                    if (len > 0) {
                        val data = buffer.copyOfRange(0, len)
                        mainHandler.post {
                            eventSink?.success(data)
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Read error: ${e.message}")
                    break
                }
            }
        }
    }

    private fun closeDevice() {
        try { serialPort?.close() } catch (_: Exception) {}
        serialPort = null
        readThread?.interrupt()
        readThread = null
    }

    override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
        eventSink = events
    }

    override fun onCancel(arguments: Any?) {
        eventSink = null
    }
}
