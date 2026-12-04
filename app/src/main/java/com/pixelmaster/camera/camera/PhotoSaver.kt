package com.pixelmaster.camera.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.media.Image
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.pixelmaster.camera.model.ColorGradingAdjustment
import com.pixelmaster.camera.model.MasterColorProfile
import com.pixelmaster.camera.model.SavedPhotoResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class PhotoSaver(private val context: Context) {

    companion object {
        private const val TAG = "PhotoSaver"
        private const val ALBUM_SUBDIR = "PixelMaster"
        private val EXIF_TAGS_TO_COPY = listOf(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
            ExifInterface.TAG_FLASH,
            ExifInterface.TAG_WHITE_BALANCE
        )
    }

    private fun timestampName(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())

    private fun insertPendingImage(displayName: String, mimeType: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/$ALBUM_SUBDIR")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return try {
            context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        } catch (e: Exception) {
            Log.e(TAG, "Failed creating MediaStore entry for $displayName", e)
            null
        }
    }

    suspend fun saveJpeg(
        jpegBytes: ByteArray,
        colorProfile: MasterColorProfile,
        grading: ColorGradingAdjustment,
        stem: String = "PM_${timestampName()}",
        isHardwareHdrR: Boolean = false
    ): SavedPhotoResult? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val displayName = "$stem.jpg"
        val uri = insertPendingImage(displayName, "image/jpeg") ?: return@withContext null

        try {
            if (colorProfile.isNeutralWith(grading)) {
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(jpegBytes)
                    out.flush()
                } ?: return@withContext null
            } else {
                val srcExif = if (!isHardwareHdrR) {
                    try {
                        ExifInterface(ByteArrayInputStream(jpegBytes))
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not parse source JPEG EXIF", e)
                        null
                    }
                } else null

                val decoded = decodeMutableBitmap(jpegBytes)
                if (decoded == null) {
                    resolver.openOutputStream(uri)?.use { out ->
                        out.write(jpegBytes)
                        out.flush()
                    } ?: return@withContext null
                } else {
                    try {
                        val grade = MasterColorMath.resolveGrade(colorProfile, grading)
                        val graded = MasterColorMath.applyGradeToBitmap(decoded, grade)
                        resolver.openOutputStream(uri)?.use { out ->
                            graded.compress(Bitmap.CompressFormat.JPEG, 96, out)
                            out.flush()
                        } ?: return@withContext null
                        if (graded !== decoded) graded.recycle()
                    } finally {
                        decoded.recycle()
                    }

                    if (srcExif != null && !isHardwareHdrR) {
                        copyExifToMediaStore(uri, srcExif)
                    }
                }
            }

            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            SavedPhotoResult(uri, displayName, if (isHardwareHdrR) "Ultra HDR" else "JPEG", isRaw = false)
        } catch (e: Exception) {
            Log.e(TAG, "Failed saving JPEG", e)
            try {
                resolver.delete(uri, null, null)
            } catch (_: Exception) {
            }
            null
        }
    }

    suspend fun saveComputedJpeg(
        bitmap: Bitmap,
        formatLabel: String,
        exposureTimeNs: Long?,
        iso: Int?,
        focalLengthMm: Float?,
        aperture: Float?,
        stem: String = "PM_${timestampName()}"
    ): SavedPhotoResult? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val displayName = "$stem.jpg"
        val uri = insertPendingImage(displayName, "image/jpeg") ?: run {
            recycleBitmapAndGainmap(bitmap)
            return@withContext null
        }

        val hasGainmap = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && bitmap.hasGainmap()
        try {
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 96, out)
                out.flush()
            } ?: return@withContext null

            // Avoid mutating MPF secondary Gainmap offsets on Ultra HDR JPEGs via ExifInterface rewrite
            if (!hasGainmap) {
                writeComputedExif(uri, exposureTimeNs, iso, focalLengthMm, aperture)
            }

            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            SavedPhotoResult(
                uri = uri,
                displayName = displayName,
                formatLabel = if (hasGainmap) "$formatLabel · HDR" else formatLabel,
                isRaw = false
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed saving computed JPEG", e)
            try {
                resolver.delete(uri, null, null)
            } catch (_: Exception) {
            }
            null
        } finally {
            recycleBitmapAndGainmap(bitmap)
        }
    }

    suspend fun saveDng(
        rawImage: Image,
        characteristics: CameraCharacteristics,
        captureResult: TotalCaptureResult,
        exifOrientation: Int,
        stem: String = "PM_${timestampName()}"
    ): SavedPhotoResult? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val displayName = "$stem.dng"
        val uri = insertPendingImage(displayName, "image/x-adobe-dng") ?: run {
            rawImage.close()
            return@withContext null
        }

        try {
            DngCreator(characteristics, captureResult).use { dng ->
                dng.setOrientation(exifOrientation)
                dng.setDescription("MasterCam RAW")
                resolver.openOutputStream(uri)?.use { out ->
                    dng.writeImage(out, rawImage)
                    out.flush()
                } ?: return@withContext null
            }

            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            SavedPhotoResult(uri, displayName, "DNG", isRaw = true)
        } catch (e: Exception) {
            Log.e(TAG, "Failed writing DNG file", e)
            try {
                resolver.delete(uri, null, null)
            } catch (_: Exception) {
            }
            null
        } finally {
            try {
                rawImage.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun decodeMutableBitmap(jpegBytes: ByteArray): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inMutable = true
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return try {
            BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, opts)
        } catch (oom: OutOfMemoryError) {
            Log.w(TAG, "OOM decoding full-res JPEG, retrying at 1/2 scale", oom)
            opts.inSampleSize = 2
            try {
                BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, opts)
            } catch (_: OutOfMemoryError) {
                null
            }
        }
    }

    private fun copyExifToMediaStore(uri: Uri, src: ExifInterface) {
        try {
            context.contentResolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                val dst = ExifInterface(pfd.fileDescriptor)
                EXIF_TAGS_TO_COPY.forEach { tag ->
                    src.getAttribute(tag)?.let { dst.setAttribute(tag, it) }
                }
                dst.saveAttributes()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to copy EXIF tags to graded JPEG", e)
        }
    }

    private fun writeComputedExif(
        uri: Uri,
        exposureTimeNs: Long?,
        iso: Int?,
        focalLengthMm: Float?,
        aperture: Float?
    ) {
        try {
            context.contentResolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                val exif = ExifInterface(pfd.fileDescriptor)
                val now = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date())
                exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                exif.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
                exif.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
                exif.setAttribute(ExifInterface.TAG_DATETIME, now)
                exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, now)
                exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, now)
                exposureTimeNs?.let {
                    exif.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, String.format(Locale.US, "%.6f", it / 1_000_000_000.0))
                }
                iso?.let { exif.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, it.toString()) }
                focalLengthMm?.let {
                    exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "${(it * 100f).roundToInt()}/100")
                }
                aperture?.let {
                    exif.setAttribute(ExifInterface.TAG_F_NUMBER, String.format(Locale.US, "%.2f", it))
                }
                exif.saveAttributes()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to write computed EXIF metadata", e)
        }
    }

    private fun recycleBitmapAndGainmap(bitmap: Bitmap) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && bitmap.hasGainmap()) {
            bitmap.gainmap?.gainmapContents?.let { gm ->
                if (!gm.isRecycled) gm.recycle()
            }
        }
        if (!bitmap.isRecycled) bitmap.recycle()
    }
}
