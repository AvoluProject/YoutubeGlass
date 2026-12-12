package com.avoluproject.youtubeglass.hooks

import android.app.Activity
import android.view.View
import android.widget.CompoundButton
import android.widget.ProgressBar
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

class YouTubeGlassEntry : IXposedHookLoadPackage {
    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != YouTubeGlassRuntime.TARGET_PACKAGE) return
        XposedBridge.log("YouTubeGlass: module loaded for ${lpparam.packageName}")

        registerHook("Activity.onResume") {
            XposedHelpers.findAndHookMethod(
                Activity::class.java, "onResume",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        if (activity.packageName != YouTubeGlassRuntime.TARGET_PACKAGE) return
                        activity.runOnUiThread {
                            try { YouTubeGlassRuntime.install(activity) }
                            catch (t: Throwable) {
                                XposedBridge.log("YouTubeGlass: install failed: ${t.javaClass.simpleName}: ${t.message}")
                            }
                        }
                    }
                }
            )
        }

        registerHook("Activity.onDestroy") {
            XposedHelpers.findAndHookMethod(
                Activity::class.java, "onDestroy",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        if (activity.packageName == YouTubeGlassRuntime.TARGET_PACKAGE) {
                            YouTubeGlassRuntime.dispose(activity)
                        }
                    }
                }
            )
        }

        registerHook("CompoundButton.setChecked") {
            XposedHelpers.findAndHookMethod(
                CompoundButton::class.java, "setChecked", Boolean::class.javaPrimitiveType!!,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        (param.thisObject as? View)?.let(YouTubeGlassRuntime::onControlChanged)
                    }
                }
            )
        }

        registerHook("ProgressBar.setProgress") {
            XposedHelpers.findAndHookMethod(
                ProgressBar::class.java, "setProgress", Int::class.javaPrimitiveType!!,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        (param.thisObject as? View)?.let(YouTubeGlassRuntime::onControlChanged)
                    }
                }
            )
        }
    }

    private inline fun registerHook(name: String, action: () -> Unit) {
        try {
            action()
            XposedBridge.log("YouTubeGlass: registered $name")
        } catch (t: Throwable) {
            XposedBridge.log("YouTubeGlass: skipped $name hook: ${t.javaClass.simpleName}: ${t.message}")
        }
    }
}
