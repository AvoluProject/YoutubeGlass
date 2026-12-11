package com.avoluproject.youtubeglass

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast

data class GlassSettings(
    val enabled: Boolean = true,
    val navigation: Boolean = true,
    val toggles: Boolean = true,
    val sliders: Boolean = true,
    val buttons: Boolean = true,
    val intensity: Float = 92f
)

object SettingsStore {
    const val PREFS = "glass_settings"
    private const val TARGET = "com.google.android.youtube"

    fun load(context: Context): GlassSettings {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return GlassSettings(
            enabled = p.getBoolean("enabled", true),
            navigation = p.getBoolean("navigation", true),
            toggles = p.getBoolean("toggles", true),
            sliders = p.getBoolean("sliders", true),
            buttons = p.getBoolean("buttons", true),
            intensity = p.getFloat("intensity", 92f).coerceIn(20f, 100f)
        )
    }

    fun saveAndRestart(context: Context, settings: GlassSettings) {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", settings.enabled)
            .putBoolean("navigation", settings.navigation)
            .putBoolean("toggles", settings.toggles)
            .putBoolean("sliders", settings.sliders)
            .putBoolean("buttons", settings.buttons)
            .putFloat("intensity", settings.intensity)
            .commit()

        if (!saved) {
            Toast.makeText(context, "Gagal menyimpan konfigurasi.", Toast.LENGTH_LONG).show()
            return
        }

        val dataDir = context.applicationInfo.dataDir
        val prefsDir = "$dataDir/shared_prefs"
        val prefsFile = "$prefsDir/$PREFS.xml"
        val command = "chmod 711 '$dataDir' 2>/dev/null; " +
            "chmod 711 '$prefsDir' 2>/dev/null; " +
            "chmod 644 '$prefsFile' 2>/dev/null; " +
            "am force-stop $TARGET"

        Thread {
            val code = try {
                Runtime.getRuntime().exec(arrayOf("su", "-c", command)).waitFor()
            } catch (_: Exception) {
                -1
            }
            Handler(Looper.getMainLooper()).post {
                val message = if (code == 0) {
                    "Disimpan. YouTube dihentikan, buka lagi untuk menerapkan."
                } else {
                    "Konfigurasi tersimpan, tetapi akses root ditolak/gagal."
                }
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }.start()
    }
}
