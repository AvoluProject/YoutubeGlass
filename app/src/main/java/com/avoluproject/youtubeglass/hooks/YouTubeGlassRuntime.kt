package com.avoluproject.youtubeglass.hooks

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Button
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.SeekBar
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.catalog.components.LiquidBottomTab
import com.kyant.backdrop.catalog.components.LiquidBottomTabs
import com.kyant.backdrop.catalog.components.LiquidButton
import com.kyant.backdrop.catalog.components.LiquidSlider
import com.kyant.backdrop.catalog.components.LiquidToggle
import de.robv.android.xposed.XSharedPreferences
import de.robv.android.xposed.XposedBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.min

object YouTubeGlassRuntime {
    const val TARGET_PACKAGE = "com.google.android.youtube"
    private val controllers = WeakHashMap<View, GlassController>()
    private val activities = WeakHashMap<Activity, WeakReference<ActivityState>>()

    private enum class Kind { NAVIGATION, TOGGLE, SLIDER, BUTTON }

    private data class Config(
        val enabled: Boolean,
        val navigation: Boolean,
        val toggles: Boolean,
        val sliders: Boolean,
        val buttons: Boolean,
        val intensity: Float
    )

    private fun config(): Config {
        return try {
            val prefs = XSharedPreferences("com.avoluproject.youtubeglass", "glass_settings")
            prefs.reload()
            Config(
                enabled = prefs.getBoolean("enabled", true),
                navigation = prefs.getBoolean("navigation", true),
                toggles = prefs.getBoolean("toggles", true),
                sliders = prefs.getBoolean("sliders", true),
                buttons = prefs.getBoolean("buttons", true),
                intensity = (prefs.getFloat("intensity", 92f) / 100f).coerceIn(0.2f, 1f)
            )
        } catch (t: Throwable) {
            XposedBridge.log("YouTubeGlass: preference read failed: ${t.message}")
            Config(true, true, true, true, true, 0.92f)
        }
    }

    fun install(activity: Activity) {
        if (activity.packageName != TARGET_PACKAGE) return
        val cfg = config()
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val current = activities[activity]?.get()
        if (current != null) {
            current.refreshConfig(cfg)
            current.scan()
            return
        }
        if (!cfg.enabled) return

        val state = ActivityState(activity, content, cfg)
        activities[activity] = WeakReference(state)
        state.start()
        XposedBridge.log("YouTubeGlass: attached to ${activity.javaClass.name}")
    }

    fun onControlChanged(view: View) {
        var current: View? = view
        while (current != null) {
            val node = current
            val controller = synchronized(controllers) { controllers[node] }
            if (controller != null) {
                controller.refreshValue()
                controller.requestCapture()
            }
            current = node.parent as? View
        }
    }

    private class ActivityState(
        activity: Activity,
        private val content: ViewGroup,
        private var cfg: Config
    ) {
        private val activityRef = WeakReference(activity)
        private val overlay = GlassOverlayLayer(activity)
        private val localControllers = LinkedHashMap<View, GlassController>()
        private var layoutListener: ViewTreeObserver.OnGlobalLayoutListener? = null
        private var lastCaptureAt = 0L
        private var captureQueued = false

        fun start() {
            content.addView(
                overlay,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
                scan()
                requestCapture()
            }
            content.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
            scan()
            requestCapture()
        }

        fun refreshConfig(next: Config) {
            cfg = next
            if (!cfg.enabled) {
                removeAll()
                return
            }
            scan()
            requestCapture()
        }

        fun scan() {
            if (!cfg.enabled || content.width <= 0 || content.height <= 0) return
            val found = ArrayList<Pair<View, Kind>>()
            collect(content, found)

            val foundViews = found.map { it.first }.toSet()
            localControllers.keys.filter { it !in foundViews }.forEach(::removeController)

            found.forEach { (target, kind) ->
                val current = localControllers[target]
                if (current == null) addController(target, kind)
                else {
                    current.updateGeometry()
                    current.refreshValue()
                    current.intensity = cfg.intensity
                }
            }
            overlay.bringToFront()
        }

        private fun collect(view: View, out: MutableList<Pair<View, Kind>>) {
            if (view === overlay || view.visibility != View.VISIBLE) return
            val kind = classify(view)
            if (kind != null) {
                out += view to kind
                if (kind == Kind.NAVIGATION) return
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) collect(view.getChildAt(i), out)
            }
        }

        private fun classify(view: View): Kind? {
            if (view is SeekBar && cfg.sliders) return Kind.SLIDER
            if (view is CompoundButton && cfg.toggles) return Kind.TOGGLE
            if (view is ViewGroup && cfg.navigation && looksLikeBottomNavigation(view)) return Kind.NAVIGATION
            if (cfg.buttons && view.isClickable && (view is Button || view is ImageButton)) return Kind.BUTTON
            return null
        }

        private fun looksLikeBottomNavigation(view: ViewGroup): Boolean {
            if (view.childCount < 3) return false
            val activity = activityRef.get() ?: return false
            val idName = try {
                if (view.id == View.NO_ID) "" else activity.resources.getResourceEntryName(view.id)
            } catch (_: Exception) {
                ""
            }.lowercase()
            val className = view.javaClass.name.lowercase()
            val tokens = listOf(
                "bottomnavigation", "bottom_navigation", "bottomnav",
                "bottom_nav", "navigationbar", "navigation_bar", "navigation_menu"
            )
            if (tokens.none { idName.contains(it) || className.contains(it) }) return false

            val location = IntArray(2)
            view.getLocationOnScreen(location)
            val screenHeight = activity.resources.displayMetrics.heightPixels
            return location[1] + view.height >= screenHeight * 0.68f &&
                view.width >= activity.resources.displayMetrics.widthPixels * 0.45f
        }

        private fun addController(target: View, kind: Kind) {
            val activity = activityRef.get() ?: return
            if (target.width <= 0 || target.height <= 0) return

            val controller = GlassController(this, target, kind, cfg.intensity)
            val host = ForwardingGlassComposeView(activity, target)
            controller.host = host
            host.setGlassContent { GlassOverlayContent(controller) }

            val params = FrameLayout.LayoutParams(target.width, target.height)
            updateMargins(target, params)
            overlay.addView(host, params)
            localControllers[target] = controller
            synchronized(controllers) { controllers[target] = controller }

            when (kind) {
                Kind.TOGGLE, Kind.SLIDER -> target.alpha = 0f
                Kind.NAVIGATION, Kind.BUTTON -> target.background = ColorDrawable(AndroidColor.TRANSPARENT)
            }
            controller.refreshValue()
        }

        private fun updateMargins(target: View, params: FrameLayout.LayoutParams) {
            val contentLocation = IntArray(2)
            val targetLocation = IntArray(2)
            content.getLocationOnScreen(contentLocation)
            target.getLocationOnScreen(targetLocation)
            params.leftMargin = targetLocation[0] - contentLocation[0]
            params.topMargin = targetLocation[1] - contentLocation[1]
        }

        fun requestCapture() {
            if (captureQueued || !cfg.enabled || localControllers.isEmpty()) return
            if (SystemClock.elapsedRealtime() - lastCaptureAt < 300L) return
            captureQueued = true
            overlay.post {
                captureQueued = false
                lastCaptureAt = SystemClock.elapsedRealtime()
                captureSnapshot()
            }
        }

        private fun captureSnapshot() {
            if (content.width <= 0 || content.height <= 0 || localControllers.isEmpty()) return
            val savedAlpha = localControllers.keys.associateWith { it.alpha }
            val previousVisibility = overlay.visibility
            try {
                localControllers.keys.forEach { it.alpha = 0f }
                overlay.visibility = View.INVISIBLE

                val full = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
                content.draw(Canvas(full))

                localControllers.values.forEach { controller ->
                    val target = controller.target
                    val contentLocation = IntArray(2)
                    val targetLocation = IntArray(2)
                    content.getLocationOnScreen(contentLocation)
                    target.getLocationOnScreen(targetLocation)
                    val left = (targetLocation[0] - contentLocation[0]).coerceIn(0, max(0, full.width - 1))
                    val top = (targetLocation[1] - contentLocation[1]).coerceIn(0, max(0, full.height - 1))
                    val width = min(target.width, full.width - left).coerceAtLeast(1)
                    val height = min(target.height, full.height - top).coerceAtLeast(1)
                    val cropped = Bitmap.createBitmap(full, left, top, width, height)
                    controller.snapshot.value?.recycle()
                    controller.snapshot.value = cropped
                }
                full.recycle()
            } catch (t: Throwable) {
                XposedBridge.log("YouTubeGlass: snapshot error: ${t.message}")
            } finally {
                savedAlpha.forEach { (view, alpha) -> view.alpha = alpha }
                overlay.visibility = previousVisibility
                overlay.bringToFront()
            }
        }

        fun updateControllerGeometry(controller: GlassController) {
            val target = controller.target
            if (target.parent == null || target.width <= 0 || target.height <= 0) return
            val params = controller.host.layoutParams as? FrameLayout.LayoutParams ?: return
            val widthChanged = params.width != target.width
            val heightChanged = params.height != target.height
            params.width = target.width
            params.height = target.height
            updateMargins(target, params)
            if (widthChanged || heightChanged) controller.host.layoutParams = params
            else {
                controller.host.requestLayout()
                overlay.requestLayout()
            }
        }

        private fun removeController(target: View) {
            val controller = localControllers.remove(target) ?: return
            overlay.removeView(controller.host)
            synchronized(controllers) { controllers.remove(target) }
            when (controller.kind) {
                Kind.TOGGLE, Kind.SLIDER -> target.alpha = 1f
                else -> Unit
            }
            controller.snapshot.value?.recycle()
        }

        private fun removeAll() {
            localControllers.keys.toList().forEach(::removeController)
            overlay.removeAllViews()
        }
    }

    private class GlassOverlayLayer(context: Activity) : FrameLayout(context) {
        init {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            clipChildren = false
            clipToPadding = false
        }
    }

    private class ForwardingGlassComposeView(
        activity: Activity,
        private val target: View
    ) : FrameLayout(activity) {
        private val composeView = ComposeView(activity)

        init {
            addView(
                composeView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }

        fun setGlassContent(content: @Composable () -> Unit) {
            composeView.setContent(content)
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            val copy = MotionEvent.obtain(event)
            val hostLocation = IntArray(2)
            val targetLocation = IntArray(2)
            getLocationOnScreen(hostLocation)
            target.getLocationOnScreen(targetLocation)
            copy.offsetLocation(
                (hostLocation[0] - targetLocation[0]).toFloat(),
                (hostLocation[1] - targetLocation[1]).toFloat()
            )
            val handled = try {
                target.dispatchTouchEvent(copy)
            } catch (_: Throwable) {
                false
            } finally {
                copy.recycle()
            }
            return handled
        }
    }

    private class GlassController(
        private val activityState: ActivityState,
        val target: View,
        val kind: Kind,
        var intensity: Float
    ) {
        lateinit var host: ForwardingGlassComposeView
        val checked = mutableStateOf((target as? CompoundButton)?.isChecked ?: target.isActivated)
        val progress = mutableFloatStateOf(
            (target as? ProgressBar)?.let { if (it.max > 0) it.progress.toFloat() / it.max else 0f } ?: 0f
        )
        val selectedIndex = mutableIntStateOf(findSelectedIndex())
        val snapshot = mutableStateOf<Bitmap?>(null)
        val tabCount = ((target as? ViewGroup)?.childCount ?: 4).coerceIn(3, 5)

        fun refreshValue() {
            when (kind) {
                Kind.TOGGLE -> checked.value = (target as? CompoundButton)?.isChecked ?: target.isActivated
                Kind.SLIDER -> {
                    val bar = target as? ProgressBar
                    if (bar != null) progress.floatValue = if (bar.max > 0) bar.progress.toFloat() / bar.max else 0f
                }
                Kind.NAVIGATION -> selectedIndex.intValue = findSelectedIndex()
                Kind.BUTTON -> Unit
            }
        }

        fun updateGeometry() = activityState.updateControllerGeometry(this)
        fun requestCapture() = activityState.requestCapture()

        private fun findSelectedIndex(): Int {
            val group = target as? ViewGroup ?: return 0
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child.isSelected || child.isActivated) return i.coerceIn(0, 4)
            }
            return 0
        }
    }

    @Composable
    private fun GlassOverlayContent(controller: GlassController) {
        val backdrop = rememberLayerBackdrop()
        val bitmap by controller.snapshot
        val alpha = controller.intensity.coerceIn(0.2f, 1f)

        Box(Modifier.fillMaxSize()) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().layerBackdrop(backdrop),
                    contentScale = ContentScale.FillBounds
                )
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.White.copy(alpha = 0.09f))
                        .layerBackdrop(backdrop)
                )
            }

            Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }) {
                when (controller.kind) {
                    Kind.TOGGLE -> LiquidToggle(
                        selected = { controller.checked.value },
                        onSelect = { controller.target.performClick() },
                        backdrop = backdrop,
                        modifier = Modifier.align(Alignment.Center)
                    )
                    Kind.SLIDER -> LiquidSlider(
                        value = { controller.progress.value },
                        onValueChange = {
                            val seekBar = controller.target as? SeekBar
                            if (seekBar != null && seekBar.max > 0) {
                                seekBar.progress = (it * seekBar.max).toInt().coerceIn(0, seekBar.max)
                            }
                        },
                        valueRange = 0f..1f,
                        visibilityThreshold = 0.001f,
                        backdrop = backdrop,
                        modifier = Modifier.fillMaxSize().align(Alignment.Center)
                    )
                    Kind.BUTTON -> LiquidButton(
                        onClick = { controller.target.performClick() },
                        backdrop = backdrop,
                        modifier = Modifier.fillMaxSize(),
                        isInteractive = false,
                        tint = Color.White.copy(alpha = 0.045f)
                    ) {}
                    Kind.NAVIGATION -> LiquidBottomTabs(
                        selectedTabIndex = { controller.selectedIndex.intValue },
                        onTabSelected = { index ->
                            (controller.target as? ViewGroup)?.getChildAt(index)?.performClick()
                        },
                        backdrop = backdrop,
                        tabsCount = controller.tabCount,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        repeat(controller.tabCount) { LiquidBottomTab(onClick = {}) {} }
                    }
                }
            }
        }
    }
}
