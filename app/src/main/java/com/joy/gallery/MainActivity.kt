package com.joy.gallery

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.RecoverableSecurityException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private companion object {
        const val REQ_PERM = 101
        const val REQ_PERM_DELETE = 104
        const val TAB_ALL = 0
        const val TAB_ALBUMS = 1
        const val TAB_FAVS = 2
        const val MODE_NORMAL = 0
        const val MODE_HIDDEN_PHOTOS = 1
        const val MODE_TRASH = 2
    }

    private lateinit var palette: AppPalette
    private var allPhotos: List<PhotoItem> = emptyList()
    private var visiblePhotos: List<PhotoItem> = emptyList()
    private var albumGroups: List<AlbumGroup> = emptyList()
    private var currentTab = TAB_ALL
    private var viewMode = MODE_NORMAL
    private var selectedAlbumPath: String? = null
    private var searchQuery = ""
    private var sessionUnlocked = false

    private var selectionMode = false
    private val selectedIds = mutableSetOf<Long>()
    private val pendingPermDeletes = ArrayDeque<PhotoItem>()

    private lateinit var rootLayout: LinearLayout
    private lateinit var subtitleView: TextView
    private lateinit var securityBtn: TextView
    private lateinit var gridBtn: TextView
    private lateinit var searchBox: EditText
    private lateinit var tabRow: LinearLayout
    private lateinit var tabAllBtn: TextView
    private lateinit var tabAlbumsBtn: TextView
    private lateinit var tabFavsBtn: TextView
    private lateinit var modeBanner: LinearLayout
    private lateinit var modeBannerTitle: TextView
    private lateinit var selectionBar: LinearLayout
    private lateinit var selectionCountView: TextView
    private lateinit var gridView: GridView
    private lateinit var emptyView: TextView
    private lateinit var adapter: GalleryAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        val isDark = GalleryStore.isDarkTheme(this)
        setTheme(
            if (isDark) android.R.style.Theme_DeviceDefault_NoActionBar
            else android.R.style.Theme_DeviceDefault_Light_NoActionBar
        )
        super.onCreate(savedInstanceState)
        palette = ThemeHelper.palette(isDark)
        sessionUnlocked = savedInstanceState?.getBoolean("unlocked", false) ?: false

        buildUi()
        if (GalleryStore.isLockEnabled(this) && !sessionUnlocked) {
            rootLayout.visibility = View.INVISIBLE
            SecurityHelper.showPinDialog(
                activity = this,
                palette = palette,
                titleText = "Gallery Locked",
                subtitleText = "Enter your 4-digit PIN to unlock",
                isSetup = false,
                allowCancel = false,
                onSuccess = {
                    sessionUnlocked = true
                    rootLayout.visibility = View.VISIBLE
                    checkPermissionAndLoad()
                }
            )
        } else {
            checkPermissionAndLoad()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("unlocked", sessionUnlocked)
    }

    override fun onResume() {
        super.onResume()
        if (hasStoragePerm() && (!GalleryStore.isLockEnabled(this) || sessionUnlocked)) {
            reloadPhotos()
        }
    }

    private fun d(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        window.statusBarColor = palette.bg
        window.navigationBarColor = palette.bg

        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
            setPadding(d(12), d(12), d(12), 0)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(d(2), d(4), d(2), d(10))
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleView = TextView(this).apply {
            text = "🖼️ Gallery"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(palette.textPrimary)
        }
        subtitleView = TextView(this).apply {
            text = "Loading photos..."
            textSize = 12f
            setTextColor(palette.textSecondary)
        }
        titleCol.addView(titleView)
        titleCol.addView(subtitleView)
        header.addView(titleCol)

        fun iconPill(label: String, onClick: (View) -> Unit): TextView {
            return TextView(this).apply {
                text = label
                textSize = 15f
                gravity = Gravity.CENTER
                setTextColor(palette.textPrimary)
                background = ThemeHelper.roundRect(palette.surface, d(12).toFloat(), palette.border, d(1))
                val lp = LinearLayout.LayoutParams(d(36), d(36))
                lp.setMargins(d(5), 0, 0, 0)
                layoutParams = lp
                setOnClickListener(onClick)
            }
        }

        header.addView(iconPill(if (palette.isDark) "☀️" else "🌙") {
            GalleryStore.setDarkTheme(this, !palette.isDark)
            recreate()
        })

        securityBtn = iconPill(if (GalleryStore.isLockEnabled(this)) "🔒" else "🔓") {
            SecurityHelper.showSecuritySettingsDialog(this, palette) {
                securityBtn.text = if (GalleryStore.isLockEnabled(this)) "🔒" else "🔓"
            }
        }
        header.addView(securityBtn)

        gridBtn = iconPill("${GalleryStore.getGridCols(this)}×") {
            val next = if (GalleryStore.getGridCols(this) == 3) 4 else 3
            GalleryStore.setGridCols(this, next)
            gridBtn.text = "${next}×"
            applyFilters()
        }
        header.addView(gridBtn)

        header.addView(iconPill("↕") { anchor -> showSortMenu(anchor) })
        header.addView(iconPill("⋮") { anchor -> showMoreMenu(anchor) })
        rootLayout.addView(header)

        searchBox = EditText(this).apply {
            hint = "Search photos or albums..."
            setHintTextColor(palette.textSecondary)
            setTextColor(palette.textPrimary)
            textSize = 14f
            setSingleLine(true)
            setPadding(d(16), d(10), d(16), d(10))
            background = ThemeHelper.roundRect(palette.surface, d(16).toFloat(), palette.border, d(1))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(0, 0, 0, d(10))
            layoutParams = lp
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    searchQuery = s?.toString()?.trim() ?: ""
                    applyFilters()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        rootLayout.addView(searchBox)

        tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, d(10))
        }
        fun makeTab(label: String, tabIdx: Int): TextView {
            return TextView(this).apply {
                text = label
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(d(12), d(8), d(12), d(8))
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                if (tabIdx > 0) lp.setMargins(d(8), 0, 0, 0)
                layoutParams = lp
                setOnClickListener {
                    exitSelectionMode()
                    viewMode = MODE_NORMAL
                    currentTab = tabIdx
                    selectedAlbumPath = null
                    updateTabStyles()
                    applyFilters()
                }
            }
        }
        tabAllBtn = makeTab("All Photos", TAB_ALL)
        tabAlbumsBtn = makeTab("Albums", TAB_ALBUMS)
        tabFavsBtn = makeTab("Favourites", TAB_FAVS)
        tabRow.addView(tabAllBtn)
        tabRow.addView(tabAlbumsBtn)
        tabRow.addView(tabFavsBtn)
        rootLayout.addView(tabRow)
        updateTabStyles()

        modeBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(d(12), d(8), d(12), d(8))
            background = ThemeHelper.roundRect(palette.accentSoft, d(12).toFloat())
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(0, 0, 0, d(8))
            layoutParams = lp
            visibility = View.GONE
        }
        val backBannerBtn = TextView(this).apply {
            text = "← Back"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(palette.accent)
            setPadding(0, 0, d(12), 0)
            setOnClickListener {
                exitSelectionMode()
                if (viewMode != MODE_NORMAL) {
                    viewMode = MODE_NORMAL
                } else {
                    selectedAlbumPath = null
                }
                applyFilters()
            }
        }
        modeBannerTitle = TextView(this).apply {
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(palette.textPrimary)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        modeBanner.addView(backBannerBtn)
        modeBanner.addView(modeBannerTitle)
        rootLayout.addView(modeBanner)

        val contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        adapter = GalleryAdapter()
        gridView = GridView(this).apply {
            numColumns = GalleryStore.getGridCols(this@MainActivity)
            horizontalSpacing = d(6)
            verticalSpacing = d(6)
            clipToPadding = false
            setPadding(0, 0, 0, d(16))
            adapter = this@MainActivity.adapter
        }
        emptyView = TextView(this).apply {
            text = "No photos found"
            textSize = 15f
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        contentFrame.addView(gridView)
        contentFrame.addView(emptyView)
        rootLayout.addView(contentFrame)

        // Multi-Select Action Bar
        selectionBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(12), d(10), d(12), d(12))
            background = ThemeHelper.roundRect(palette.surface, d(18).toFloat(), palette.border, d(1))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(0, d(6), 0, d(8))
            layoutParams = lp
            visibility = View.GONE
        }

        val selTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(d(4), 0, d(4), d(8))
        }
        selectionCountView = TextView(this).apply {
            text = "0 selected"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(palette.textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val selAllBtn = TextView(this).apply {
            text = "Select All"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(palette.accent)
            setPadding(d(10), d(4), d(10), d(4))
            setOnClickListener {
                if (selectedIds.size == visiblePhotos.size) {
                    selectedIds.clear()
                } else {
                    visiblePhotos.forEach { selectedIds.add(it.id) }
                }
                updateSelectionUi()
            }
        }
        val cancelSelBtn = TextView(this).apply {
            text = "✕"
            textSize = 16f
            setTextColor(palette.textSecondary)
            setPadding(d(10), d(4), d(6), d(4))
            setOnClickListener { exitSelectionMode() }
        }
        selTop.addView(selectionCountView)
        selTop.addView(selAllBtn)
        selTop.addView(cancelSelBtn)
        selectionBar.addView(selTop)

        val selActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun selBtn(label: String, bg: Int, txtColor: Int, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(txtColor)
                gravity = Gravity.CENTER
                setPadding(d(8), d(9), d(8), d(9))
                background = ThemeHelper.roundRect(bg, d(12).toFloat())
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                lp.setMargins(d(3), 0, d(3), 0)
                layoutParams = lp
                setOnClickListener { onClick() }
            }
        }

        selActions.addView(selBtn("↗ Share", palette.surfaceElevated, palette.textPrimary) { shareSelected() })
        selActions.addView(selBtn("❤️ Fav", palette.surfaceElevated, palette.textPrimary) { favSelected() })
        selActions.addView(selBtn("🙈 Hide/Show", palette.surfaceElevated, palette.textPrimary) { hideOrUnhideSelected() })
        selActions.addView(selBtn("🗑 Delete", palette.danger, Color.WHITE) { deleteOrRestoreSelected() })
        selectionBar.addView(selActions)
        rootLayout.addView(selectionBar)

        setContentView(rootLayout)
    }

    private fun updateTabStyles() {
        val tabs = listOf(tabAllBtn to TAB_ALL, tabAlbumsBtn to TAB_ALBUMS, tabFavsBtn to TAB_FAVS)
        for ((btn, idx) in tabs) {
            val active = currentTab == idx && viewMode == MODE_NORMAL
            btn.background = ThemeHelper.roundRect(
                if (active) palette.chipActiveBg else palette.chipBg,
                d(14).toFloat()
            )
            btn.setTextColor(if (active) Color.WHITE else palette.textSecondary)
        }
    }

    private fun hasStoragePerm(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
    }

    private fun checkPermissionAndLoad() {
        if (hasStoragePerm()) {
            reloadPhotos()
        } else {
            val perm = if (Build.VERSION.SDK_INT >= 33) {
                Manifest.permission.READ_MEDIA_IMAGES
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
            requestPermissions(arrayOf(perm), REQ_PERM)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == REQ_PERM) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                reloadPhotos()
            } else {
                emptyView.text = "Storage permission is needed to show your photos"
                emptyView.visibility = View.VISIBLE
            }
        }
    }

    private fun reloadPhotos() {
        Thread {
            val loaded = PhotoRepo.loadAllPhotos(this)
            runOnUiThread {
                allPhotos = loaded
                applyFilters()
            }
        }.start()
    }

    private fun applyFilters() {
        val hiddenFolders = GalleryStore.getHiddenFolders(this)
        val hiddenPhotos = GalleryStore.getHiddenPhotoIds(this)
        val trashIds = GalleryStore.getTrashIds(this)

        val sortMode = GalleryStore.getSortBy(this)
        fun sortList(list: List<PhotoItem>): List<PhotoItem> = when (sortMode) {
            GalleryStore.SORT_DATE_ASC -> list.sortedBy { it.dateAddedSec }
            GalleryStore.SORT_NAME_ASC -> list.sortedBy { it.displayName.lowercase() }
            GalleryStore.SORT_SIZE_DESC -> list.sortedByDescending { it.sizeBytes }
            else -> list.sortedByDescending { it.dateAddedSec }
        }

        val q = searchQuery.lowercase()

        if (viewMode == MODE_HIDDEN_PHOTOS) {
            tabRow.visibility = View.GONE
            modeBanner.visibility = View.VISIBLE
            modeBannerTitle.text = "🙈 Hidden Photos"
            gridView.numColumns = GalleryStore.getGridCols(this)
            val list = sortList(allPhotos.filter { hiddenPhotos.contains(it.id.toString()) && !trashIds.contains(it.id.toString()) })
            visiblePhotos = if (q.isEmpty()) list else list.filter { it.displayName.lowercase().contains(q) }
            subtitleView.text = "${visiblePhotos.size} hidden photos"
            adapter.setPhotos(visiblePhotos)
            emptyView.visibility = if (visiblePhotos.isEmpty()) View.VISIBLE else View.GONE
            emptyView.text = "No hidden photos"
            return
        }

        if (viewMode == MODE_TRASH) {
            tabRow.visibility = View.GONE
            modeBanner.visibility = View.VISIBLE
            modeBannerTitle.text = "🗑 Trash (Long-press to Restore or Delete)"
            gridView.numColumns = GalleryStore.getGridCols(this)
            val list = sortList(allPhotos.filter { trashIds.contains(it.id.toString()) })
            visiblePhotos = if (q.isEmpty()) list else list.filter { it.displayName.lowercase().contains(q) }
            subtitleView.text = "${visiblePhotos.size} photos in Trash"
            adapter.setPhotos(visiblePhotos)
            emptyView.visibility = if (visiblePhotos.isEmpty()) View.VISIBLE else View.GONE
            emptyView.text = "Trash is empty"
            return
        }

        tabRow.visibility = View.VISIBLE
        updateTabStyles()

        val activePhotos = sortList(
            allPhotos.filter {
                !hiddenFolders.contains(it.folderPath) &&
                    !hiddenPhotos.contains(it.id.toString()) &&
                    !trashIds.contains(it.id.toString())
            }
        )

        val groupsMap = activePhotos.groupBy { it.folderPath }
        albumGroups = groupsMap.map { (path, pics) ->
            AlbumGroup(
                name = pics.first().folderName,
                path = path,
                photos = pics,
                totalSizeBytes = pics.sumOf { it.sizeBytes }
            )
        }.sortedBy { it.name.lowercase() }

        if (currentTab == TAB_ALBUMS && selectedAlbumPath == null) {
            modeBanner.visibility = View.GONE
            gridView.numColumns = 2
            val filteredAlbums = if (q.isEmpty()) albumGroups else albumGroups.filter {
                it.name.lowercase().contains(q)
            }
            visiblePhotos = emptyList()
            subtitleView.text = "${activePhotos.size} photos • ${albumGroups.size} albums"
            adapter.setAlbums(filteredAlbums)
            emptyView.visibility = if (filteredAlbums.isEmpty()) View.VISIBLE else View.GONE
            emptyView.text = "No albums found"
        } else {
            gridView.numColumns = GalleryStore.getGridCols(this)
            val baseList = when {
                currentTab == TAB_ALBUMS && selectedAlbumPath != null -> {
                    val album = albumGroups.find { it.path == selectedAlbumPath }
                    if (album != null) {
                        modeBanner.visibility = View.VISIBLE
                        modeBannerTitle.text = "${album.name} (${album.photos.size})"
                        album.photos
                    } else {
                        selectedAlbumPath = null
                        modeBanner.visibility = View.GONE
                        emptyList()
                    }
                }
                currentTab == TAB_FAVS -> {
                    modeBanner.visibility = View.GONE
                    activePhotos.filter { GalleryStore.isFav(this, it.id) }
                }
                else -> {
                    modeBanner.visibility = View.GONE
                    activePhotos
                }
            }
            visiblePhotos = if (q.isEmpty()) baseList else baseList.filter {
                it.displayName.lowercase().contains(q) || it.folderName.lowercase().contains(q)
            }
            subtitleView.text = "${activePhotos.size} photos • ${albumGroups.size} albums"
            adapter.setPhotos(visiblePhotos)
            emptyView.visibility = if (visiblePhotos.isEmpty()) View.VISIBLE else View.GONE
            emptyView.text = if (currentTab == TAB_FAVS) "No favourite photos yet" else "No photos found"
        }
    }

    private fun enterSelectionMode(firstId: Long) {
        selectionMode = true
        selectedIds.clear()
        selectedIds.add(firstId)
        updateSelectionUi()
    }

    private fun exitSelectionMode() {
        selectionMode = false
        selectedIds.clear()
        selectionBar.visibility = View.GONE
        adapter.notifyDataSetChanged()
    }

    private fun updateSelectionUi() {
        if (selectedIds.isEmpty()) {
            exitSelectionMode()
            return
        }
        selectionBar.visibility = View.VISIBLE
        selectionCountView.text = "${selectedIds.size} selected"
        adapter.notifyDataSetChanged()
    }

    private fun getSelectedItems(): List<PhotoItem> =
        visiblePhotos.filter { selectedIds.contains(it.id) }

    private fun shareSelected() {
        val items = getSelectedItems()
        if (items.isEmpty()) return
        val uris = ArrayList(items.map { it.uri })
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Share ${items.size} Photos"))
    }

    private fun favSelected() {
        val items = getSelectedItems()
        if (items.isEmpty()) return
        items.forEach { GalleryStore.setFav(this, it.id, true) }
        Toast.makeText(this, "Added ${items.size} photos to Favourites", Toast.LENGTH_SHORT).show()
        exitSelectionMode()
        applyFilters()
    }

    private fun hideOrUnhideSelected() {
        val items = getSelectedItems()
        if (items.isEmpty()) return
        if (viewMode == MODE_HIDDEN_PHOTOS) {
            items.forEach { GalleryStore.unhidePhoto(this, it.id) }
            Toast.makeText(this, "Unhidden ${items.size} photos", Toast.LENGTH_SHORT).show()
        } else {
            items.forEach { GalleryStore.hidePhoto(this, it.id) }
            Toast.makeText(this, "Hidden ${items.size} photos", Toast.LENGTH_SHORT).show()
        }
        exitSelectionMode()
        applyFilters()
    }

    private fun deleteOrRestoreSelected() {
        val items = getSelectedItems()
        if (items.isEmpty()) return
        if (viewMode == MODE_TRASH) {
            AlertDialog.Builder(this)
                .setTitle("Trash (${items.size} Photos)")
                .setMessage("Restore these photos back to Gallery or delete permanently?")
                .setPositiveButton("Restore") { _, _ ->
                    items.forEach { GalleryStore.restoreFromTrash(this, it.id) }
                    Toast.makeText(this, "Restored ${items.size} photos", Toast.LENGTH_SHORT).show()
                    exitSelectionMode()
                    applyFilters()
                }
                .setNegativeButton("Delete Permanently") { _, _ ->
                    pendingPermDeletes.clear()
                    pendingPermDeletes.addAll(items)
                    exitSelectionMode()
                    processNextPermDelete()
                }
                .setNeutralButton("Cancel", null)
                .show()
        } else {
            AlertDialog.Builder(this)
                .setTitle("Delete ${items.size} Photos?")
                .setMessage("Move to Trash (recoverable) or delete permanently?")
                .setPositiveButton("Move to Trash") { _, _ ->
                    items.forEach { GalleryStore.moveToTrash(this, it.id) }
                    Toast.makeText(this, "Moved ${items.size} photos to Trash", Toast.LENGTH_SHORT).show()
                    exitSelectionMode()
                    applyFilters()
                }
                .setNegativeButton("Delete Permanently") { _, _ ->
                    pendingPermDeletes.clear()
                    pendingPermDeletes.addAll(items)
                    exitSelectionMode()
                    processNextPermDelete()
                }
                .setNeutralButton("Cancel", null)
                .show()
        }
    }

    private fun processNextPermDelete() {
        if (pendingPermDeletes.isEmpty()) {
            reloadPhotos()
            return
        }
        val item = pendingPermDeletes.first()
        try {
            contentResolver.delete(item.uri, null, null)
            GalleryStore.restoreFromTrash(this, item.id)
            pendingPermDeletes.removeFirst()
            processNextPermDelete()
        } catch (sec: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                startIntentSenderForResult(sec.userAction.actionIntent.intentSender, REQ_PERM_DELETE, null, 0, 0, 0)
            } else {
                pendingPermDeletes.removeFirst()
                processNextPermDelete()
            }
        } catch (_: Exception) {
            pendingPermDeletes.removeFirst()
            processNextPermDelete()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PERM_DELETE) {
            if (resultCode == RESULT_OK) {
                processNextPermDelete()
            } else {
                pendingPermDeletes.clear()
                reloadPhotos()
            }
        }
    }

    private fun showSortMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        val current = GalleryStore.getSortBy(this)
        val items = listOf(
            GalleryStore.SORT_DATE_DESC to "Newest First",
            GalleryStore.SORT_DATE_ASC to "Oldest First",
            GalleryStore.SORT_NAME_ASC to "Name (A–Z)",
            GalleryStore.SORT_SIZE_DESC to "Largest Size"
        )
        items.forEach { (id, title) ->
            val label = if (id == current) "✓ $title" else title
            menu.menu.add(0, id, id, label)
        }
        menu.setOnMenuItemClickListener { item ->
            GalleryStore.setSortBy(this, item.itemId)
            applyFilters()
            true
        }
        menu.show()
    }

    private fun showMoreMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 1, 1, "▶ Slideshow")
        menu.menu.add(0, 2, 2, "🗑 Trash (${GalleryStore.getTrashIds(this).size})")
        menu.menu.add(0, 3, 3, "🙈 Hidden Photos (${GalleryStore.getHiddenPhotoIds(this).size})")
        menu.menu.add(0, 4, 4, "📁 Hidden Albums (${GalleryStore.getHiddenFolders(this).size})")
        menu.menu.add(0, 5, 5, "🔒 Security Settings")
        menu.menu.add(0, 6, 6, "↻ Refresh Gallery")
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> {
                    if (visiblePhotos.isNotEmpty()) openViewer(0, startSlideshow = true)
                    else Toast.makeText(this, "No photos for slideshow", Toast.LENGTH_SHORT).show()
                }
                2 -> {
                    exitSelectionMode()
                    viewMode = MODE_TRASH
                    applyFilters()
                }
                3 -> openHiddenPhotosProtected()
                4 -> openHiddenAlbumsProtected()
                5 -> SecurityHelper.showSecuritySettingsDialog(this, palette) {
                    securityBtn.text = if (GalleryStore.isLockEnabled(this)) "🔒" else "🔓"
                }
                6 -> reloadPhotos()
            }
            true
        }
        menu.show()
    }

    private fun openHiddenPhotosProtected() {
        val enter = {
            exitSelectionMode()
            viewMode = MODE_HIDDEN_PHOTOS
            applyFilters()
        }
        if (GalleryStore.isLockEnabled(this)) {
            SecurityHelper.showPinDialog(
                activity = this,
                palette = palette,
                titleText = "Hidden Photos",
                subtitleText = "Verify PIN to view hidden photos",
                isSetup = false,
                allowCancel = true,
                onSuccess = { enter() }
            )
        } else {
            enter()
        }
    }

    private fun openHiddenAlbumsProtected() {
        val hidden = GalleryStore.getHiddenFolders(this).toList()
        if (hidden.isEmpty()) {
            Toast.makeText(this, "No hidden albums", Toast.LENGTH_SHORT).show()
            return
        }
        if (GalleryStore.isLockEnabled(this)) {
            SecurityHelper.showPinDialog(
                activity = this,
                palette = palette,
                titleText = "Hidden Albums",
                subtitleText = "Verify PIN to manage hidden albums",
                isSetup = false,
                allowCancel = true,
                onSuccess = { showHiddenAlbumsDialog(hidden) }
            )
        } else {
            showHiddenAlbumsDialog(hidden)
        }
    }

    private fun showHiddenAlbumsDialog(hidden: List<String>) {
        val names = hidden.map { it.substringAfterLast("/") }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Hidden Albums (Tap to Unhide)")
            .setItems(names) { _, idx ->
                GalleryStore.unhideFolder(this, hidden[idx])
                Toast.makeText(this, "Unhidden: ${names[idx]}", Toast.LENGTH_SHORT).show()
                applyFilters()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun openViewer(index: Int, startSlideshow: Boolean = false) {
        if (index !in visiblePhotos.indices) return
        val ids = visiblePhotos.map { it.id }.toLongArray()
        val uris = visiblePhotos.map { it.uri.toString() }.toTypedArray()
        val names = visiblePhotos.map { it.displayName }.toTypedArray()
        val sizes = visiblePhotos.map { it.sizeBytes }.toLongArray()
        val dates = visiblePhotos.map { it.dateAddedSec }.toLongArray()
        val dims = visiblePhotos.map { "${it.width} × ${it.height}" }.toTypedArray()
        val folders = visiblePhotos.map { it.folderName }.toTypedArray()

        val intent = Intent(this, ViewerActivity::class.java).apply {
            putExtra("ids", ids)
            putExtra("uris", uris)
            putExtra("names", names)
            putExtra("sizes", sizes)
            putExtra("dates", dates)
            putExtra("dims", dims)
            putExtra("folders", folders)
            putExtra("index", index)
            putExtra("slideshow", startSlideshow)
        }
        startActivity(intent)
    }

    override fun onBackPressed() {
        when {
            selectionMode -> exitSelectionMode()
            viewMode != MODE_NORMAL -> {
                viewMode = MODE_NORMAL
                applyFilters()
            }
            currentTab == TAB_ALBUMS && selectedAlbumPath != null -> {
                selectedAlbumPath = null
                applyFilters()
            }
            else -> super.onBackPressed()
        }
    }

    inner class GalleryAdapter : BaseAdapter() {
        private var photos: List<PhotoItem> = emptyList()
        private var albums: List<AlbumGroup> = emptyList()
        private var albumMode = false

        fun setPhotos(list: List<PhotoItem>) {
            albumMode = false
            photos = list
            notifyDataSetChanged()
        }

        fun setAlbums(list: List<AlbumGroup>) {
            albumMode = true
            albums = list
            notifyDataSetChanged()
        }

        override fun getCount(): Int = if (albumMode) albums.size else photos.size
        override fun getItem(position: Int): Any = if (albumMode) albums[position] else photos[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            return if (albumMode) buildAlbumCell(albums[position]) else buildPhotoCell(photos[position], position)
        }

        private fun buildPhotoCell(item: PhotoItem, pos: Int): View {
            val cols = GalleryStore.getGridCols(this@MainActivity)
            val screenW = resources.displayMetrics.widthPixels - d(24) - d(6) * (cols - 1)
            val cellSize = (screenW / cols).coerceAtLeast(d(72))
            val isSelected = selectionMode && selectedIds.contains(item.id)

            val cell = FrameLayout(this@MainActivity).apply {
                layoutParams = AbsListView.LayoutParams(cellSize, cellSize)
                background = ThemeHelper.roundRect(
                    palette.surfaceElevated,
                    d(10).toFloat(),
                    if (isSelected) palette.accent else 0,
                    if (isSelected) d(3) else 0
                )
                clipToOutline = true
                setOnClickListener {
                    if (selectionMode) {
                        if (selectedIds.contains(item.id)) selectedIds.remove(item.id) else selectedIds.add(item.id)
                        updateSelectionUi()
                    } else {
                        openViewer(pos)
                    }
                }
                setOnLongClickListener {
                    if (!selectionMode) {
                        enterSelectionMode(item.id)
                    } else {
                        if (selectedIds.contains(item.id)) selectedIds.remove(item.id) else selectedIds.add(item.id)
                        updateSelectionUi()
                    }
                    true
                }
            }
            val img = ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                alpha = if (isSelected) 0.72f else 1f
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            PhotoThumbCache.load(this@MainActivity, item, img)
            cell.addView(img)

            if (selectionMode) {
                val checkBadge = TextView(this@MainActivity).apply {
                    text = if (isSelected) "✓" else ""
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    background = ThemeHelper.roundRect(
                        if (isSelected) palette.chipActiveBg else Color.parseColor("#66000000"),
                        d(12).toFloat(),
                        Color.WHITE,
                        d(1)
                    )
                    val lp = FrameLayout.LayoutParams(d(22), d(22), Gravity.TOP or Gravity.START)
                    lp.setMargins(d(6), d(6), 0, 0)
                    layoutParams = lp
                }
                cell.addView(checkBadge)
            } else if (GalleryStore.isFav(this@MainActivity, item.id)) {
                val favBadge = TextView(this@MainActivity).apply {
                    text = "❤️"
                    textSize = 11f
                    setPadding(d(4), d(2), d(4), d(2))
                    val lp = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP or Gravity.END
                    )
                    lp.setMargins(0, d(4), d(4), 0)
                    layoutParams = lp
                }
                cell.addView(favBadge)
            }
            return cell
        }

        private fun buildAlbumCell(group: AlbumGroup): View {
            val screenW = resources.displayMetrics.widthPixels - d(24) - d(6)
            val cellW = (screenW / 2).coerceAtLeast(d(120))

            val card = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = AbsListView.LayoutParams(cellW, ViewGroup.LayoutParams.WRAP_CONTENT)
                setPadding(d(8), d(8), d(8), d(10))
                background = ThemeHelper.roundRect(palette.surface, d(16).toFloat(), palette.border, d(1))
                setOnClickListener {
                    selectedAlbumPath = group.path
                    applyFilters()
                }
                setOnLongClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Hide Album?")
                        .setMessage("Hide '${group.name}' from Gallery? You can unhide it anytime from the menu.")
                        .setPositiveButton("Hide") { _, _ ->
                            GalleryStore.hideFolder(this@MainActivity, group.path)
                            applyFilters()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                    true
                }
            }

            val coverBox = FrameLayout(this@MainActivity).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, d(116))
                background = ThemeHelper.roundRect(palette.surfaceElevated, d(12).toFloat())
                clipToOutline = true
            }
            val coverImg = ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            group.photos.firstOrNull()?.let { PhotoThumbCache.load(this@MainActivity, it, coverImg) }
            coverBox.addView(coverImg)

            val countPill = TextView(this@MainActivity).apply {
                text = "${group.photos.size}"
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                setPadding(d(7), d(2), d(7), d(2))
                background = ThemeHelper.roundRect(Color.parseColor("#B3000000"), d(8).toFloat())
                val lp = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.END
                )
                lp.setMargins(0, 0, d(6), d(6))
                layoutParams = lp
            }
            coverBox.addView(countPill)
            card.addView(coverBox)

            val nameRow = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(d(2), d(8), 0, 0)
            }
            val title = TextView(this@MainActivity).apply {
                text = group.name
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.textPrimary)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val more = TextView(this@MainActivity).apply {
                text = "⋮"
                textSize = 17f
                setTextColor(palette.textSecondary)
                setPadding(d(6), 0, d(2), 0)
                setOnClickListener { anchor ->
                    val menu = PopupMenu(this@MainActivity, anchor)
                    menu.menu.add(0, 1, 1, "Hide Album")
                    menu.setOnMenuItemClickListener {
                        GalleryStore.hideFolder(this@MainActivity, group.path)
                        Toast.makeText(this@MainActivity, "Album hidden: ${group.name}", Toast.LENGTH_SHORT).show()
                        applyFilters()
                        true
                    }
                    menu.show()
                }
            }
            nameRow.addView(title)
            nameRow.addView(more)
            card.addView(nameRow)

            val meta = TextView(this@MainActivity).apply {
                text = PhotoRepo.formatSize(group.totalSizeBytes)
                textSize = 11.5f
                setTextColor(palette.textSecondary)
                setPadding(d(2), d(2), 0, 0)
            }
            card.addView(meta)
            return card
        }
    }
}
