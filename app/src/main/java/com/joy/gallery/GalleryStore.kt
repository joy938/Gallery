package com.joy.gallery

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest

object GalleryStore {
    private const val PREF_NAME = "gallery_app_prefs"
    private const val KEY_DARK_THEME = "dark_theme"
    private const val KEY_GRID_COLS = "grid_cols"
    private const val KEY_SORT_BY = "sort_by"
    private const val KEY_FAVS = "fav_ids"
    private const val KEY_HIDDEN_FOLDERS = "hidden_folders"
    private const val KEY_HIDDEN_PHOTOS = "hidden_photo_ids"
    private const val KEY_TRASH_PHOTOS = "trash_photo_ids"
    private const val KEY_PIN_HASH = "security_pin_hash"
    private const val KEY_LOCK_ENABLED = "security_lock_enabled"
    private const val KEY_BIOMETRIC_ENABLED = "security_biometric_enabled"

    const val SORT_DATE_DESC = 0
    const val SORT_DATE_ASC = 1
    const val SORT_NAME_ASC = 2
    const val SORT_SIZE_DESC = 3

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isDarkTheme(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_DARK_THEME, true)

    fun setDarkTheme(ctx: Context, dark: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_DARK_THEME, dark).apply()
    }

    fun getGridCols(ctx: Context): Int = prefs(ctx).getInt(KEY_GRID_COLS, 3).coerceIn(3, 4)

    fun setGridCols(ctx: Context, cols: Int) {
        prefs(ctx).edit().putInt(KEY_GRID_COLS, cols.coerceIn(3, 4)).apply()
    }

    fun getSortBy(ctx: Context): Int = prefs(ctx).getInt(KEY_SORT_BY, SORT_DATE_DESC)

    fun setSortBy(ctx: Context, sort: Int) {
        prefs(ctx).edit().putInt(KEY_SORT_BY, sort).apply()
    }

    fun isFav(ctx: Context, photoId: Long): Boolean {
        val set = prefs(ctx).getStringSet(KEY_FAVS, emptySet()) ?: emptySet()
        return set.contains(photoId.toString())
    }

    fun setFav(ctx: Context, photoId: Long, fav: Boolean) {
        val p = prefs(ctx)
        val set = (p.getStringSet(KEY_FAVS, emptySet()) ?: emptySet()).toMutableSet()
        if (fav) set.add(photoId.toString()) else set.remove(photoId.toString())
        p.edit().putStringSet(KEY_FAVS, set).apply()
    }

    fun toggleFav(ctx: Context, photoId: Long): Boolean {
        val added = !isFav(ctx, photoId)
        setFav(ctx, photoId, added)
        return added
    }

    fun getHiddenFolders(ctx: Context): Set<String> =
        prefs(ctx).getStringSet(KEY_HIDDEN_FOLDERS, emptySet()) ?: emptySet()

    fun hideFolder(ctx: Context, folderPath: String) {
        val p = prefs(ctx)
        val set = (p.getStringSet(KEY_HIDDEN_FOLDERS, emptySet()) ?: emptySet()).toMutableSet()
        set.add(folderPath)
        p.edit().putStringSet(KEY_HIDDEN_FOLDERS, set).apply()
    }

    fun unhideFolder(ctx: Context, folderPath: String) {
        val p = prefs(ctx)
        val set = (p.getStringSet(KEY_HIDDEN_FOLDERS, emptySet()) ?: emptySet()).toMutableSet()
        set.remove(folderPath)
        p.edit().putStringSet(KEY_HIDDEN_FOLDERS, set).apply()
    }

    fun getHiddenPhotoIds(ctx: Context): Set<String> =
        prefs(ctx).getStringSet(KEY_HIDDEN_PHOTOS, emptySet()) ?: emptySet()

    fun isPhotoHidden(ctx: Context, photoId: Long): Boolean =
        getHiddenPhotoIds(ctx).contains(photoId.toString())

    fun hidePhoto(ctx: Context, photoId: Long) {
        val p = prefs(ctx)
        val set = (p.getStringSet(KEY_HIDDEN_PHOTOS, emptySet()) ?: emptySet()).toMutableSet()
        set.add(photoId.toString())
        p.edit().putStringSet(KEY_HIDDEN_PHOTOS, set).apply()
    }

    fun unhidePhoto(ctx: Context, photoId: Long) {
        val p = prefs(ctx)
        val set = (p.getStringSet(KEY_HIDDEN_PHOTOS, emptySet()) ?: emptySet()).toMutableSet()
        set.remove(photoId.toString())
        p.edit().putStringSet(KEY_HIDDEN_PHOTOS, set).apply()
    }

    fun getTrashIds(ctx: Context): Set<String> =
        prefs(ctx).getStringSet(KEY_TRASH_PHOTOS, emptySet()) ?: emptySet()

    fun isTrashed(ctx: Context, photoId: Long): Boolean =
        getTrashIds(ctx).contains(photoId.toString())

    fun moveToTrash(ctx: Context, photoId: Long) {
        val p = prefs(ctx)
        val set = (p.getStringSet(KEY_TRASH_PHOTOS, emptySet()) ?: emptySet()).toMutableSet()
        set.add(photoId.toString())
        p.edit().putStringSet(KEY_TRASH_PHOTOS, set).apply()
    }

    fun restoreFromTrash(ctx: Context, photoId: Long) {
        val p = prefs(ctx)
        val set = (p.getStringSet(KEY_TRASH_PHOTOS, emptySet()) ?: emptySet()).toMutableSet()
        set.remove(photoId.toString())
        p.edit().putStringSet(KEY_TRASH_PHOTOS, set).apply()
    }

    fun hasPin(ctx: Context): Boolean = !prefs(ctx).getString(KEY_PIN_HASH, null).isNullOrEmpty()

    fun isLockEnabled(ctx: Context): Boolean =
        hasPin(ctx) && prefs(ctx).getBoolean(KEY_LOCK_ENABLED, false)

    fun setPin(ctx: Context, pin: String) {
        prefs(ctx).edit()
            .putString(KEY_PIN_HASH, sha256(pin))
            .putBoolean(KEY_LOCK_ENABLED, true)
            .apply()
    }

    fun verifyPin(ctx: Context, pin: String): Boolean {
        val saved = prefs(ctx).getString(KEY_PIN_HASH, null) ?: return false
        return saved == sha256(pin)
    }

    fun isBiometricEnabled(ctx: Context): Boolean =
        isLockEnabled(ctx) && prefs(ctx).getBoolean(KEY_BIOMETRIC_ENABLED, false)

    fun setBiometricEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply()
    }

    fun clearSecurity(ctx: Context) {
        prefs(ctx).edit()
            .remove(KEY_PIN_HASH)
            .putBoolean(KEY_LOCK_ENABLED, false)
            .putBoolean(KEY_BIOMETRIC_ENABLED, false)
            .apply()
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
