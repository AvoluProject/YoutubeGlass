package com.avoluproject.youtubeglass.hooks

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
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
    private const val MAX_CONTROLS = 8
    private const val CAPTURE_INTERVAL_MS = 1_200L
    private const val MAX_CAPTURE_PIXELS = 12_000_000L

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

    private fun config(): Config = try {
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
        XposedBridge.log("YouTubeGlass: preferences unavailable; safe mode enabled: ${t.message}")
        Config(false, false, false, false, false, 0.92f)
    }

    fun install(activity: Activity) {
        if (activity.packageName != TARGET_PACKAGE || activity.isFinishing || activity.isDestroyed) return
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val cfg = config()
        val current = activities[activity]?.get()
        if (current != null) {
            current.refreshConfig(cfg)
            current.scan()
            return
        }
        if (!cfg.enabled) return
        try {
            val state = ActivityState(activity, content, cfg)
            activities[activity] = WeakReference(state)
            state.start()
            XposedBridge.log("YouTubeGlass: attached to ${activity.javaClass.name}")
        } catch (t: Throwable) {
            activities.remove(activity)
            XposedBridge.log("YouTubeGlass: attach skipped: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    fun dispose(activity: Activity) {
        try {
            activities.remove(activity)?.get()?.dispose()
        } catch (t: Throwable) {
            XposedBridge.log("YouTubeGlass: dispose failed: ${t.message}")
        }
    }

    fun onControlChanged(view: View) {
        try {
            var current: View? = view
            while (current != null) {
                val node = current
                synchronized(controllers) { controllers[node] }?.let {
                    it.refreshValue()
                    it.requestCapture()
                }
                current = node.parent as? View
            }
        } catch (t: Throwable) {
            XposedBridge.log("YouTubeGlass: control update ignored: ${t.message}")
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
        private var layoutListener: android.view.ViewTreeObserver.OnGlobalLayoutListener? = null
        private var lastCaptureAt = 0L
        private var captureQueued = false
        private var disposed = false

        fun start() {
            content.addView(
                overlay,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            layoutListener = android.view.ViewTreeObserver.OnGlobalLayoutListener {
                if (!disposed) {
                    scan()
                    requestCapture()
                }
            }
            content.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
            scan()
            requestCapture()
        }

        fun refreshConfig(next: Config) {
            cfg = next
            if (!cfg.enabled) {
                removeAll()
                overlay.visibility = View.GONE
            } else {
                overlay.visibility = View.VISIBLE
                scan()
                requestCapture()
            }
        }

        fun scan() {
            if (disposed || !cfg.enabled || content.width <= 0 || content.height <= 0) return
            val found = ArrayList<Pair<View, Kind>>()
            collect(content, found)
            val foundViews = found.mapTo(HashSet()) { it.first }

            localControllers.keys.filter { it !in foundViews || !it.isAttachedToWindow }
                .toList().forEach(::removeController)

            found.forEach { (target, kind) ->
                val controller = localControllers[target]
                if (controller == null) {
                    if (localControllers.size < MAX_CONTROLS) addController(target, kind)
                } else {
                    controller.intensity = cfg.intensity
                    controller.refreshValue()
                    updateControllerGeometry(controller)
                }
            }
            if (overlay.parent === content && content.childCount > 0 &&
                content.getChildAt(content.childCount - 1) !== overlay
            ) overlay.bringToFront()
        }

        private fun collect(view: View, out: MutableList<Pair<View, Kind>>) {
            if (out.size >= MAX_CONTROLS || view === overlay || view.visibility != View.VISIBLE) return
            if (view is SurfaceView || view is TextureView || view is WebView) return
            val className = view.javaClass.name
            if (className.startsWith("androidx.compose.") || className.contains("ComposeView")) return

            val kind = classify(view)
            if (kind != null) {
                out += view to kind
                if (kind == Kind.NAVIGATION) return
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    if (out.size >= MAX_CONTROLS) break
                    collect(view.getChildAt(i), out)
                }
            }
        }

        private fun classify(view: View): Kind? {
            val density = view.resources.displayMetrics.density
            val widthDp = view.width / density
            val heightDp = view.height / density

            if (cfg.sliders && view is SeekBar && widthDp >= 100f && heightDp in 8f..120f) {
                return Kind.SLIDER
            }
            if (cfg.toggles && view is CompoundButton &&
                widthDp in 24f..160f && heightDp in 20f..100f
            ) return Kind.TOGGLE

            if (cfg.navigation && view is ViewGroup && looksLikeBottomNavigation(view)) {
                return Kind.NAVIGATION
            }
            if (cfg.buttons && view.isClickable && (view is ImageButton || view is Button) &&
                widthDp in 28f..144f && heightDp in 24f..120f && hasRecognizedButtonHost(view)
            ) return Kind.BUTTON

            return null
        }

        private fun hasRecognizedButtonHost(view: View): Boolean {
            val tokens = listOf("navigation", "bottom", "toolbar", "playercontrol", "player_control", "actionbar", "tab")
            var parent = view.parent as? View
            var depth = 0
            while (parent != null && depth < 4) {
                val className = parent.javaClass.name.lowercase()
                val idName = try {
                    if (parent.id == View.NO_ID) "" else
                        activityRef.get()?.resources?.getResourceEntryName(parent.id)?.lowercase().orEmpty()
                } catch (_: Throwable) {
                    ""
                }
                if (tokens.any { className.contains(it) || idName.contains(it) }) return true
                parent = parent.parent as? View
                depth++
            }
            return false
        }

        private fun looksLikeBottomNavigation(view: ViewGroup): Boolean {
            if (view.childCount !in 3..5) return false
            val activity = activityRef.get() ?: return false
            val idName = try {
                if (view.id == View.NO_ID) "" else activity.resources.getResourceEntryName(view.id)
            } catch (_: Throwable) {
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
            val metrics = activity.resources.displayMetrics
            return location[1] + view.height >= metrics.heightPixels * 0.70f &&
                view.width >= metrics.widthPixels * 0.45f
        }

        private fun addController(target: View, kind: Kind) {
            val activity = activityRef.get() ?: return
            if (!target.isAttachedToWindow || target.width <= 0 || target.height <= 0) return
            try {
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
                requestCapture()
            } catch (t: Throwable) {
                XposedBridge.log("YouTubeGlass: skipped view ${target.javaClass.simpleName}: ${t.javaClass.simpleName}: ${t.message}")
            }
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
            if (disposed || captureQueued || !cfg.enabled || localControllers.isEmpty()) return
            captureQueued = true
            val elapsed = SystemClock.elapsedRealtime() - lastCaptureAt
            val delay = (CAPTURE_INTERVAL_MS - elapsed).coerceAtLeast(0L)
            overlay.postDelayed({
                captureQueued = false
                if (!disposed && cfg.enabled && localControllers.isNotEmpty()) {
                    lastCaptureAt = SystemClock.elapsedRealtime()
                    captureSnapshot()
                }
            }, delay)
        }

        private fun captureSnapshot() {
            if (disposed || content.width <= 0 || content.height <= 0 || localControllers.isEmpty()) return
            if (content.width.toLong() * content.height.toLong() > MAX_CAPTURE_PIXELS) {
                XposedBridge.log("YouTubeGlass: skipped oversized backdrop capture")
                return
            }

            val savedAlpha = localControllers.keys.associateWith { it.alpha }
            val previousVisibility = overlay.visibility
            var full: Bitmap? = null
            try {
                localControllers.keys.forEach { it.alpha = 0f }
                overlay.visibility = View.INVISIBLE
                val captureBitmap = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
                full = captureBitmap
                content.draw(Canvas(captureBitmap))

                localControllers.values.toList().forEach { controller ->
                    val target = controller.target
                    if (!target.isAttachedToWindow || target.width <= 0 || target.height <= 0) return@forEach
                    val contentLocation = IntArray(2)
                    val targetLocation = IntArray(2)
                    content.getLocationOnScreen(contentLocation)
                    target.getLocationOnScreen(targetLocation)

                    val left = (targetLocation[0] - contentLocation[0]).coerceIn(0, max(0, captureBitmap.width - 1))
                    val top = (targetLocation[1] - contentLocation[1]).coerceIn(0, max(0, captureBitmap.height - 1))
                    val width = min(target.width, captureBitmap.width - left).coerceAtLeast(1)
                    val height = min(target.height, captureBitmap.height - top).coerceAtLeast(1)
                    val next = Bitmap.createBitmap(captureBitmap, left, top, width, height)
                    val previous = controller.snapshot.value
                    controller.snapshot.value = next
                    if (previous != null && previous !== next) {
                        Handler(Looper.getMainLooper()).postDelayed({
                            if (!previous.isRecycled) previous.recycle()
                        }, 1_500L)
                    }
                }
            } catch (t: Throwable) {
                XposedBridge.log("YouTubeGlass: capture skipped safely: ${t.javaClass.simpleName}: ${t.message}")
            } finally {
                full?.let { if (!it.isRecycled) it.recycle() }
                savedAlpha.forEach { (view, alpha) ->
                    try { view.alpha = alpha } catch (_: Throwable) { }
                }
                overlay.visibility = if (cfg.enabled) previousVisibility else View.GONE
                if (!disposed) overlay.bringToFront()
            }
        }

        fun updateControllerGeometry(controller: GlassController) {
            val target = controller.target
            if (!target.isAttachedToWindow || target.width <= 0 || target.height <= 0) return
            val params = controller.host.layoutParams as? FrameLayout.LayoutParams ?: return
            val targetLocation = IntArray(2)
            val contentLocation = IntArray(2)
            target.getLocationOnScreen(targetLocation)
            content.getLocationOnScreen(contentLocation)
            val left = targetLocation[0] - contentLocation[0]
            val top = targetLocation[1] - contentLocation[1]

            if (params.width == target.width && params.height == target.height &&
                params.leftMargin == left && params.topMargin == top
            ) return

            params.width = target.width
            params.height = target.height
            params.leftMargin = left
            params.topMargin = top
            controller.host.layoutParams = params
        }

        private fun removeController(target: View) {
            val controller = localControllers.remove(target) ?: return
            synchronized(controllers) { controllers.remove(target) }
            try {
                controller.host.disposeGlass()
                overlay.removeView(controller.host)
                target.alpha = controller.originalAlpha
                if (controller.kind == Kind.NAVIGATION || controller.kind == Kind.BUTTON) {
                    target.background = controller.originalBackground
                }
                val bitmap = controller.snapshot.value
                controller.snapshot.value = null
                if (bitmap != null) {
                    Handler(Looper.getMainLooper()).postDelayed({
                        if (!bitmap.isRecycled) bitmap.recycle()
                    }, 1_000L)
                }
            } catch (t: Throwable) {
                XposedBridge.log("YouTubeGlass: controller cleanup failed: ${t.message}")
            }
        }

        private fun removeAll() {
            localControllers.keys.toList().forEach(::removeController)
        }

        fun dispose() {
            if (disposed) return
            disposed = true
            try {
                layoutListener?.let {
                    if (content.viewTreeObserver.isAlive) {
                        content.viewTreeObserver.removeOnGlobalLayoutListener(it)
                    }
                }
            } catch (_: Throwable) { }
            removeAll()
            (overlay.parent as? ViewGroup)?.removeView(overlay)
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

    private class GlassLifecycleOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this)
        init {
            registry.currentState = Lifecycle.State.CREATED
            registry.currentState = Lifecycle.State.STARTED
            registry.currentState = Lifecycle.State.RESUMED
        }
        override val lifecycle: Lifecycle get() = registry
        fun destroy() { registry.currentState = Lifecycle.State.DESTROYED }
    }

    private fun attachLifecycleOwner(view: View, owner: LifecycleOwner) {
        val appTagId = view.resources.getIdentifier(
            "view_tree_lifecycle_owner",
            "id",
            view.context.packageName
        )
        val libraryTagId = if (appTagId == 0) {
            view.resources.getIdentifier(
                "view_tree_lifecycle_owner",
                "id",
                "androidx.lifecycle.runtime"
            )
        } else 0
        val tagId = if (appTagId != 0) appTagId else libraryTagId
        check(tagId != 0) { "AndroidX lifecycle owner tag resource was not found" }
        view.setTag(tagId, owner)
    }
    private class ForwardingGlassComposeView(
        activity: Activity,
        private val target: View
    ) : FrameLayout(activity) {
        private val lifecycleOwner = GlassLifecycleOwner()
        private val composeView = ComposeView(activity)

        init {
            attachLifecycleOwner(composeView, lifecycleOwner)
            composeView.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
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

        fun disposeGlass() {
            try { composeView.disposeComposition() } catch (_: Throwable) { }
            lifecycleOwner.destroy()
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            // Give the original Compose Liquid Glass control first chance to handle its gesture.
            try {
                if (super.dispatchTouchEvent(event)) return true
            } catch (t: Throwable) {
                XposedBridge.log("YouTubeGlass: Compose touch dispatch ignored: ${t.javaClass.simpleName}")
            }

            // Preserve native YouTube behavior when the glass surface does not consume the event.
            val copy = MotionEvent.obtain(event)
            try {
                val hostLocation = IntArray(2)
                val targetLocation = IntArray(2)
                getLocationOnScreen(hostLocation)
                target.getLocationOnScreen(targetLocation)
                copy.offsetLocation(
                    (hostLocation[0] - targetLocation[0]).toFloat(),
                    (hostLocation[1] - targetLocation[1]).toFloat()
                )
                return target.dispatchTouchEvent(copy)
            } catch (t: Throwable) {
                XposedBridge.log("YouTubeGlass: native touch forwarding ignored: ${t.javaClass.simpleName}")
                return false
            } finally {
                copy.recycle()
            }
        }
    }

    private class GlassController(
        private val activityState: ActivityState,
        val target: View,
        val kind: Kind,
        var intensity: Float
    ) {
        lateinit var host: ForwardingGlassComposeView
        val originalAlpha = target.alpha
        val originalBackground: Drawable? = target.background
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
        val currentBitmap = bitmap
        val alpha = controller.intensity.coerceIn(0.2f, 1f)
        Box(Modifier.fillMaxSize()) {
            if (currentBitmap != null && !currentBitmap.isRecycled) {
                Image(
                    bitmap = currentBitmap.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().layerBackdrop(backdrop),
                    contentScale = ContentScale.FillBounds
                )
            } else {
                Box(
                    Modifier.fillMaxSize()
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
                            controller.refreshValue()
                            controller.requestCapture()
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
 + "id")
                .getField("view_tree_lifecycle_owner")
                .getInt(null)
        }.getOrElse {
            view.resources.getIdentifier(
                "view_tree_lifecycle_owner",
                "id",
                view.context.packageName
            )
        }
        check(tagId != 0) { "AndroidX lifecycle owner tag resource was not found" }
        view.setTag(tagId, owner)
    }

    private class ForwardingGlassComposeView(
        activity: Activity,
        private val target: View
    ) : FrameLayout(activity) {
        private val lifecycleOwner = GlassLifecycleOwner()
        private val composeView = ComposeView(activity)

        init {
            attachLifecycleOwner(composeView, lifecycleOwner)
            composeView.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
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

        fun disposeGlass() {
            try { composeView.disposeComposition() } catch (_: Throwable) { }
            lifecycleOwner.destroy()
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            val copy = MotionEvent.obtain(event)
            try {
                val hostLocation = IntArray(2)
                val targetLocation = IntArray(2)
                getLocationOnScreen(hostLocation)
                target.getLocationOnScreen(targetLocation)
                copy.offsetLocation(
                    (hostLocation[0] - targetLocation[0]).toFloat(),
                    (hostLocation[1] - targetLocation[1]).toFloat()
                )
                return target.dispatchTouchEvent(copy)
            } catch (t: Throwable) {
                XposedBridge.log("YouTubeGlass: touch forwarding ignored: ${t.javaClass.simpleName}")
                return false
            } finally {
                copy.recycle()
            }
        }
    }

    private class GlassController(
        private val activityState: ActivityState,
        val target: View,
        val kind: Kind,
        var intensity: Float
    ) {
        lateinit var host: ForwardingGlassComposeView
        val originalAlpha = target.alpha
        val originalBackground: Drawable? = target.background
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
        val currentBitmap = bitmap
        val alpha = controller.intensity.coerceIn(0.2f, 1f)
        Box(Modifier.fillMaxSize()) {
            if (currentBitmap != null && !currentBitmap.isRecycled) {
                Image(
                    bitmap = currentBitmap.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().layerBackdrop(backdrop),
                    contentScale = ContentScale.FillBounds
                )
            } else {
                Box(
                    Modifier.fillMaxSize()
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
                            controller.refreshValue()
                            controller.requestCapture()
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
