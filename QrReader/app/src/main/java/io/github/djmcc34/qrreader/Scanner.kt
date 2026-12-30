package io.github.djmcc34.qrreader

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Surface

// shortcut: 640x480 frames; if small or dense codes fail, decode 1600x1200 (slower on this phone).
const val FRAME_WIDTH = 640
const val FRAME_HEIGHT = 480

/** Runs the camera: shows it on [start]'s surface and reports the text of any QR code it sees. */
class Scanner(context: Context, private val onText: (String) -> Unit, private val onError: () -> Unit) {
    private class Run {
        val reader: ImageReader = ImageReader.newInstance(FRAME_WIDTH, FRAME_HEIGHT, ImageFormat.YUV_420_888, 2)
        var camera: CameraDevice? = null
    }

    private val manager = context.getSystemService(CameraManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("scan").apply { start() }
    private val worker = Handler(thread.looper)
    private var run: Run? = null

    @SuppressLint("MissingPermission") // the activity only starts us once it is granted
    fun start(preview: Surface) {
        if (run != null) return
        val r = Run().also { run = it }
        var bytes = ByteArray(0)
        r.reader.setOnImageAvailableListener({ reader ->
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            val text = image.use {
                val plane = it.planes[0]
                val size = plane.rowStride * it.height
                if (bytes.size != size) bytes = ByteArray(size)
                plane.buffer.get(bytes, 0, plane.buffer.remaining()) // the last row may be short
                readQr(bytes, plane.rowStride, it.width, it.height)
            }
            if (!text.isNullOrEmpty()) main.post { if (run === r) onText(text) }
        }, worker)
        try {
            manager.openCamera(manager.cameraIdList.first(), object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (run !== r) return camera.close() // stopped while it was opening
                    r.camera = camera
                    try {
                        capture(camera, preview, r)
                    } catch (e: Exception) {
                        fail(r)
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    fail(r)
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    fail(r)
                }
            }, main)
        } catch (e: Exception) {
            fail(r)
        }
    }

    private fun capture(camera: CameraDevice, preview: Surface, r: Run) {
        val callback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (run !== r) return
                try {
                    val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                    request.addTarget(preview)
                    request.addTarget(r.reader.surface)
                    session.setRepeatingRequest(request.build(), null, main)
                } catch (e: Exception) {
                    fail(r)
                }
            }

            override fun onConfigureFailed(session: CameraCaptureSession) = fail(r)
        }
        val outputs = listOf(OutputConfiguration(preview), OutputConfiguration(r.reader.surface))
        camera.createCaptureSession(
            SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, { main.post(it) }, callback),
        )
    }

    fun stop() {
        val r = run ?: return
        run = null
        r.camera?.close()
        worker.post { r.reader.close() } // only after any frame being read
    }

    fun release() {
        stop()
        thread.quitSafely()
    }

    private fun fail(r: Run) {
        if (run !== r) return
        stop()
        onError()
    }
}
