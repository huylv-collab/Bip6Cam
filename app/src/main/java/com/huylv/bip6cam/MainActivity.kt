package com.huylv.bip6cam

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import com.huylv.bip6cam.databinding.ActivityMainBinding
import java.text.SimpleDateFormat
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var httpServer: LocalHttpServer? = null

    private var currentMode = "PHOTO" // "PHOTO" hoặc "VIDEO"
    private var isFlashOn = false
    private var isRecording = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.all { it.value }) {
            startCamera()
            startServer()
        } else {
            Toast.makeText(this, "Cần cấp quyền Camera và Micro!", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnMode.setOnClickListener {
            setMode(if (currentMode == "PHOTO") "VIDEO" else "PHOTO")
        }
        binding.btnFlash.setOnClickListener {
            setFlash(!isFlashOn)
        }
        binding.btnShutter.setOnClickListener {
            triggerShutter()
        }

        if (allPermissionsGranted()) {
            startCamera()
            startServer()
        } else {
            permissionLauncher.launch(requiredPermissions())
        }
    }

    private fun requiredPermissions(): Array<String> {
        val list = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            list.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        return list.toTypedArray()
    }

    private fun allPermissionsGranted() = requiredPermissions().all {
        ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(binding.viewFinder.surfaceProvider)
            }

            imageCapture = ImageCapture.Builder()
                .setFlashMode(if (isFlashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF)
                .build()

            val recorder = Recorder.Builder()
                .setQualitySelector(QualitySelector.from(Quality.HD))
                .build()
            videoCapture = VideoCapture.withOutput(recorder)

            try {
                cameraProvider.unbindAll()
                camera = cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageCapture,
                    videoCapture
                )
                applyFlashState()
                updateUI()
            } catch (e: Exception) {
                Log.e("Bip6Cam", "Lỗi khởi động camera", e)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun startServer() {
        if (httpServer != null) return
        httpServer = LocalHttpServer(8080) { action ->
            runOnUiThread {
                when (action) {
                    "mode_photo" -> setMode("PHOTO")
                    "mode_video" -> setMode("VIDEO")
                    "flash_on" -> setFlash(true)
                    "flash_off" -> setFlash(false)
                    "shutter" -> triggerShutter()
                }
            }
            """{"ok":true,"mode":"$currentMode","flash":$isFlashOn,"recording":$isRecording}"""
        }
        try {
            httpServer?.start()
            updateUI()
        } catch (e: Exception) {
            Toast.makeText(this, "Lỗi mở cổng 8080: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun setMode(mode: String) {
        if (isRecording && mode == "PHOTO") {
            recording?.stop()
            recording = null
            isRecording = false
        }
        currentMode = mode
        applyFlashState()
        updateUI()
    }

    private fun setFlash(enabled: Boolean) {
        isFlashOn = enabled
        applyFlashState()
        updateUI()
    }

    private fun applyFlashState() {
        imageCapture?.flashMode = if (isFlashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
        camera?.cameraControl?.enableTorch(currentMode == "VIDEO" && isFlashOn)
    }

    private fun triggerShutter() {
        if (currentMode == "PHOTO") {
            takePhoto()
        } else {
            toggleRecording()
        }
    }

    private fun takePhoto() {
        val imgCap = imageCapture ?: return
        val name = "BIP6_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Bip6Cam")
            }
        }
        val outputOptions = ImageCapture.OutputFileOptions
            .Builder(contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
            .build()

        imgCap.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onError(exc: ImageCaptureException) {
                    Toast.makeText(this@MainActivity, "Lỗi chụp: ${exc.message}", Toast.LENGTH_SHORT).show()
                }
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    Toast.makeText(this@MainActivity, "Đã lưu ảnh: $name", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun toggleRecording() {
        val vidCap = videoCapture ?: return
        val curRecording = recording
        if (curRecording != null) {
            curRecording.stop()
            recording = null
            isRecording = false
            updateUI()
            return
        }

        val name = "BIP6_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Bip6Cam")
            }
        }
        val options = MediaStoreOutputOptions
            .Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(contentValues)
            .build()

        recording = vidCap.output
            .prepareRecording(this, options)
            .withAudioEnabled()
            .start(ContextCompat.getMainExecutor(this)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        isRecording = true
                        updateUI()
                    }
                    is VideoRecordEvent.Finalize -> {
                        isRecording = false
                        recording = null
                        updateUI()
                        if (!event.hasError()) {
                            Toast.makeText(this, "Đã lưu video: $name", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
    }

    private fun updateUI() {
        binding.btnMode.text = currentMode
        binding.btnFlash.text = if (isFlashOn) "FLASH ON" else "FLASH OFF"
        binding.btnShutter.text = when {
            currentMode == "PHOTO" -> "CHỤP"
            isRecording -> "DỪNG"
            else -> "QUAY"
        }
        binding.tvStatus.text = "Server: http://127.0.0.1:8080\nMode: $currentMode | Flash: ${if (isFlashOn) "ON" else "OFF"} | Rec: $isRecording"
    }

    override fun onDestroy() {
        super.onDestroy()
        httpServer?.stop()
        recording?.stop()
    }
}
