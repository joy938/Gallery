package com.joy.gallery

import android.app.Activity
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class EditorActivity : Activity() {

    private companion object {
        const val FILTER_ORIG = 0
        const val FILTER_BW = 1
        const val FILTER_WARM = 2
        const val FILTER_VIVID = 3
        const val FILTER_COOL = 4
    }

    private lateinit var palette: AppPalette
    private var sourceBitmap: Bitmap? = null
    private var previewBitmap: Bitmap? = null
    private var filterMode = FILTER_ORIG
    private var cropMode = 0 // 0=Off, 1=Square 1:1, 2=4:3, 3=16:9

    private lateinit var previewImg: ImageView
    private lateinit var filterBtn: TextView
    private lateinit var cropBtn: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        val isDark = GalleryStore.isDarkTheme(this)
        setTheme(
            if (isDark) android.R.style.Theme_DeviceDefault_NoActionBar
            else android.R.style.Theme_DeviceDefault_Light_NoActionBar
        )
        super.onCreate(savedInstanceState)
        palette = ThemeHelper.palette(isDark)

        val uriStr = intent.getStringExtra("uri")
        if (uriStr == null) {
            finish()
            return
        }

        buildUi()
        Thread {
            val bmp = decodeForEdit(Uri.parse(uriStr), 1600)
            runOnUiThread {
                if (bmp == null) {
                    Toast.makeText(this, "Cannot open image for editing", Toast.LENGTH_SHORT).show()
                    finish()
                } else {
                    sourceBitmap = bmp
                    renderPreview()
                }
            }
        }.start()
    }

    private fun d(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        window.statusBarColor = palette.bg
        window.navigationBarColor = palette.bg

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(d(14), d(12), d(14), d(10))
            setBackgroundColor(palette.surface)
        }
        val cancelBtn = TextView(this).apply {
            text = "Cancel"
            textSize = 15f
            setTextColor(palette.textSecondary)
            setOnClickListener { finish() }
        }
        val title = TextView(this).apply {
            text = "Edit Photo"
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(palette.textPrimary)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val saveBtn = TextView(this).apply {
            text = "Save Copy"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(d(14), d(7), d(14), d(7))
            background = ThemeHelper.roundRect(palette.chipActiveBg, d(12).toFloat())
            setOnClickListener { saveEditedCopy() }
        }
        topBar.addView(cancelBtn)
        topBar.addView(title)
        topBar.addView(saveBtn)
        root.addView(topBar)

        val canvasBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setPadding(d(12), d(12), d(12), d(12))
        }
        previewImg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        canvasBox.addView(previewImg)
        root.addView(canvasBox)

        val toolBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(d(10), d(12), d(10), d(16))
            setBackgroundColor(palette.surface)
        }

        fun toolPill(label: String, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.textPrimary)
                gravity = Gravity.CENTER
                setPadding(d(12), d(10), d(12), d(10))
                background = ThemeHelper.roundRect(palette.surfaceElevated, d(14).toFloat(), palette.border, d(1))
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                lp.setMargins(d(4), 0, d(4), 0)
                layoutParams = lp
                setOnClickListener { onClick() }
            }
        }

        toolBar.addView(toolPill("↻ Rotate") { rotate90() })
        toolBar.addView(toolPill("⇄ Flip") { flipHorizontal() })
        cropBtn = toolPill("✂️ Crop: Off") { cycleCrop() }
        toolBar.addView(cropBtn)
        filterBtn = toolPill("🎨 Orig") { cycleFilter() }
        toolBar.addView(filterBtn)
        root.addView(toolBar)

        setContentView(root)
    }

    private fun decodeForEdit(uri: Uri, maxDim: Int): Bitmap? {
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

    private fun rotate90() {
        val src = sourceBitmap ?: return
        val m = Matrix().apply { postRotate(90f) }
        sourceBitmap = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        renderPreview()
    }

    private fun flipHorizontal() {
        val src = sourceBitmap ?: return
        val m = Matrix().apply { postScale(-1f, 1f, src.width / 2f, src.height / 2f) }
        sourceBitmap = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        renderPreview()
    }

    private fun cycleCrop() {
        cropMode = (cropMode + 1) % 4
        cropBtn.text = when (cropMode) {
            1 -> "✂️ 1:1"
            2 -> "✂️ 4:3"
            3 -> "✂️ 16:9"
            else -> "✂️ Off"
        }
        renderPreview()
    }

    private fun cycleFilter() {
        filterMode = (filterMode + 1) % 5
        filterBtn.text = when (filterMode) {
            FILTER_BW -> "🎨 B&W"
            FILTER_WARM -> "🎨 Warm"
            FILTER_VIVID -> "🎨 Vivid"
            FILTER_COOL -> "🎨 Cool"
            else -> "🎨 Orig"
        }
        renderPreview()
    }

    private fun buildCroppedAndFiltered(src: Bitmap): Bitmap {
        var cropped = src
        if (cropMode != 0) {
            val targetRatio = when (cropMode) {
                1 -> 1f
                2 -> 4f / 3f
                else -> 16f / 9f
            }
            val curRatio = src.width.toFloat() / src.height.toFloat()
            val newW: Int
            val newH: Int
            if (curRatio > targetRatio) {
                newH = src.height
                newW = (newH * targetRatio).toInt().coerceIn(1, src.width)
            } else {
                newW = src.width
                newH = (newW / targetRatio).toInt().coerceIn(1, src.height)
            }
            val x = ((src.width - newW) / 2).coerceAtLeast(0)
            val y = ((src.height - newH) / 2).coerceAtLeast(0)
            cropped = Bitmap.createBitmap(src, x, y, newW, newH)
        }

        if (filterMode == FILTER_ORIG) return cropped

        val out = Bitmap.createBitmap(cropped.width, cropped.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint()
        val cm = ColorMatrix()
        when (filterMode) {
            FILTER_BW -> cm.setSaturation(0f)
            FILTER_WARM -> cm.setScale(1.12f, 1.02f, 0.88f, 1f)
            FILTER_VIVID -> {
                cm.setSaturation(1.45f)
                val contrast = ColorMatrix(
                    floatArrayOf(
                        1.1f, 0f, 0f, 0f, -10f,
                        0f, 1.1f, 0f, 0f, -10f,
                        0f, 0f, 1.1f, 0f, -10f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                cm.postConcat(contrast)
            }
            FILTER_COOL -> cm.setScale(0.90f, 1.02f, 1.15f, 1f)
        }
        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(cropped, 0f, 0f, paint)
        return out
    }

    private fun renderPreview() {
        val src = sourceBitmap ?: return
        val result = buildCroppedAndFiltered(src)
        previewBitmap = result
        previewImg.setImageBitmap(result)
    }

    private fun saveEditedCopy() {
        val bmp = previewBitmap ?: return
        val base = (intent.getStringExtra("name") ?: "Photo").substringBeforeLast(".")
        val outName = "${base}_edit_${System.currentTimeMillis() % 10000}.jpg"

        Thread {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, outName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Gallery")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    contentResolver.update(uri, values, null, null)
                    runOnUiThread {
                        setResult(RESULT_OK)
                        finish()
                    }
                } else {
                    runOnUiThread {
                        Toast.makeText(this, "Could not save photo", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Save failed", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }
}
