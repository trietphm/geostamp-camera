package io.github.trietphm.geostamp

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min

object PhotoSaver {
    private const val ALBUM = "GeoStamp"

    /** Takes a picture and returns the raw frame plus how many degrees it must be rotated to be upright. */
    suspend fun capture(imageCapture: ImageCapture, executor: Executor): Pair<Bitmap, Int> =
        suspendCancellableCoroutine { cont ->
            imageCapture.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        val frame = image.toBitmap()
                        cont.resume(frame to image.imageInfo.rotationDegrees)
                    } catch (e: Throwable) {
                        cont.resumeWithException(e)
                    } finally {
                        image.close()
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    cont.resumeWithException(exception)
                }
            })
        }

    /** Rotates the frame upright and burns the stamp into its bottom-left corner. Recycles [frame]. */
    fun stamp(frame: Bitmap, rotationDegrees: Int, info: StampInfo): Bitmap {
        val sideways = rotationDegrees % 180 != 0
        val width = if (sideways) frame.height else frame.width
        val height = if (sideways) frame.width else frame.height

        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val matrix = Matrix().apply {
            postRotate(rotationDegrees.toFloat(), frame.width / 2f, frame.height / 2f)
            postTranslate((width - frame.width) / 2f, (height - frame.height) / 2f)
        }
        canvas.drawBitmap(frame, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        frame.recycle()

        // Size the stamp on the short side so portrait and landscape shots get the same stamp size.
        val reference = min(width, height)
        val stamp = StampRenderer.render(info, reference)
        val margin = StampRenderer.margin(reference)
        canvas.drawBitmap(stamp, margin, height - margin - stamp.height, null)
        stamp.recycle()
        return out
    }

    /** Writes a JPEG with GPS/time EXIF into Pictures/GeoStamp and returns its MediaStore uri. */
    fun save(context: Context, photo: Bitmap, info: StampInfo): Uri {
        val name = "IMG_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(info.time)) + ".jpg"

        // Encode to a temp file first so ExifInterface can edit it in place.
        val tmp = File(context.cacheDir, name)
        try {
            tmp.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            writeExif(tmp, info)

            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM")
                put(MediaStore.Images.Media.DATE_TAKEN, info.time)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = resolver.insert(collection, values) ?: error("Could not create a MediaStore entry")
            try {
                resolver.openOutputStream(uri).use { out ->
                    requireNotNull(out) { "Could not open $uri" }
                    tmp.inputStream().use { it.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            return uri
        } finally {
            tmp.delete()
        }
    }

    fun thumbnail(photo: Bitmap, size: Int = 160): Bitmap {
        val ratio = size.toFloat() / min(photo.width, photo.height)
        return Bitmap.createScaledBitmap(photo, (photo.width * ratio).toInt(), (photo.height * ratio).toInt(), true)
    }

    private fun writeExif(file: File, info: StampInfo) {
        val exif = ExifInterface(file)
        val exifTime = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(info.time))
        exif.setAttribute(ExifInterface.TAG_DATETIME, exifTime)
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exifTime)
        exif.setAttribute(ExifInterface.TAG_SOFTWARE, "GeoStamp Camera")
        info.location?.let { exif.setGpsInfo(it) }
        val description = listOfNotNull(info.note.trim().ifEmpty { null }, info.address).joinToString(" | ")
        if (description.isNotEmpty()) exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, description)
        exif.saveAttributes()
    }
}
