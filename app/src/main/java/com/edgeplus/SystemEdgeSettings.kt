package com.edgeplus

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.DeadObjectException
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.Executors

internal object SystemEdgeSettings {
    private const val LOCAL_PREFS = "edgeplus_system_edge_settings"
    private const val UNCONFIRMED_ENABLE = "unconfirmed_enable"
    private const val SYSTEM_UI = "com.android.systemui"

    enum class Connection {
        DISCONNECTED, CHECKING, UNSUPPORTED, SCOPE_MISSING, UNKNOWN, READY
    }

    data class Saved(val config: SystemEdgeConfig, val needsReset: Boolean)

    data class State(
        val saved: Saved,
        val connection: Connection,
        val busy: Boolean,
        val error: String?
    ) {
        val canToggle: Boolean
            get() = !busy && !saved.needsReset &&
                (connection == Connection.READY || (saved.config.enabled && connection != Connection.DISCONNECTED))
        val canReset: Boolean
            get() = !busy && saved.needsReset && connection != Connection.DISCONNECTED
        val canEdit: Boolean
            get() = !busy && !saved.needsReset &&
                (!saved.config.enabled || connection == Connection.READY)
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val observers = mutableSetOf<() -> Unit>()
    private var registered = false
    private var connection = Connection.DISCONNECTED
    private var pending: Saved? = null
    private var error: String? = null

    @Volatile
    private var service: XposedService? = null

    @Volatile
    private var changingMode = false

    fun isEnabled(context: Context): Boolean {
        val prefs = localPrefs(context)
        return changingMode || prefs.getBoolean(UNCONFIRMED_ENABLE, false) || readConfig(prefs).enabled
    }

    fun state(context: Context): State = State(
        pending ?: readSaved(localPrefs(context)), connection, pending != null, error
    )

    fun observe(observer: () -> Unit) {
        observers.add(observer)
        if (!registered) {
            registered = true
            XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
                override fun onServiceBind(service: XposedService) {
                    main.post {
                        this@SystemEdgeSettings.service = service
                        connection = Connection.CHECKING
                        notifyObservers()
                        refresh()
                    }
                }

                override fun onServiceDied(service: XposedService) {
                    main.post {
                        if (this@SystemEdgeSettings.service !== service) return@post
                        this@SystemEdgeSettings.service = null
                        connection = Connection.DISCONNECTED
                        notifyObservers()
                    }
                }
            })
        }
        observer()
    }

    fun removeObserver(observer: () -> Unit) {
        observers.remove(observer)
    }

    fun refresh() {
        val target = service ?: return
        worker.execute {
            val result = checkScope(target)
            main.post {
                if (service !== target) return@post
                if (result == Connection.DISCONNECTED) service = null
                connection = result
                notifyObservers()
            }
        }
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val state = state(context)
        if (!state.canToggle || state.saved.config.enabled == enabled) return
        publish(context.applicationContext, state.saved, state.saved.config.copy(enabled = enabled), true)
    }

    fun reset(context: Context) {
        val state = state(context)
        if (!state.canReset) return
        publish(context.applicationContext, state.saved, state.saved.config.copy(enabled = false), true)
    }

    fun setDiagonalAngle(context: Context, degrees: Int): Boolean {
        val state = state(context)
        if (!state.canEdit || degrees !in SystemEdgeConfig.MIN_DIAGONAL_ANGLE..SystemEdgeConfig.MAX_DIAGONAL_ANGLE ||
            state.saved.config.diagonalAngleDegrees == degrees
        ) return false
        publish(context.applicationContext, state.saved, state.saved.config.copy(diagonalAngleDegrees = degrees), false)
        return true
    }

    fun setAction(context: Context, left: Boolean, direction: EdgeDirection, level: EdgeLevel, action: Action?) {
        if (action !in SystemEdgeConfig.availableActions && !(action == null && level == EdgeLevel.LONG)) return
        val state = state(context)
        val current = state.saved.config
        if (!state.canEdit || current.mapping(left, direction, level) == action) return
        publish(context.applicationContext, state.saved, current.withAction(left, direction, level, action), false)
    }

    private fun publish(context: Context, previous: Saved, next: SystemEdgeConfig, modeChange: Boolean) {
        val target = service
        if ((modeChange || next.enabled) && target == null) return
        pending = previous
        changingMode = modeChange
        error = null
        notifyObservers()

        val enable = modeChange && next.enabled
        val submit = {
            worker.execute {
                val message = save(context, target, previous, next, modeChange)
                main.post {
                    finish(message)
                    if (target != null && message != null) refresh()
                }
            }
        }
        if (!enable) {
            submit()
            return
        }
        try {
            context.stopService(Intent(context, FloatingService::class.java))
        } catch (_: RuntimeException) {
            finish("Could not stop the floating button. System edge controls were not enabled.")
            return
        }
        afterOverlayStops(SystemClock.uptimeMillis() + 3_000, submit)
    }

    private fun afterOverlayStops(deadline: Long, submit: () -> Unit) {
        when {
            !FloatingService.isRunning -> submit()
            SystemClock.uptimeMillis() >= deadline ->
                finish("The floating button did not stop. System edge controls were not enabled.")
            else -> main.postDelayed({ afterOverlayStops(deadline, submit) }, 32)
        }
    }

    private fun save(
        context: Context,
        target: XposedService?,
        previous: Saved,
        next: SystemEdgeConfig,
        modeChange: Boolean
    ): String? {
        val local = localPrefs(context)
        if (!modeChange && !next.enabled) {
            if (writeLocal(local, next)) return null
            writeLocal(local, previous.config)
            return "Could not save the gesture mapping."
        }

        val enable = modeChange && next.enabled
        if (target == null || target !== service) return "Xposed disconnected. No changes were saved."
        if (next.enabled && checkScope(target) != Connection.READY) {
            return "Could not verify System UI access. No changes were saved."
        }
        val remote = runCatching { target.getRemotePreferences(SystemEdgeConfig.PREF_GROUP) }.getOrNull()
            ?: return "Could not open Xposed settings. No changes were saved."
        if (target !== service) return "Xposed disconnected. No changes were saved."
        if (enable && !runCatching { local.edit().putBoolean(UNCONFIRMED_ENABLE, true).commit() }.getOrDefault(false)) {
            writeLocal(local, previous.config)
            return "Could not save local settings. System edge controls were not enabled."
        }

        val published = writeRemote(remote, next)
        if (published && writeLocal(local, next)) return null
        if (enable) {
            val reverted = target === service && writeRemote(remote, previous.config)
            val saved = writeLocal(local, previous.config, needsReset = !reverted)
            if (!reverted || !saved) {
                writeLocal(local, previous.config, needsReset = true)
                return "Xposed did not confirm activation. Reset system edges before starting the floating button."
            }
        } else if (published) {
            writeLocal(local, previous.config, previous.needsReset)
            if (!modeChange) writeRemote(remote, previous.config)
        }
        return if (published) "Could not save local settings. Try again."
        else "Xposed did not confirm the change. Try again when connected."
    }

    private fun checkScope(target: XposedService): Connection = try {
        val required = XposedService.PROP_CAP_SYSTEM or XposedService.PROP_CAP_REMOTE
        when {
            target.apiVersion < XposedService.API_102 -> Connection.UNSUPPORTED
            (target.frameworkProperties and required) != required -> Connection.UNSUPPORTED
            SYSTEM_UI !in target.scope -> Connection.SCOPE_MISSING
            else -> Connection.READY
        }
    } catch (e: RuntimeException) {
        if (e.cause is DeadObjectException) Connection.DISCONNECTED else Connection.UNKNOWN
    }

    private fun writeRemote(prefs: SharedPreferences, config: SystemEdgeConfig): Boolean = runCatching {
        prefs.edit().putString(SystemEdgeConfig.PREF_KEY, config.encode()).commit()
    }.getOrDefault(false)

    private fun writeLocal(prefs: SharedPreferences, config: SystemEdgeConfig, needsReset: Boolean = false): Boolean =
        runCatching {
            prefs.edit()
                .putString(SystemEdgeConfig.PREF_KEY, config.encode())
                .putBoolean(UNCONFIRMED_ENABLE, needsReset)
                .commit()
        }.getOrDefault(false)

    private fun localPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(LOCAL_PREFS, Context.MODE_PRIVATE)

    private fun readSaved(prefs: SharedPreferences): Saved =
        Saved(readConfig(prefs), prefs.getBoolean(UNCONFIRMED_ENABLE, false))

    private fun readConfig(prefs: SharedPreferences): SystemEdgeConfig =
        SystemEdgeConfig.decode(prefs.getString(SystemEdgeConfig.PREF_KEY, null))

    private fun finish(message: String?) {
        pending = null
        changingMode = false
        error = message
        notifyObservers()
    }

    private fun notifyObservers() {
        observers.toList().forEach { it() }
    }
}
