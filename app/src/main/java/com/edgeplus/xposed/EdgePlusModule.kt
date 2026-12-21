package com.edgeplus.xposed

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Point
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.edgeplus.Action
import com.edgeplus.EdgeDirection
import com.edgeplus.EdgeLevel
import com.edgeplus.EdgeSwipe
import com.edgeplus.SystemEdgeFeedback
import com.edgeplus.SystemEdgeActionReceiver
import com.edgeplus.SystemEdgeConfig
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

class EdgePlusModule : XposedModule() {
    private val attempted = AtomicBoolean()
    private val disabled = AtomicBoolean()

    @Volatile
    private var inSystemUi = false

    @Volatile
    private var config: SystemEdgeConfig? = null

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key == null || key == SystemEdgeConfig.PREF_KEY) refreshConfig(prefs)
    }

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        inSystemUi = param.processName == SYSTEM_UI
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (Build.VERSION.SDK_INT != 37 || !inSystemUi || param.packageName != SYSTEM_UI ||
            !attempted.compareAndSet(false, true)
        ) return

        try {
            check(apiVersion >= XposedInterface.API_102)
            val target = resolveTarget(param.classLoader)
            val prefs = getRemotePreferences(SystemEdgeConfig.PREF_GROUP)
            prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
            refreshConfig(prefs)
            if (disabled.get()) return

            val recorder = if (target.mode == "optimized") resolveScreenRecorder(param.classLoader) else null
            val remapper = Remapper(target, resolvePanelFeedback(param.classLoader), recorder)
            hook(target.motion)
                .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                .intercept(remapper::intercept)
            log(Log.INFO, TAG, "SystemUI side-edge remap ready (${target.mode})")
        } catch (error: Throwable) {
            disable("SystemUI side-edge remap unavailable", error)
        }
    }

    @Synchronized
    private fun refreshConfig(prefs: SharedPreferences) {
        if (disabled.get()) return
        try {
            config = SystemEdgeConfig.decode(prefs.getString(SystemEdgeConfig.PREF_KEY, null))
        } catch (error: Throwable) {
            disable("Side-edge preferences unavailable", error)
        }
    }

    private fun disable(message: String, error: Throwable) {
        if (disabled.compareAndSet(false, true)) {
            runCatching { log(Log.ERROR, TAG, message, error) }
        }
    }

    private fun resolveScreenRecorder(loader: ClassLoader): ScreenRecorder? = try {
        ScreenRecorder(loader)
    } catch (error: Exception) {
        log(Log.WARN, TAG, "Direct screen recording unavailable", error)
        null
    }

    private fun resolvePanelFeedback(loader: ClassLoader): PanelFeedback? = try {
        PanelFeedback(loader)
    } catch (error: Exception) {
        log(Log.WARN, TAG, "Native side-edge feedback unavailable", error)
        null
    }

    private inner class Remapper(
        private val target: Target,
        private var panelFeedback: PanelFeedback?,
        private val recorder: ScreenRecorder?
    ) {
        private val injector by lazy { NavKeys() }
        private var down: Down? = null
        private var tiltedPanel: WeakReference<View>? = null

        fun intercept(chain: XposedInterface.Chain): Any? {
            val event = chain.getArg(0) as? MotionEvent ?: return chain.proceed()
            if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                resetIndicator()
            }
            val settings = config
            if (disabled.get() || settings?.enabled != true) {
                down = null
                return chain.proceed()
            }

            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                down = null
                val result = chain.proceed()
                try {
                    down = trackDown(chain, event, settings)
                } catch (error: Throwable) {
                    disable("Stock side-edge tracking incompatible", error)
                }
                return result
            }

            val start = down ?: return chain.proceed()
            if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                val adjusted = try {
                    if (start.settings !== settings || !start.matches(event)) {
                        down = null
                        null
                    } else {
                        prepareFrozenEvent(chain, event, start)
                    }
                } catch (error: Throwable) {
                    down = null
                    disable("Stock side-edge tracking incompatible", error)
                    null
                }
                val result = if (adjusted == null) chain.proceed() else try {
                    chain.proceed(arrayOf(adjusted))
                } finally {
                    adjusted.recycle()
                }
                if (down === start) updateFeedback(event, start, moveIndicator = true)
                return result
            }
            down = null
            val performAction = try {
                if (start.settings !== settings || !start.matches(event)) {
                    down = null
                    null
                } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                    prepareAction(chain, event, start)
                } else {
                    null
                }
            } catch (error: Throwable) {
                down = null
                disable("Stock side-edge tracking incompatible", error)
                null
            }
            if (disabled.get() || config !== settings) return chain.proceed()
            if (event.actionMasked == MotionEvent.ACTION_UP) updateFeedback(event, start, moveIndicator = false)
            if (performAction == null) return proceedWithFrozenRelease(chain, event, start)

            try {
                target.cancel.invoke(start.handler, event)
            } catch (error: Throwable) {
                disable("Stock side-edge cancellation failed", error)
                return target.consumedResult
            }
            try {
                performAction()
            } catch (error: Throwable) {
                runCatching { log(Log.ERROR, TAG, "Custom side-edge action failed", error) }
            }
            return target.consumedResult
        }

        private fun trackDown(
            chain: XposedInterface.Chain,
            event: MotionEvent,
            settings: SystemEdgeConfig
        ): Down? {
            if (!isSingleFinger(event) || target.displayId(event) != Display.DEFAULT_DISPLAY) return null
            val handler = target.handler(chain) ?: return null
            if (!target.isAllowed(handler)) return null
            val context = target.context.get(handler) as Context
            val density = context.resources.displayMetrics.density
            if (!density.isFinite() || density <= 0f) return null
            return Down(handler, settings, target.left.getBoolean(handler), density,
                event.x, event.y, event.downTime, event.deviceId, event.getPointerId(0))
        }

        private fun Down.matches(event: MotionEvent): Boolean =
            event.downTime == time && event.deviceId == device && isSingleFinger(event) &&
                event.getPointerId(0) == pointer && target.displayId(event) == Display.DEFAULT_DISPLAY

        private fun prepareFrozenEvent(chain: XposedInterface.Chain, event: MotionEvent, start: Down): MotionEvent? {
            if (target.handler(chain) !== start.handler || !target.isAllowed(start.handler)) return null
            if (target.threshold.getBoolean(start.handler)) start.frozen = true
            if (!start.frozen) {
                val inward = if (start.left) event.x - start.x else start.x - event.x
                if (!SystemEdgeConfig.shouldFreezeVertical(
                        inward / start.density,
                        (event.y - start.y) / start.density,
                        target.touchSlop.getFloat(start.handler) / start.density
                    )
                ) return null
            }
            return freezeCopy(event, start)
        }

        private fun freezeCopy(event: MotionEvent, start: Down): MotionEvent {
            val frozen = MotionEvent.obtain(event)
            try {
                frozen.setLocation(event.x, start.y)
                return frozen
            } catch (error: Throwable) {
                frozen.recycle()
                throw error
            }
        }

        private fun proceedWithFrozenRelease(chain: XposedInterface.Chain, event: MotionEvent, start: Down): Any? {
            val frozen = try {
                if (start.frozen && event.actionMasked == MotionEvent.ACTION_UP && start.matches(event)) {
                    freezeCopy(event, start)
                } else {
                    null
                }
            } catch (error: Throwable) {
                disable("Stock side-edge tracking incompatible", error)
                null
            }
            return if (frozen == null) chain.proceed() else try {
                chain.proceed(arrayOf(frozen))
            } finally {
                frozen.recycle()
            }
        }

        private fun updateFeedback(event: MotionEvent, start: Down, moveIndicator: Boolean) {
            val feedback = panelFeedback ?: return
            if (disabled.get() || config !== start.settings) return
            try {
                if (!start.matches(event) || !target.isAllowed(start.handler) ||
                    target.left.getBoolean(start.handler) != start.left
                ) return
                val display = target.defaultDisplayHandler(start.handler) ?: return
                val controller = feedback.controller(display) ?: return
                val panel = feedback.panel(controller) ?: return
                if (moveIndicator && panel.isShown && feedback.isTracking(controller)) {
                    val inward = if (start.left) event.x - start.x else start.x - event.x
                    if (start.feedback.updateTilt(inward / start.density, (event.y - start.y) / start.density, start.settings.diagonalAngleDegrees)) {
                        feedback.applyTilt(panel, start.feedback.tilt, start.left)
                        tiltedPanel = if (start.feedback.tilt == EdgeDirection.INWARD) null else WeakReference(panel)
                    }
                }
                if (!target.threshold.getBoolean(start.handler)) return
                val swipe = start.swipe(event)
                if (swipe != null && feedback.hapticsEnabled(controller) &&
                    start.feedback.enterLong(swipe.level, start.settings.action(start.left, swipe.direction, swipe.level))
                ) panel.performHapticFeedback(HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE)
            } catch (error: Exception) {
                panelFeedback = null
                runCatching { log(Log.WARN, TAG, "Native side-edge feedback unavailable", error) }
            }
        }

        private fun resetIndicator() {
            val panel = tiltedPanel?.get() ?: return
            tiltedPanel = null
            try {
                panel.rotation = 0f
            } catch (error: Exception) {
                panelFeedback = null
                runCatching { log(Log.WARN, TAG, "Native side-edge feedback unavailable", error) }
            }
        }

        private fun Down.swipe(event: MotionEvent): EdgeSwipe? {
            val inward = if (left) event.x - x else x - event.x
            return feedback.resolveSwipe(inward / density, (event.y - y) / density, settings.diagonalAngleDegrees)
        }

        private fun prepareAction(chain: XposedInterface.Chain, event: MotionEvent, start: Down): (() -> Unit)? {
            if (target.handler(chain) !== start.handler || !target.isAllowed(start.handler) ||
                !target.threshold.getBoolean(start.handler) || target.left.getBoolean(start.handler) != start.left
            ) return null
            val swipe = start.swipe(event) ?: return null
            val flags = target.sysUiFlags.getLong(start.handler)
            return when (val action = start.settings.action(start.left, swipe.direction, swipe.level)) {
                Action.BACK, Action.SWITCH_SIDE -> null
                Action.NONE -> ({})
                Action.HOME -> if (flags and HOME_DISABLED == 0L) prepareNavAction(start, KeyEvent.KEYCODE_HOME) else null
                Action.RECENTS -> if (flags and RECENTS_DISABLED == 0L) prepareNavAction(start, KeyEvent.KEYCODE_APP_SWITCH) else null
                Action.SCREEN_OFF -> {
                    val direct = prepareNavAction(start, KeyEvent.KEYCODE_SLEEP)
                    val context = target.context.get(start.handler) as Context
                    ({
                        if (direct == null || runCatching { direct() }.isFailure) {
                            SystemEdgeActionReceiver.dispatch(context, action)
                        }
                    })
                }
                Action.SCREEN_RECORD -> {
                    val context = target.context.get(start.handler) as Context
                    val direct = recorder
                    if (direct != null) ({ direct.start(context) })
                    else ({ SystemEdgeActionReceiver.dispatch(context, action) })
                }
                else -> {
                    val context = target.context.get(start.handler) as Context
                    val release = if (action == Action.VOLUME_UP || action == Action.VOLUME_DOWN) {
                        Point(event.rawX.toInt(), event.rawY.toInt())
                    } else null
                    ({ SystemEdgeActionReceiver.dispatch(context, action, release) })
                }
            }
        }

        private fun prepareNavAction(start: Down, keyCode: Int): (() -> Unit)? {
            val context = target.context.get(start.handler) as Context
            return try {
                val keys = injector.prepare(context, keyCode)
                ({ injector.send(keys) })
            } catch (error: Throwable) {
                runCatching { log(Log.ERROR, TAG, "Side-edge navigation key preparation failed", error) }
                null
            }
        }
    }

    private data class Down(
        val handler: Any,
        val settings: SystemEdgeConfig,
        val left: Boolean,
        val density: Float,
        val x: Float,
        val y: Float,
        val time: Long,
        val device: Int,
        val pointer: Int,
        val feedback: SystemEdgeFeedback = SystemEdgeFeedback(),
        var frozen: Boolean = false
    )

    private class ScreenRecorder(loader: ClassLoader) {
        private val application = loader.loadClass("$SYSTEM_UI.application.impl.SystemUIApplicationImpl")
        private val componentField = application.getDeclaredField("mSysUIComponent").apply { isAccessible = true }
        private val audioSource = loader.loadClass("$SYSTEM_UI.screenrecord.ScreenRecordingAudioSource")
            .getField("INTERNAL").get(null)
        private val paramsCtor = loader.loadClass("$SYSTEM_UI.screenrecord.shared.model.ScreenRecordingParameters")
            .getDeclaredConstructor(
                loader.loadClass("$SYSTEM_UI.mediaprojection.MediaProjectionCaptureTarget"),
                audioSource!!.javaClass,
                Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType
            ).apply { isAccessible = true }
        private val startRecording = loader.loadClass("$SYSTEM_UI.screenrecord.data.repository.ScreenRecordingStartStopRepository")
            .getMethod("startRecording", paramsCtor.declaringClass)
        private val pending = AtomicBoolean()

        fun start(context: Context) {
            val policy = context.getSystemService(DevicePolicyManager::class.java)
            if (policy == null || policy.getScreenCaptureDisabled(null)) return
            if (!pending.compareAndSet(false, true)) return
            Handler(Looper.getMainLooper()).apply {
                post {
                    try {
                        launch(context)
                    } catch (error: Throwable) {
                        pending.set(false)
                        Log.w(TAG, "Direct screen recording failed", error)
                    }
                }
                postDelayed({ pending.set(false) }, PENDING_RESET_MS)
            }
        }

        private fun launch(context: Context) {
            val app = context.applicationContext
            check(application.isInstance(app))
            val component = checkNotNull(componentField.get(app))
            val ux = provide(component, "provideScreenRecordUxControllerProvider")
            val repository = provide(component, "provideScreenRecordingStartStopRepositoryProvider")
            if (ux.javaClass.getMethod("isRecording").invoke(ux) as Boolean) return
            val parameters = paramsCtor.newInstance(null, audioSource, Display.DEFAULT_DISPLAY, false, false, 0, false, false, true)
            val begin = Runnable {
                try {
                    startRecording.invoke(repository, parameters)
                } catch (error: Throwable) {
                    Log.w(TAG, "Direct screen recording could not start", error)
                }
            }
            ux.javaClass.getMethod(
                "startCountdown", Long::class.javaPrimitiveType, Long::class.javaPrimitiveType,
                Runnable::class.java, Runnable::class.java
            ).invoke(ux, COUNTDOWN_MS, COUNTDOWN_INTERVAL_MS, begin, Runnable {})
        }

        private fun provide(component: Any, name: String): Any {
            val provider = component.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(component)
            return checkNotNull(provider?.javaClass?.getMethod("get")?.apply { isAccessible = true }?.invoke(provider))
        }
    }

    private class PanelFeedback(loader: ClassLoader) {
        private val displayHandler = loader.loadClass("$GESTURAL.DisplayBackGestureHandlerImpl")
        private val controllerType = loader.loadClass("$GESTURAL.BackPanelController")
        private val panelType = loader.loadClass("$GESTURAL.BackPanel")
        private val animatedType = loader.loadClass("$GESTURAL.BackPanel\$AnimatedFloat")
        private val plugin = displayHandler.checkedField("edgeBackPlugin", controllerType)
        private val view = loader.loadClass("$SYSTEM_UI.util.ViewController").checkedField("mView", View::class.java)
        private val edgeHaptic = controllerType.checkedField("edgeHapticEnabled", Boolean::class.javaPrimitiveType!!)
        private val state = controllerType.checkedField("currentState", loader.loadClass("$GESTURAL.BackPanelController\$GestureState"))
        private val backgroundWidth = panelType.checkedField("backgroundWidth", animatedType)
        private val horizontal = panelType.checkedField("horizontalTranslation", animatedType)
        private val position = animatedType.checkedField("pos", Float::class.javaPrimitiveType!!)

        fun controller(display: Any): Any? = if (displayHandler.isInstance(display)) plugin.get(display) else null

        fun panel(controller: Any): View? = (view.get(controller) as? View)?.takeIf { panelType.isInstance(it) }

        fun hapticsEnabled(controller: Any): Boolean = edgeHaptic.getBoolean(controller)

        fun isTracking(controller: Any): Boolean = when ((state.get(controller) as? Enum<*>)?.name) {
            "ENTRY", "ACTIVE", "INACTIVE" -> true
            else -> false
        }

        fun applyTilt(panel: View, tilt: EdgeDirection, left: Boolean) {
            val arrowX = position.getFloat(horizontal.get(panel)) + position.getFloat(backgroundWidth.get(panel)) / 2f
            panel.pivotX = if (left) arrowX else panel.width - arrowX
            panel.pivotY = panel.height / 2f
            panel.rotation = SystemEdgeFeedback.rotationFor(tilt, left)
        }
    }

    private class Target(
        val motion: Method,
        val capturedHandler: Field?,
        val consumedResult: Any?,
        val mode: String,
        val handlerType: Class<*>
    ) {
        val cancel = handlerType.checkedMethod("cancelGesture", Void.TYPE, MotionEvent::class.java)
        val left = handlerType.checkedField("mIsOnLeftEdge", Boolean::class.javaPrimitiveType!!)
        val threshold = handlerType.checkedField("mThresholdCrossed", Boolean::class.javaPrimitiveType!!)
        val touchSlop = handlerType.checkedField("mTouchSlop", Float::class.javaPrimitiveType!!)
        val context = handlerType.checkedField("mContext", Context::class.java)
        val sysUiFlags = handlerType.checkedField("mSysUiFlags", Long::class.javaPrimitiveType!!)
        private val allowed = handlerType.checkedField("mAllowGesture", Boolean::class.javaPrimitiveType!!)
        private val trackpad = handlerType.checkedField("mIsTrackpadThreeFingerSwipe", Boolean::class.javaPrimitiveType!!)
        private val rejected = handlerType.checkedField("mInRejectedExclusion", Boolean::class.javaPrimitiveType!!)
        private val transientNav = handlerType.checkedField("mIsNavBarShownTransiently", Boolean::class.javaPrimitiveType!!)
        private val longSwipe = handlerType.checkedField("mIsLongSwipeEnabled", Boolean::class.javaPrimitiveType!!)
        private val displays = handlerType.checkedField("mDisplayBackGestureHandlers", Map::class.java)
        private val getDisplayId = MotionEvent::class.java.checkedMethod("getDisplayId", Int::class.javaPrimitiveType!!)

        fun handler(chain: XposedInterface.Chain): Any? {
            val receiver = chain.thisObject ?: return null
            return handlerType.cast(if (capturedHandler != null) capturedHandler.get(receiver) else receiver)
        }

        fun displayId(event: MotionEvent): Int = getDisplayId.invoke(event) as Int

        fun defaultDisplayHandler(handler: Any): Any? = (displays.get(handler) as Map<*, *>)[Display.DEFAULT_DISPLAY]

        fun isAllowed(handler: Any): Boolean = allowed.getBoolean(handler) &&
            !trackpad.getBoolean(handler) && !rejected.getBoolean(handler) &&
            !transientNav.getBoolean(handler) && !longSwipe.getBoolean(handler) &&
            sysUiFlags.getLong(handler) and KEYGUARD_MASK == 0L &&
            defaultDisplayHandler(handler) != null
    }

    private class NavKeys {
        private val inputManager = Class.forName("android.hardware.input.InputManagerGlobal", false, null)
        private val inject = inputManager.checkedMethod(
            "injectInputEvent", Boolean::class.javaPrimitiveType!!, InputEvent::class.java, Int::class.javaPrimitiveType!!
        )
        private val instance = checkNotNull(inputManager.getDeclaredMethod("getInstance").also {
            check(Modifier.isStatic(it.modifiers) && it.returnType == inputManager)
        }.invoke(null))
        private val setDisplayId = KeyEvent::class.java.checkedMethod("setDisplayId", Void.TYPE, Int::class.javaPrimitiveType!!)
        private val source = InputDevice::class.java.getField("SOURCE_NAVIGATION_BAR").getInt(null)
        private var permissionChecked = false

        fun prepare(context: Context, keyCode: Int): NavKeyPair {
            if (!permissionChecked) {
                check(context.checkSelfPermission("android.permission.INJECT_EVENTS") == PackageManager.PERMISSION_GRANTED)
                permissionChecked = true
            }
            val now = SystemClock.uptimeMillis()
            fun key(action: Int) = KeyEvent(now, now, action, keyCode, 0, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM or KeyEvent.FLAG_VIRTUAL_HARD_KEY, source
            ).also { setDisplayId.invoke(it, Display.DEFAULT_DISPLAY) }
            return NavKeyPair(key(KeyEvent.ACTION_DOWN), key(KeyEvent.ACTION_UP))
        }

        fun send(keys: NavKeyPair) {
            check(inject.invoke(instance, keys.down, INJECT_ASYNC) == true) { "Navigation key down rejected" }
            check(inject.invoke(instance, keys.up, INJECT_ASYNC) == true) { "Navigation key up rejected" }
        }
    }

    private data class NavKeyPair(val down: KeyEvent, val up: KeyEvent)

    private companion object {
        const val TAG = "EdgePlus"
        const val SYSTEM_UI = "com.android.systemui"
        const val COUNTDOWN_MS = 100L
        const val COUNTDOWN_INTERVAL_MS = 100L
        const val PENDING_RESET_MS = 6000L
        const val GESTURAL = "$SYSTEM_UI.navigationbar.gestural"
        const val HANDLER = "$GESTURAL.EdgeBackGestureHandler"
        const val VERIFIED_INCREMENTAL = "1796630731"
        const val KEYGUARD_MASK = (1L shl 3) or (1L shl 6) or (1L shl 9)
        const val RECENTS_DISABLED = 1L shl 7
        const val HOME_DISABLED = 1L shl 8
        const val INJECT_ASYNC = 0

        fun resolveTarget(loader: ClassLoader): Target {
            val handler = Class.forName(HANDLER, false, loader)
            val motion = try {
                handler.checkedMethod("onMotionEvent", Void.TYPE, MotionEvent::class.java)
            } catch (_: NoSuchMethodException) {
                null
            }
            if (motion != null) return Target(motion, null, null, "direct", handler)

            check(Build.VERSION.INCREMENTAL == VERIFIED_INCREMENTAL) { "Unknown optimized SystemUI build" }
            val callback = Class.forName("$HANDLER\$\$ExternalSyntheticLambda20", false, loader)
            check(callback.isSynthetic && callback.interfaces.any { it.name == "kotlin.jvm.functions.Function1" })
            val unit = Class.forName("kotlin.Unit", false, callback.classLoader).getField("INSTANCE").get(null)
            return Target(callback.checkedMethod("invoke", Any::class.java, Any::class.java),
                callback.checkedField("f\$0", handler), checkNotNull(unit), "optimized", handler)
        }

        fun isSingleFinger(event: MotionEvent): Boolean = event.pointerCount == 1 && event.deviceId >= 0 &&
            event.source == InputDevice.SOURCE_TOUCHSCREEN && event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER &&
            event.flags and MotionEvent.FLAG_CANCELED == 0

        fun Class<*>.checkedMethod(name: String, returns: Class<*>, vararg parameters: Class<*>): Method =
            getDeclaredMethod(name, *parameters).also {
                check(it.returnType == returns && !Modifier.isStatic(it.modifiers)) { "Unexpected method: $name" }
                it.isAccessible = true
            }

        fun Class<*>.checkedField(name: String, type: Class<*>): Field = getDeclaredField(name).also {
            check(it.type == type && !Modifier.isStatic(it.modifiers)) { "Unexpected field: $name" }
            it.isAccessible = true
        }
    }
}
