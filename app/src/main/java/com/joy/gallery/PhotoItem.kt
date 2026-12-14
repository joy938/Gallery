package com.joy.gallery

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

data class PhotoItem(
    val id: Long,
    val title: String,
    val displayName: String,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val width: Int,
    val height: Int,
    val folderName: String,
    val folderPath: String,
    val uri: Uri
)

data class AlbumGroup(
    val name: String,
    val path: String,
    val photos: List<PhotoItem>,
    val totalSizeBytes: Long
)

object PhotoRepo {
    fun loadAllPhotos(ctx: Context): List<PhotoItem> {
        val list = mutableListOf<PhotoItem>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.TITLE,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.DATA
        )
        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
        try {
            ctx.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.TITLE)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val wCol = cursor.getColumnIndex(MediaStore.Images.Media.WIDTH)
                val hCol = cursor.getColumnIndex(MediaStore.Images.Media.HEIGHT)
                val bucketCol = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                val dataCol = cursor.getColumnIndex(MediaStore.Images.Media.DATA)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol) ?: "Photo"
                    val name = cursor.getString(nameCol) ?: title
                    val size = cursor.getLong(sizeCol)
                    val date = cursor.getLong(dateCol)
                    val w = if (wCol >= 0) cursor.getInt(wCol) else 0
                    val h = if (hCol >= 0) cursor.getInt(hCol) else 0
                    val bucket = if (bucketCol >= 0) cursor.getString(bucketCol) ?: "Internal" else "Internal"
                    val fullPath = if (dataCol >= 0) cursor.getString(dataCol) ?: "" else ""
                    val folderPath = if (fullPath.contains("/")) fullPath.substringBeforeLast("/") else bucket
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    if (size > 0) {
                        list.add(
                            PhotoItem(
                                id = id,
                                title = title,
                                displayName = name,
                                sizeBytes = size,
                                dateAddedSec = date,
                                width = w,
                                height = h,
                                folderName = bucket,
                                folderPath = folderPath,
                                uri = uri
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun formatSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format("%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format("%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format("%.2f GB", gb)
    }

    fun formatDate(sec: Long): String {
        if (sec <= 0L) return "Unknown"
        return SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(sec * 1000L))
    }
}

object PhotoThumbCache {
    private val cache = object : LruCache<Long, Bitmap>(96) {}
    private val executor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun load(ctx: Context, photo: PhotoItem, imageView: ImageView) {
        imageView.tag = photo.id
        val cached = cache.get(photo.id)
        if (cached != null) {
            imageView.setImageBitmap(cached)
            return
        }
        imageView.setImageDrawable(null)
        val appCtx = ctx.applicationContext
        executor.execute {
            val bmp = fetchThumb(appCtx, photo.uri)
            if (bmp != null) {
                cache.put(photo.id, bmp)
                mainHandler.post {
                    if (imageView.tag == photo.id) {
                        imageView.setImageBitmap(bmp)
                    }
                }
            }
        }
    }

    private fun fetchThumb(ctx: Context, uri: Uri): Bitmap? {
        try {
            return ctx.contentResolver.loadThumbnail(uri, Size(280, 280), null)
        } catch (_: Exception) {
        }
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            var sample = 1
            while (opts.outWidth / sample > 400 || opts.outHeight / sample > 400) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
        } catch (_: Exception) {
            null
        }
    }
}
