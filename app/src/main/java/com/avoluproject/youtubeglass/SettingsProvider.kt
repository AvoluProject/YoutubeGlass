package com.avoluproject.youtubeglass

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

class SettingsProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != "get_config") return super.call(method, arg, extras)
        val context = context ?: return null
        val config = SettingsStore.load(context)
        return Bundle().apply {
            putBoolean("enabled", config.enabled)
            putBoolean("navigation", config.navigation)
            putBoolean("toggles", config.toggles)
            putBoolean("sliders", config.sliders)
            putBoolean("buttons", config.buttons)
            putFloat("intensity", config.intensity)
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0
}
