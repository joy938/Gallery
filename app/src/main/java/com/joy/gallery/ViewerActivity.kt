package com.joy.gallery

import android.app.Activity
import android.app.AlertDialog
import android.app.RecoverableSecurityException
import android.app.WallpaperManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.TextUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

class ViewerActivity : Activity() {

    private companion object {
        const val REQ_DELETE = 201
        const val REQ_RENAME = 202
        const val REQ_EDIT = 203
    }

    private var ids: LongArray = longArrayOf()
    private var uris: Array<String> = emptyArray()
    private var names: Array<String> = emptyArray()
    private var sizes: LongArray = longArrayOf()
    private var dates: LongArray = longArrayOf()
    private var dims: Array<String> = emptyArray()
    private var folders: Array<String> = emptyArray()
    private var currentIndex = 0
    private var isExternal = false

    private var barsVisible = true
    private var slideshowRunning = false
    private var pendingDeleteUri: Uri? = null
    private var pendingRenameUri: Uri? = null
    private var pendingRenameName: String? = null

    private lateinit var rootFrame: FrameLayout
    private lateinit var zoomView: ZoomImageView
    private lateinit var topBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var slideshowPill: TextView
    private lateinit var titleView: TextView
    private lateinit var favBtn: TextView

    private val handler = Handler(Looper.getMainLooper())
    private val slideTask = object : Runnable {
        override fun run() {
            if (!slideshowRunning || uris.size <= 1) {
                stopSlideshow()
                return
            }
            currentIndex = (currentIndex + 1) % uris.size
            loadCurrentPhoto()
            handler.postDelayed(this, 3500L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        parseIntent(intent)
        buildUi()
        loadCurrentPhoto()
        if (intent.getBooleanExtra("slideshow", false)) {
            startSlideshow()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseIntent(intent)
        loadCurrentPhoto()
    }

    private fun parseIntent(i: Intent) {
        if (Intent.ACTION_VIEW == i.action && i.data != null) {
            isExternal = true
            val uri = i.data!!
            ids = longArrayOf(-1L)
            uris = arrayOf(uri.toString())
            names = arrayOf(resolveDisplayName(uri))
            sizes = longArrayOf(0L)
            dates = longArrayOf(0L)
            dims = arrayOf("External")
            folders = arrayOf("External")
            currentIndex = 0
        } else {
            isExternal = false
            ids = i.getLongArrayExtra("ids") ?: longArrayOf()
            uris = i.getStringArrayExtra("uris") ?: emptyArray()
            names = i.getStringArrayExtra("names") ?: emptyArray()
            sizes = i.getLongArrayExtra("sizes") ?: longArrayOf()
            dates = i.getLongArrayExtra("dates") ?: longArrayOf()
            dims = i.getStringArrayExtra("dims") ?: emptyArray()
            folders = i.getStringArrayExtra("folders") ?: emptyArray()
            currentIndex = i.getIntExtra("index", 0).coerceIn(0, (uris.size - 1).coerceAtLeast(0))
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getString(0)
                    if (!n.isNullOrBlank()) return n
                }
            }
        } catch (_: Exception) {
        }
        return uri.lastPathSegment ?: "Photo"
    }

    private fun d(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        zoomView = ZoomImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            onSingleTap = {
                if (slideshowRunning) {
                    stopSlideshow()
                } else {
                    barsVisible = !barsVisible
                    val v = if (barsVisible) View.VISIBLE else View.GONE
                    topBar.visibility = v
                    bottomBar.visibility = v
                }
            }
            onSwipeStep = { step ->
                if (slideshowRunning) stopSlideshow()
                switchPhoto(step)
            }
        }
        rootFrame.addView(zoomView)

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(d(12), d(14), d(12), d(14))
            setBackgroundColor(Color.parseColor("#99000000"))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }

        fun topIcon(label: String, onClick: (View) -> Unit): TextView {
            return TextView(this).apply {
                text = label
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(d(10), d(6), d(10), d(6))
                background = ThemeHelper.roundRect(Color.parseColor("#33FFFFFF"), d(12).toFloat())
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.setMargins(d(6), 0, 0, 0)
                layoutParams = lp
                setOnClickListener(onClick)
            }
        }

        val backBtn = TextView(this).apply {
            text = "←"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(d(8), d(4), d(12), d(4))
            setOnClickListener { finish() }
        }
        titleView = TextView(this).apply {
            text = "Photo"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        favBtn = topIcon("🤍") {
            val id = ids.getOrNull(currentIndex) ?: -1L
            if (id >= 0L) {
                val added = GalleryStore.toggleFav(this, id)
                favBtn.text = if (added) "❤️" else "🤍"
            }
        }
        val infoBtn = topIcon("ⓘ") { showInfoDialog() }
        val moreBtn = topIcon("⋮") { v -> showMoreMenu(v) }

        topBar.addView(backBtn)
        topBar.addView(titleView)
        topBar.addView(favBtn)
        topBar.addView(infoBtn)
        topBar.addView(moreBtn)
        rootFrame.addView(topBar)

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(d(10), d(12), d(10), d(16))
            setBackgroundColor(Color.parseColor("#A6000000"))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }

        fun bottomBtn(label: String, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(d(12), d(9), d(12), d(9))
                background = ThemeHelper.roundRect(Color.parseColor("#2EFFFFFF"), d(12).toFloat())
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.setMargins(d(4), 0, d(4), 0)
                layoutParams = lp
                setOnClickListener { onClick() }
            }
        }

        bottomBar.addView(bottomBtn("◀") { switchPhoto(-1) })
        bottomBar.addView(bottomBtn("✏️ Edit") { openEditor() })
        bottomBar.addView(bottomBtn("↗ Share") { shareCurrent() })
        bottomBar.addView(bottomBtn("🗑") { confirmDelete() })
        bottomBar.addView(bottomBtn("▶") { switchPhoto(1) })
        rootFrame.addView(bottomBar)

        slideshowPill = TextView(this).apply {
            text = "⏸ Stop Slideshow"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(d(16), d(9), d(16), d(9))
            background = ThemeHelper.roundRect(Color.parseColor("#B3000000"), d(16).toFloat())
            visibility = View.GONE
            val lp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
            lp.setMargins(0, 0, 0, d(24))
            layoutParams = lp
            setOnClickListener { stopSlideshow() }
        }
        rootFrame.addView(slideshowPill)

        setContentView(rootFrame)
    }

    private fun startSlideshow() {
        if (uris.size <= 1) {
            Toast.makeText(this, "Need at least 2 photos for slideshow", Toast.LENGTH_SHORT).show()
            return
        }
        slideshowRunning = true
        barsVisible = false
        topBar.visibility = View.GONE
        bottomBar.visibility = View.GONE
        slideshowPill.visibility = View.VISIBLE
        handler.removeCallbacks(slideTask)
        handler.postDelayed(slideTask, 3500L)
    }

    private fun stopSlideshow() {
        slideshowRunning = false
        handler.removeCallbacks(slideTask)
        slideshowPill.visibility = View.GONE
        barsVisible = true
        topBar.visibility = View.VISIBLE
        bottomBar.visibility = View.VISIBLE
    }

    private fun loadCurrentPhoto() {
        val uriStr = uris.getOrNull(currentIndex) ?: return
        val uri = Uri.parse(uriStr)
        titleView.text = names.getOrNull(currentIndex) ?: "Photo"
        val id = ids.getOrNull(currentIndex) ?: -1L
        favBtn.visibility = if (id >= 0L) View.VISIBLE else View.GONE
        favBtn.text = if (id >= 0L && GalleryStore.isFav(this, id)) "❤️" else "🤍"

        Thread {
            val bmp = decodeScaledBitmap(uri, 2048)
            runOnUiThread {
                if (bmp != null) {
                    zoomView.setBitmap(bmp)
                } else {
                    Toast.makeText(this, "Cannot load photo", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun decodeScaledBitmap(uri: Uri, maxDim: Int): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            var sample = 1
            while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
        } catch (_: Exception) {
            null
        }
    }

    private fun switchPhoto(step: Int) {
        if (uris.size <= 1) return
        val next = currentIndex + step
        if (next !in uris.indices) {
            Toast.makeText(this, if (step > 0) "Last photo" else "First photo", Toast.LENGTH_SHORT).show()
            return
        }
        currentIndex = next
        loadCurrentPhoto()
    }

    private fun openEditor() {
        val uriStr = uris.getOrNull(currentIndex) ?: return
        val intent = Intent(this, EditorActivity::class.java).apply {
            putExtra("uri", uriStr)
            putExtra("name", names.getOrNull(currentIndex) ?: "Edited_Photo")
        }
        startActivityForResult(intent, REQ_EDIT)
    }

    private fun shareCurrent() {
        val uriStr = uris.getOrNull(currentIndex) ?: return
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, Uri.parse(uriStr))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(share, "Share Photo"))
    }

    private fun setAsWallpaper() {
        val uriStr = uris.getOrNull(currentIndex) ?: return
        Thread {
            try {
                val bmp = decodeScaledBitmap(Uri.parse(uriStr), 1920)
                if (bmp != null) {
                    WallpaperManager.getInstance(this).setBitmap(bmp)
                    runOnUiThread {
                        Toast.makeText(this, "Wallpaper updated!", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Failed to set wallpaper", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun showInfoDialog() {
        val name = names.getOrNull(currentIndex) ?: "Unknown"
        val folder = folders.getOrNull(currentIndex) ?: "Unknown"
        val dim = dims.getOrNull(currentIndex) ?: "Unknown"
        val sz = PhotoRepo.formatSize(sizes.getOrNull(currentIndex) ?: 0L)
        val dt = PhotoRepo.formatDate(dates.getOrNull(currentIndex) ?: 0L)
        AlertDialog.Builder(this)
            .setTitle("Photo Details")
            .setMessage("Name: $name\nAlbum: $folder\nResolution: $dim\nSize: $sz\nDate: $dt")
            .setPositiveButton("OK", null)
            .show()
    }

    private fun showMoreMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        val id = ids.getOrNull(currentIndex) ?: -1L
        menu.menu.add(0, 6, 1, "▶ Slideshow")
        if (!isExternal) {
            menu.menu.add(0, 1, 2, "Rename Photo")
            if (id >= 0L) {
                val isHidden = GalleryStore.isPhotoHidden(this, id)
                menu.menu.add(0, 7, 3, if (isHidden) "Unhide Photo" else "Hide Photo")
            }
        }
        menu.menu.add(0, 2, 4, "Set as Wallpaper")
        menu.menu.add(0, 3, 5, "Edit Photo")
        menu.menu.add(0, 4, 6, "Share Photo")
        if (!isExternal) {
            menu.menu.add(0, 5, 7, "Delete Photo")
        }
        menu.setOnMenuItemClickListener { m ->
            when (m.itemId) {
                1 -> showRenameDialog()
                2 -> setAsWallpaper()
                3 -> openEditor()
                4 -> shareCurrent()
                5 -> confirmDelete()
                6 -> startSlideshow()
                7 -> {
                    if (id >= 0L) {
                        if (GalleryStore.isPhotoHidden(this, id)) {
                            GalleryStore.unhidePhoto(this, id)
                            Toast.makeText(this, "Photo unhidden", Toast.LENGTH_SHORT).show()
                        } else {
                            GalleryStore.hidePhoto(this, id)
                            Toast.makeText(this, "Photo hidden", Toast.LENGTH_SHORT).show()
                            finish()
                        }
                    }
                }
            }
            true
        }
        menu.show()
    }

    private fun showRenameDialog() {
        val uriStr = uris.getOrNull(currentIndex) ?: return
        val uri = Uri.parse(uriStr)
        val curName = names.getOrNull(currentIndex) ?: "Photo.jpg"
        val ext = if (curName.contains(".")) "." + curName.substringAfterLast(".") else ".jpg"
        val base = if (curName.contains(".")) curName.substringBeforeLast(".") else curName

        val input = EditText(this).apply {
            setText(base)
            setSelection(base.length)
            setSingleLine(true)
            setPadding(d(16), d(12), d(16), d(12))
        }

        AlertDialog.Builder(this)
            .setTitle("Rename Photo")
            .setView(input)
            .setPositiveButton("Rename") { _, _ ->
                val raw = input.text.toString().trim().replace("/", "_")
                if (raw.isNotEmpty()) {
                    val finalName = if (raw.contains(".")) raw else raw + ext
                    performRename(uri, finalName)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun performRename(uri: Uri, newDisplayName: String) {
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, newDisplayName)
                put(MediaStore.Images.Media.TITLE, newDisplayName.substringBeforeLast("."))
            }
            val rows = contentResolver.update(uri, values, null, null)
            if (rows > 0) {
                names[currentIndex] = newDisplayName
                titleView.text = newDisplayName
                Toast.makeText(this, "Renamed to $newDisplayName", Toast.LENGTH_SHORT).show()
            }
        } catch (sec: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                pendingRenameUri = uri
                pendingRenameName = newDisplayName
                startIntentSenderForResult(sec.userAction.actionIntent.intentSender, REQ_RENAME, null, 0, 0, 0)
            } else {
                Toast.makeText(this, "Cannot rename photo", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Rename failed", Toast.LENGTH_SHORT).show()
        }
    }

    private fun confirmDelete() {
        if (isExternal) {
            Toast.makeText(this, "Cannot delete external photo", Toast.LENGTH_SHORT).show()
            return
        }
        val id = ids.getOrNull(currentIndex) ?: -1L
        val name = names.getOrNull(currentIndex) ?: "this photo"
        AlertDialog.Builder(this)
            .setTitle("Delete Photo?")
            .setMessage("Move '$name' to Trash or delete permanently?")
            .setPositiveButton("Move to Trash") { _, _ ->
                if (id >= 0L) {
                    GalleryStore.moveToTrash(this, id)
                    Toast.makeText(this, "Moved to Trash", Toast.LENGTH_SHORT).show()
                    finish()
                }
            }
            .setNegativeButton("Delete Permanently") { _, _ ->
                uris.getOrNull(currentIndex)?.let { performDelete(Uri.parse(it)) }
            }
            .setNeutralButton("Cancel", null)
            .show()
    }

    private fun performDelete(uri: Uri) {
        try {
            val rows = contentResolver.delete(uri, null, null)
            if (rows > 0) {
                Toast.makeText(this, "Photo deleted", Toast.LENGTH_SHORT).show()
                finish()
            }
        } catch (sec: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                pendingDeleteUri = uri
                startIntentSenderForResult(sec.userAction.actionIntent.intentSender, REQ_DELETE, null, 0, 0, 0)
            } else {
                Toast.makeText(this, "Cannot delete photo", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Delete failed", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_DELETE && resultCode == RESULT_OK) {
            pendingDeleteUri?.let { performDelete(it) }
            pendingDeleteUri = null
        } else if (requestCode == REQ_RENAME && resultCode == RESULT_OK) {
            val u = pendingRenameUri
            val n = pendingRenameName
            pendingRenameUri = null
            pendingRenameName = null
            if (u != null && n != null) performRename(u, n)
        } else if (requestCode == REQ_EDIT && resultCode == RESULT_OK) {
            Toast.makeText(this, "Edited copy saved to Gallery", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
    }

    class ZoomImageView(ctx: Context) : View(ctx) {
        var onSingleTap: (() -> Unit)? = null
        var onSwipeStep: ((Int) -> Unit)? = null

        private var bitmap: Bitmap? = null
        private val drawMatrix = Matrix()
        private var baseScale = 1f
        private var currentZoom = 1f
        private var panX = 0f
        private var panY = 0f

        private val scaleDetector = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val next = (currentZoom * detector.scaleFactor).coerceIn(1f, 5f)
                currentZoom = next
                if (currentZoom <= 1.01f) {
                    panX = 0f
                    panY = 0f
                }
                invalidate()
                return true
            }
        })

        private val gestureDetector = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onSingleTap?.invoke()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (currentZoom > 1.2f) {
                    currentZoom = 1f
                    panX = 0f
                    panY = 0f
                } else {
                    currentZoom = 2.5f
                }
                invalidate()
                return true
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float
            ): Boolean {
                if (currentZoom > 1.05f) {
                    panX -= distanceX
                    panY -= distanceY
                    clampPan()
                    invalidate()
                    return true
                }
                return false
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (currentZoom <= 1.05f && e1 != null) {
                    val dx = e2.x - e1.x
                    if (abs(dx) > 90 && abs(velocityX) > 250) {
                        onSwipeStep?.invoke(if (dx < 0) 1 else -1)
                        return true
                    }
                }
                return false
            }
        })

        fun setBitmap(bmp: Bitmap) {
            bitmap = bmp
            currentZoom = 1f
            panX = 0f
            panY = 0f
            invalidate()
        }

        private fun clampPan() {
            val bmp = bitmap ?: return
            val dispW = bmp.width * baseScale * currentZoom
            val dispH = bmp.height * baseScale * currentZoom
            val maxPanX = ((dispW - width) / 2f).coerceAtLeast(0f)
            val maxPanY = ((dispH - height) / 2f).coerceAtLeast(0f)
            panX = panX.coerceIn(-maxPanX, maxPanX)
            panY = panY.coerceIn(-maxPanY, maxPanY)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val bmp = bitmap ?: return
            if (width <= 0 || height <= 0) return

            baseScale = minOf(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
            val totalScale = baseScale * currentZoom
            val dx = (width - bmp.width * totalScale) / 2f + panX
            val dy = (height - bmp.height * totalScale) / 2f + panY

            drawMatrix.reset()
            drawMatrix.postScale(totalScale, totalScale)
            drawMatrix.postTranslate(dx, dy)
            canvas.drawBitmap(bmp, drawMatrix, null)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            scaleDetector.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)
            return true
        }
    }
}
