package com.joy.gallery

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

class EditorActivity : Activity() {

    private companion object {
        const val FILTER_ORIG = 0
        const val FILTER_BW = 1
        const val FILTER_WARM = 2
        const val FILTER_VIVID = 3
        const val FILTER_COOL = 4

        const val TOOL_NONE = 0
        const val TOOL_CROP = 1
        const val TOOL_ADJUST = 2
        const val TOOL_DRAW = 3
        const val TOOL_BLUR = 4
    }

    private lateinit var palette: AppPalette
    private var baseBitmap: Bitmap? = null
    private var filterMode = FILTER_ORIG
    private var brightness = 0f     // -80..+80
    private var contrast = 1f       // 0.6..1.5
    private var activeTool = TOOL_NONE
    private var activeColor = Color.parseColor("#EF4444")

    private lateinit var editorView: EditorCanvasView
    private lateinit var subPanel: LinearLayout
    private lateinit var filterBtn: TextView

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
                    baseBitmap = bmp
                    editorView.setBitmap(bmp)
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
        val undoBtn = TextView(this).apply {
            text = "↶ Undo"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(palette.textPrimary)
            setPadding(d(10), d(6), d(10), d(6))
            setOnClickListener { editorView.undoLastStroke() }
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
        topBar.addView(undoBtn)
        topBar.addView(saveBtn)
        root.addView(topBar)

        val canvasBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setPadding(d(8), d(8), d(8), d(8))
        }
        editorView = EditorCanvasView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        canvasBox.addView(editorView)
        root.addView(canvasBox)

        subPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(12), d(8), d(12), d(8))
            setBackgroundColor(palette.surfaceElevated)
            visibility = View.GONE
        }
        root.addView(subPanel)

        val toolBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(d(8), d(10), d(8), d(14))
            setBackgroundColor(palette.surface)
        }

        fun toolPill(label: String, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.textPrimary)
                gravity = Gravity.CENTER
                setPadding(d(6), d(9), d(6), d(9))
                background = ThemeHelper.roundRect(palette.surfaceElevated, d(12).toFloat(), palette.border, d(1))
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                lp.setMargins(d(3), 0, d(3), 0)
                layoutParams = lp
                setOnClickListener { onClick() }
            }
        }

        toolBar.addView(toolPill("✂️ Crop") { toggleTool(TOOL_CROP) })
        toolBar.addView(toolPill("↻ Rot") { rotate90() })
        toolBar.addView(toolPill("🎚 Adj") { toggleTool(TOOL_ADJUST) })
        toolBar.addView(toolPill("✏️ Draw") { toggleTool(TOOL_DRAW) })
        toolBar.addView(toolPill("💧 Blur") { toggleTool(TOOL_BLUR) })
        toolBar.addView(toolPill("Aa Text") { showAddTextDialog() })
        filterBtn = toolPill("🎨 Orig") { cycleFilter() }
        toolBar.addView(filterBtn)
        root.addView(toolBar)

        setContentView(root)
    }

    private fun toggleTool(tool: Int) {
        activeTool = if (activeTool == tool) TOOL_NONE else tool
        editorView.setMode(activeTool, activeColor)
        rebuildSubPanel()
    }

    private fun rebuildSubPanel() {
        subPanel.removeAllViews()
        when (activeTool) {
            TOOL_CROP -> {
                subPanel.visibility = View.VISIBLE
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                }
                fun cropChip(label: String, onClick: () -> Unit): TextView {
                    return TextView(this).apply {
                        text = label
                        textSize = 12f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(palette.textPrimary)
                        gravity = Gravity.CENTER
                        setPadding(d(10), d(7), d(10), d(7))
                        background = ThemeHelper.roundRect(palette.surface, d(10).toFloat(), palette.border, d(1))
                        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        lp.setMargins(d(4), 0, d(4), 0)
                        layoutParams = lp
                        setOnClickListener { onClick() }
                    }
                }
                row.addView(cropChip("Free") { editorView.setCropAspect(0f) })
                row.addView(cropChip("1:1") { editorView.setCropAspect(1f) })
                row.addView(cropChip("4:3") { editorView.setCropAspect(4f / 3f) })
                row.addView(cropChip("16:9") { editorView.setCropAspect(16f / 9f) })
                val applyBtn = TextView(this).apply {
                    text = "✓ Apply Crop"
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                    setPadding(d(12), d(7), d(12), d(7))
                    background = ThemeHelper.roundRect(palette.chipActiveBg, d(10).toFloat())
                    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    lp.setMargins(d(6), 0, 0, 0)
                    layoutParams = lp
                    setOnClickListener {
                        val cropped = editorView.applyCropToBitmap()
                        if (cropped != null) {
                            baseBitmap = cropped
                            editorView.setBitmap(cropped)
                            activeTool = TOOL_NONE
                            editorView.setMode(TOOL_NONE, activeColor)
                            rebuildSubPanel()
                        }
                    }
                }
                row.addView(applyBtn)
                subPanel.addView(row)
            }
            TOOL_ADJUST -> {
                subPanel.visibility = View.VISIBLE
                fun addSlider(label: String, maxVal: Int, initProgress: Int, onChange: (Int) -> Unit) {
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, d(2), 0, d(2))
                    }
                    val tv = TextView(this).apply {
                        text = label
                        textSize = 12f
                        setTextColor(palette.textPrimary)
                        layoutParams = LinearLayout.LayoutParams(d(76), ViewGroup.LayoutParams.WRAP_CONTENT)
                    }
                    val sb = SeekBar(this).apply {
                        max = maxVal
                        progress = initProgress
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                                if (fromUser) onChange(p)
                            }
                            override fun onStartTrackingTouch(s: SeekBar?) {}
                            override fun onStopTrackingTouch(s: SeekBar?) {}
                        })
                    }
                    row.addView(tv)
                    row.addView(sb)
                    subPanel.addView(row)
                }
                addSlider("Brightness", 160, (brightness + 80f).toInt()) { p ->
                    brightness = (p - 80).toFloat()
                    editorView.setColorParams(filterMode, brightness, contrast)
                }
                addSlider("Contrast", 90, ((contrast - 0.6f) * 100f).toInt()) { p ->
                    contrast = 0.6f + (p / 100f)
                    editorView.setColorParams(filterMode, brightness, contrast)
                }
            }
            TOOL_DRAW -> {
                subPanel.visibility = View.VISIBLE
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                }
                val colors = listOf(
                    Color.parseColor("#EF4444"),
                    Color.parseColor("#F59E0B"),
                    Color.parseColor("#10B981"),
                    Color.parseColor("#3B82F6"),
                    Color.WHITE,
                    Color.BLACK
                )
                for (c in colors) {
                    val dot = View(this).apply {
                        background = ThemeHelper.roundRect(c, d(14).toFloat(), Color.GRAY, d(2))
                        val lp = LinearLayout.LayoutParams(d(28), d(28))
                        lp.setMargins(d(6), 0, d(6), 0)
                        layoutParams = lp
                        setOnClickListener {
                            activeColor = c
                            editorView.setMode(TOOL_DRAW, activeColor)
                        }
                    }
                    row.addView(dot)
                }
                subPanel.addView(row)
            }
            TOOL_BLUR -> {
                subPanel.visibility = View.VISIBLE
                val hint = TextView(this).apply {
                    text = "Drag your finger over areas to pixelate / blur"
                    textSize = 12f
                    setTextColor(palette.textSecondary)
                    gravity = Gravity.CENTER
                }
                subPanel.addView(hint)
            }
            else -> subPanel.visibility = View.GONE
        }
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
        val src = editorView.renderFinalBitmap() ?: return
        val m = Matrix().apply { postRotate(90f) }
        val rot = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        baseBitmap = rot
        filterMode = FILTER_ORIG
        brightness = 0f
        contrast = 1f
        filterBtn.text = "🎨 Orig"
        editorView.setBitmap(rot)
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
        editorView.setColorParams(filterMode, brightness, contrast)
    }

    private fun showAddTextDialog() {
        val input = EditText(this).apply {
            hint = "Type text to place on photo..."
            setSingleLine(true)
            setPadding(d(16), d(12), d(16), d(12))
        }
        AlertDialog.Builder(this)
            .setTitle("Add Text")
            .setView(input)
            .setPositiveButton("Add") { _, _ ->
                val txt = input.text.toString().trim()
                if (txt.isNotEmpty()) {
                    editorView.addTextItem(txt, activeColor)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun saveEditedCopy() {
        val bmp = editorView.renderFinalBitmap() ?: return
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

    class EditorCanvasView(ctx: Context) : View(ctx) {
        data class DrawStroke(val path: Path, val color: Int, val isBlur: Boolean, val strokeWidth: Float)
        data class TextOverlay(val text: String, var xNorm: Float, var yNorm: Float, val color: Int)

        private var bitmap: Bitmap? = null
        private var mode = TOOL_NONE
        private var drawColor = Color.RED
        private var filterMode = FILTER_ORIG
        private var brightness = 0f
        private var contrast = 1f

        private val imgRect = RectF()
        private val cropRect = RectF()
        private var cropAspect = 0f
        private var dragHandle = -1 // 0=TL,1=TR,2=BL,3=BR,4=MOVE
        private var lastTouchX = 0f
        private var lastTouchY = 0f

        private val strokes = mutableListOf<DrawStroke>()
        private var currentStroke: DrawStroke? = null
        private val texts = mutableListOf<TextOverlay>()

        private val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val cropShadePaint = Paint().apply { color = Color.parseColor("#88000000") }
        private val cropBorderPaint = Paint().apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        private val handlePaint = Paint().apply { color = Color.parseColor("#38BDF8") }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }

        fun setBitmap(bmp: Bitmap) {
            bitmap = bmp
            strokes.clear()
            texts.clear()
            resetCropRect()
            invalidate()
        }

        fun setMode(newMode: Int, color: Int) {
            mode = newMode
            drawColor = color
            if (mode == TOOL_CROP && cropRect.isEmpty) {
                resetCropRect()
            }
            invalidate()
        }

        fun setColorParams(f: Int, b: Float, c: Float) {
            filterMode = f
            brightness = b
            contrast = c
            invalidate()
        }

        fun setCropAspect(aspect: Float) {
            cropAspect = aspect
            resetCropRect()
            invalidate()
        }

        fun addTextItem(text: String, color: Int) {
            texts.add(TextOverlay(text, 0.5f, 0.5f, color))
            invalidate()
        }

        fun undoLastStroke() {
            if (strokes.isNotEmpty()) {
                strokes.removeAt(strokes.size - 1)
                invalidate()
            } else if (texts.isNotEmpty()) {
                texts.removeAt(texts.size - 1)
                invalidate()
            }
        }

        private fun resetCropRect() {
            if (imgRect.isEmpty) return
            val padW = imgRect.width() * 0.1f
            val padH = imgRect.height() * 0.1f
            var l = imgRect.left + padW
            var t = imgRect.top + padH
            var r = imgRect.right - padW
            var b = imgRect.bottom - padH
            if (cropAspect > 0f) {
                val w = r - l
                val h = b - t
                if (w / h > cropAspect) {
                    val nw = h * cropAspect
                    val cx = (l + r) / 2f
                    l = cx - nw / 2f
                    r = cx + nw / 2f
                } else {
                    val nh = w / cropAspect
                    val cy = (t + b) / 2f
                    t = cy - nh / 2f
                    b = cy + nh / 2f
                }
            }
            cropRect.set(l, t, r, b)
        }

        private fun buildColorFilter(): ColorMatrixColorFilter? {
            if (filterMode == FILTER_ORIG && brightness == 0f && contrast == 1f) return null
            val cm = ColorMatrix()
            when (filterMode) {
                FILTER_BW -> cm.setSaturation(0f)
                FILTER_WARM -> cm.setScale(1.12f, 1.02f, 0.88f, 1f)
                FILTER_VIVID -> cm.setSaturation(1.45f)
                FILTER_COOL -> cm.setScale(0.90f, 1.02f, 1.15f, 1f)
            }
            val t = (1f - contrast) * 128f + brightness
            val adj = ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, t,
                    0f, contrast, 0f, 0f, t,
                    0f, 0f, contrast, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            cm.postConcat(adj)
            return ColorMatrixColorFilter(cm)
        }

        fun applyCropToBitmap(): Bitmap? {
            val bmp = renderFinalBitmap() ?: return null
            if (imgRect.isEmpty || cropRect.isEmpty) return bmp
            val scaleX = bmp.width / imgRect.width()
            val scaleY = bmp.height / imgRect.height()
            val x = ((cropRect.left - imgRect.left) * scaleX).toInt().coerceIn(0, bmp.width - 1)
            val y = ((cropRect.top - imgRect.top) * scaleY).toInt().coerceIn(0, bmp.height - 1)
            val w = (cropRect.width() * scaleX).toInt().coerceIn(10, bmp.width - x)
            val h = (cropRect.height() * scaleY).toInt().coerceIn(10, bmp.height - y)
            return Bitmap.createBitmap(bmp, x, y, w, h)
        }

        fun renderFinalBitmap(): Bitmap? {
            val bmp = bitmap ?: return null
            val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.colorFilter = buildColorFilter()
            canvas.drawBitmap(bmp, 0f, 0f, p)

            if (!imgRect.isEmpty) {
                val scale = bmp.width / imgRect.width()
                canvas.save()
                canvas.scale(scale, scale)
                canvas.translate(-imgRect.left, -imgRect.top)
                for (s in strokes) {
                    strokePaint.color = if (s.isBlur) Color.parseColor("#D98892A0") else s.color
                    strokePaint.strokeWidth = s.strokeWidth
                    canvas.drawPath(s.path, strokePaint)
                }
                canvas.restore()
            }

            for (t in texts) {
                textPaint.color = t.color
                textPaint.textSize = (bmp.width * 0.06f).coerceAtLeast(36f)
                textPaint.setShadowLayer(4f, 2f, 2f, Color.BLACK)
                canvas.drawText(t.text, bmp.width * t.xNorm, bmp.height * t.yNorm, textPaint)
            }
            return out
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            computeImgRect()
            resetCropRect()
        }

        private fun computeImgRect() {
            val bmp = bitmap ?: return
            if (width <= 0 || height <= 0) return
            val s = minOf(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
            val dw = bmp.width * s
            val dh = bmp.height * s
            val l = (width - dw) / 2f
            val t = (height - dh) / 2f
            imgRect.set(l, t, l + dw, t + dh)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val bmp = bitmap ?: return
            computeImgRect()
            if (cropRect.isEmpty) resetCropRect()

            imgPaint.colorFilter = buildColorFilter()
            canvas.drawBitmap(bmp, null, imgRect, imgPaint)

            for (s in strokes) {
                strokePaint.color = if (s.isBlur) Color.parseColor("#D98892A0") else s.color
                strokePaint.strokeWidth = s.strokeWidth
                canvas.drawPath(s.path, strokePaint)
            }

            for (t in texts) {
                textPaint.color = t.color
                textPaint.textSize = (imgRect.width() * 0.06f).coerceAtLeast(28f)
                textPaint.setShadowLayer(4f, 2f, 2f, Color.BLACK)
                canvas.drawText(
                    t.text,
                    imgRect.left + imgRect.width() * t.xNorm,
                    imgRect.top + imgRect.height() * t.yNorm,
                    textPaint
                )
            }

            if (mode == TOOL_CROP) {
                canvas.drawRect(imgRect.left, imgRect.top, imgRect.right, cropRect.top, cropShadePaint)
                canvas.drawRect(imgRect.left, cropRect.bottom, imgRect.right, imgRect.bottom, cropShadePaint)
                canvas.drawRect(imgRect.left, cropRect.top, cropRect.left, cropRect.bottom, cropShadePaint)
                canvas.drawRect(cropRect.right, cropRect.top, imgRect.right, cropRect.bottom, cropShadePaint)
                canvas.drawRect(cropRect, cropBorderPaint)
                val r = 14f
                canvas.drawCircle(cropRect.left, cropRect.top, r, handlePaint)
                canvas.drawCircle(cropRect.right, cropRect.top, r, handlePaint)
                canvas.drawCircle(cropRect.left, cropRect.bottom, r, handlePaint)
                canvas.drawCircle(cropRect.right, cropRect.bottom, r, handlePaint)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (mode == TOOL_DRAW || mode == TOOL_BLUR) {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        val p = Path().apply { moveTo(event.x, event.y) }
                        val s = DrawStroke(p, drawColor, mode == TOOL_BLUR, if (mode == TOOL_BLUR) 34f else 10f)
                        strokes.add(s)
                        currentStroke = s
                        invalidate()
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        currentStroke?.path?.lineTo(event.x, event.y)
                        invalidate()
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        currentStroke = null
                        return true
                    }
                }
            } else if (mode == TOOL_CROP) {
                val hit = 55f
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        lastTouchX = event.x
                        lastTouchY = event.y
                        dragHandle = when {
                            abs(event.x - cropRect.left) < hit && abs(event.y - cropRect.top) < hit -> 0
                            abs(event.x - cropRect.right) < hit && abs(event.y - cropRect.top) < hit -> 1
                            abs(event.x - cropRect.left) < hit && abs(event.y - cropRect.bottom) < hit -> 2
                            abs(event.x - cropRect.right) < hit && abs(event.y - cropRect.bottom) < hit -> 3
                            cropRect.contains(event.x, event.y) -> 4
                            else -> -1
                        }
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.x - lastTouchX
                        val dy = event.y - lastTouchY
                        lastTouchX = event.x
                        lastTouchY = event.y
                        val minSize = 60f
                        when (dragHandle) {
                            0 -> {
                                cropRect.left = (cropRect.left + dx).coerceIn(imgRect.left, cropRect.right - minSize)
                                cropRect.top = (cropRect.top + dy).coerceIn(imgRect.top, cropRect.bottom - minSize)
                            }
                            1 -> {
                                cropRect.right = (cropRect.right + dx).coerceIn(cropRect.left + minSize, imgRect.right)
                                cropRect.top = (cropRect.top + dy).coerceIn(imgRect.top, cropRect.bottom - minSize)
                            }
                            2 -> {
                                cropRect.left = (cropRect.left + dx).coerceIn(imgRect.left, cropRect.right - minSize)
                                cropRect.bottom = (cropRect.bottom + dy).coerceIn(cropRect.top + minSize, imgRect.bottom)
                            }
                            3 -> {
                                cropRect.right = (cropRect.right + dx).coerceIn(cropRect.left + minSize, imgRect.right)
                                cropRect.bottom = (cropRect.bottom + dy).coerceIn(cropRect.top + minSize, imgRect.bottom)
                            }
                            4 -> {
                                val w = cropRect.width()
                                val h = cropRect.height()
                                val nl = (cropRect.left + dx).coerceIn(imgRect.left, imgRect.right - w)
                                val nt = (cropRect.top + dy).coerceIn(imgRect.top, imgRect.bottom - h)
                                cropRect.set(nl, nt, nl + w, nt + h)
                            }
                        }
                        invalidate()
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        dragHandle = -1
                        return true
                    }
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
