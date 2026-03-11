package com.lingyun.sensact.runtime.capability

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

interface RuntimeActivityProvider {
    fun currentActivity(): ComponentActivity?
}

class InMemoryRuntimeActivityProvider : RuntimeActivityProvider {
    private var activityRef: WeakReference<ComponentActivity>? = null

    override fun currentActivity(): ComponentActivity? = activityRef?.get()

    fun attach(activity: ComponentActivity) {
        activityRef = WeakReference(activity)
    }

    fun detach(activity: ComponentActivity) {
        if (activityRef?.get() == activity) {
            activityRef?.clear()
            activityRef = null
        }
    }
}

data class ScreenCaptureGrant(
    val resultCode: Int,
    val data: Intent,
)

interface ScreenCaptureAuthorizationStore {
    fun currentGrant(): ScreenCaptureGrant?
    fun updateGrant(resultCode: Int, data: Intent?)
    fun clear()
}

class InMemoryScreenCaptureAuthorizationStore : ScreenCaptureAuthorizationStore {
    private var current: ScreenCaptureGrant? = null

    override fun currentGrant(): ScreenCaptureGrant? = current

    override fun updateGrant(resultCode: Int, data: Intent?) {
        current = if (resultCode == Activity.RESULT_OK && data != null) {
            ScreenCaptureGrant(resultCode = resultCode, data = Intent(data))
        } else {
            null
        }
    }

    override fun clear() {
        current = null
    }
}

class AndroidPermissionMonitor(
    private val context: Context,
    private val screenCaptureAuthorizationStore: ScreenCaptureAuthorizationStore,
) : PermissionMonitor {

    private val delegate = MutablePermissionMonitor(evaluateState())

    override val state = delegate.state

    override fun currentState(): RuntimePermissionState = delegate.currentState()

    override fun blockedReasonFor(capabilityKey: String): String? = delegate.blockedReasonFor(capabilityKey)

    override fun refresh() {
        delegate.update(
            cameraGranted = hasPermission(Manifest.permission.CAMERA),
            contactsGranted = hasPermission(Manifest.permission.READ_CONTACTS),
            screenCaptureAuthorized = screenCaptureAuthorizationStore.currentGrant() != null,
        )
    }

    private fun evaluateState(): RuntimePermissionState = RuntimePermissionState(
        cameraGranted = hasPermission(Manifest.permission.CAMERA),
        contactsGranted = hasPermission(Manifest.permission.READ_CONTACTS),
        screenCaptureAuthorized = screenCaptureAuthorizationStore.currentGrant() != null,
    )

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}

class CacheRuntimeFileFactory(
    private val context: Context,
) : RuntimeFileFactory {
    override fun createTempImageFile(prefix: String, extension: String): File =
        File.createTempFile(prefix, ".$extension", context.cacheDir)
}

class AndroidContactLookupController(
    private val context: Context,
) : ContactLookupController {
    override suspend fun findContacts(query: String, limit: Int): List<ContactMatch> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val matches = linkedMapOf<Long, MutableContact>()
        resolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
            ),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$query%"),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
        )?.use { cursor ->
            while (cursor.moveToNext() && matches.size < limit) {
                val contactId = cursor.getLong(0)
                val displayName = cursor.getString(1) ?: continue
                val number = cursor.getString(2)?.trim().orEmpty()
                val entry = matches.getOrPut(contactId) { MutableContact(displayName) }
                if (number.isNotBlank() && number !in entry.phoneNumbers) {
                    entry.phoneNumbers += number
                }
            }
        }

        matches.values.map {
            ContactMatch(
                displayName = it.displayName,
                phoneNumbers = it.phoneNumbers.toList(),
            )
        }
    }

    private data class MutableContact(
        val displayName: String,
        val phoneNumbers: MutableList<String> = mutableListOf(),
    )
}

class AndroidCameraCaptureController(
    private val context: Context,
    private val activityProvider: RuntimeActivityProvider,
) : CameraCaptureController {
    override suspend fun capture(outputFile: File): CapturedImageMetadata = withContext(Dispatchers.Main) {
        val activity = requireNotNull(activityProvider.currentActivity()) {
            "Camera capture requires a foreground activity."
        }
        val cameraProvider = ProcessCameraProvider.getInstance(context).await(context)
        val imageCapture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()

        cameraProvider.unbindAll()
        cameraProvider.bindToLifecycle(activity, CameraSelector.DEFAULT_BACK_CAMERA, imageCapture)

        try {
            imageCapture.takePictureAwait(outputFile, activity)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(outputFile.absolutePath, bounds)
            CapturedImageMetadata(
                width = bounds.outWidth.takeIf { it > 0 },
                height = bounds.outHeight.takeIf { it > 0 },
            )
        } finally {
            cameraProvider.unbindAll()
        }
    }
}

class AndroidScreenCaptureController(
    private val context: Context,
    private val activityProvider: RuntimeActivityProvider,
    private val authorizationStore: ScreenCaptureAuthorizationStore,
) : ScreenCaptureController {

    override suspend fun capture(outputFile: File): CapturedImageMetadata = withContext(Dispatchers.Main) {
        requireNotNull(activityProvider.currentActivity()) {
            "Screen capture requires a foreground activity."
        }
        val grant = requireNotNull(authorizationStore.currentGrant()) {
            "Screen capture has not been authorized."
        }
        val metrics = context.resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val densityDpi = metrics.densityDpi
        val projectionManager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mediaProjection = requireNotNull(
            projectionManager.getMediaProjection(grant.resultCode, Intent(grant.data)),
        ) {
            "Unable to create MediaProjection from the stored authorization."
        }
        val imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        val virtualDisplay = requireNotNull(
            mediaProjection.createVirtualDisplay(
                "sensact-screen-capture",
                width,
                height,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.surface,
                null,
                null,
            ),
        ) {
            "Unable to create screenshot VirtualDisplay."
        }

        try {
            val bitmap = imageReader.awaitBitmap(width, height)
            FileOutputStream(outputFile).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            bitmap.recycle()
            CapturedImageMetadata(width = width, height = height)
        } finally {
            virtualDisplay.release()
            imageReader.close()
            mediaProjection.stop()
        }
    }
}

val runtimeCapabilityModule = module {
    single<ScreenCaptureAuthorizationStore> { InMemoryScreenCaptureAuthorizationStore() }
    single<PermissionMonitor> { AndroidPermissionMonitor(androidContext(), get()) }
    single<RuntimeFileFactory> { CacheRuntimeFileFactory(androidContext()) }
    single<ContactLookupController> { AndroidContactLookupController(androidContext()) }
    single<CameraCaptureController> { AndroidCameraCaptureController(androidContext(), get()) }
    single<ScreenCaptureController> { AndroidScreenCaptureController(androidContext(), get(), get()) }

    single { CameraCaptureHandler(get(), get(), get()) }
    single { FindContactHandler(get(), get()) }
    single { ScreenCaptureHandler(get(), get(), get()) }
    single<CapabilityRegistry> {
        DefaultCapabilityRegistry(
            handlerList = listOf(
                get<CameraCaptureHandler>(),
                get<FindContactHandler>(),
                get<ScreenCaptureHandler>(),
            ),
        )
    }
}

private suspend fun ListenableFuture<ProcessCameraProvider>.await(context: Context): ProcessCameraProvider =
    suspendCancellableCoroutine { continuation ->
        addListener(
            {
                runCatching { get() }
                    .onSuccess { continuation.resume(it) }
                    .onFailure { continuation.resumeWithException(it) }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

private suspend fun ImageCapture.takePictureAwait(outputFile: File, context: Context): Unit =
    suspendCancellableCoroutine { continuation ->
        val outputOptions = ImageCapture.OutputFileOptions.Builder(outputFile).build()
        takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    continuation.resume(Unit)
                }

                override fun onError(exception: ImageCaptureException) {
                    continuation.resumeWithException(exception)
                }
            },
        )
    }

private suspend fun ImageReader.awaitBitmap(width: Int, height: Int): Bitmap =
    suspendCancellableCoroutine { continuation ->
        val handler = Handler(Looper.getMainLooper())
        setOnImageAvailableListener({ reader ->
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            val plane = image.planes.first()
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * width
            val paddedBitmap = Bitmap.createBitmap(
                width + rowPadding / pixelStride,
                height,
                Bitmap.Config.ARGB_8888,
            )
            paddedBitmap.copyPixelsFromBuffer(buffer)
            image.close()
            val croppedBitmap = Bitmap.createBitmap(paddedBitmap, 0, 0, width, height)
            paddedBitmap.recycle()
            setOnImageAvailableListener(null, null)
            continuation.resume(croppedBitmap)
        }, handler)
    }
