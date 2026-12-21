package com.edgeplus

import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.edgeplus.SystemEdgeSettings.Connection

class MainActivity : Activity() {
    private lateinit var page: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var mode: ToggleRow
    private lateinit var detail: SettingRow
    private lateinit var error: TextView
    private lateinit var reset: SettingRow
    private lateinit var diagonalRow: SettingRow
    private lateinit var previewFrame: LinearLayout
    private var floating = true
    private var left = true
    private var dialog: Dialog? = null
    private var refreshDialog: (() -> Unit)? = null
    private var checkingRoot = false
    private var request = 0
    private var starting = false
    private var stopping = false
    private var awaitingPermission = false
    private val systemRows = mutableMapOf<Pair<EdgeDirection, EdgeLevel>, SettingRow>()
    private val edgeObserver: () -> Unit = { refresh() }
    private val serviceObserver: (Boolean) -> Unit = { running ->
        if (starting && !running) message("The floating button could not start. Check display permissions.")
        starting = false
        stopping = false
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        floating = savedInstanceState?.getBoolean("floating") ?: !SystemEdgeSettings.isEnabled(this)
        left = savedInstanceState?.getBoolean("left") ?: true
        awaitingPermission = savedInstanceState?.getBoolean("permission") ?: false
        val display = currentDisplay()
        display?.supportedModes?.maxByOrNull { it.refreshRate }?.let { fastest ->
            window.attributes = window.attributes.apply { preferredDisplayModeId = fastest.modeId }
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        val body = column().apply {
            val gutter = if (resources.configuration.screenWidthDp < 360) 14 else 20
            pad(gutter, 0)
            place(row().apply {
                place(Glyph(context, Icon.MARK, Mint), dp(34), dp(34), end = 8)
                place(textView("EdgePlus", 28, weight = 650).apply {
                    letterSpacing = -0.04f
                    isAccessibilityHeading = true
                }, 0, weight = 1f)
                place(iconButton(Icon.SETTINGS, "Settings and permissions") { settings() }, dp(48), dp(48))
            }, top = 14)
            place(Selector(context, "Floating button", "System edges", floating, Icon.BUTTON to Icon.EDGES) {
                floating = it
                buildPage()
                scroll.scrollTo(0, 0)
            }, top = 20)
            page = column()
            place(page, top = 16)
        }
        val center = FrameLayout(this).apply {
            val width = if (resources.configuration.screenWidthDp > 600) dp(600) else MATCH_PARENT
            setPadding(0, 0, 0, dp(24))
            addView(body, FrameLayout.LayoutParams(width, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        }
        scroll = ScrollView(this).apply {
            addView(center)
            isVerticalScrollBarEnabled = false
            setBackgroundColor(Ink)
            setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                        insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                }
                insets
            }
        }
        setContentView(scroll)
        buildPage()
        SystemEdgeSettings.observe(edgeObserver)
        val offset = savedInstanceState?.getInt("scroll") ?: 0
        if (offset > 0) scroll.post { scroll.scrollTo(0, offset) }
    }

    private fun buildPage() {
        page.removeAllViews()
        systemRows.clear()
        val title = if (floating) "Floating button" else "System edges"
        mode = ToggleRow(this, title) { on ->
            if (floating) toggleButton(on) else SystemEdgeSettings.setEnabled(this, on)
        }
        previewFrame = column()
        previewFrame.place(EdgePreview(this, floating, !floating && left))
        page.place(column(Panel, 26).apply {
            place(previewFrame)
            place(mode)
        })
        if (floating) buildButtonPage() else buildEdgePage()
        refresh()
    }

    private fun buildButtonPage() {
        detail = SettingRow(this, "Appearance", Icon.TUNE) { appearance() }
        page.place(column(Panel).apply { place(detail) }, top = 12)
        page.section("Tap actions")
        val taps = column(Panel)
        val swipes = column(Panel)
        for (gesture in Gesture.entries) {
            val icon = when (gesture) {
                Gesture.SINGLE_TAP -> Icon.TAP
                Gesture.DOUBLE_TAP -> Icon.DOUBLE
                Gesture.TRIPLE_TAP -> Icon.TRIPLE
                Gesture.SWIPE_INWARD -> Icon.INWARD
                Gesture.SWIPE_DIAGONAL_UP -> Icon.DIAGONAL_UP
                Gesture.SWIPE_DIAGONAL_DOWN -> Icon.DIAGONAL_DOWN
                Gesture.SWIPE_UP -> Icon.UP
                Gesture.SWIPE_DOWN -> Icon.DOWN
            }
            val group = if (gesture in Gesture.SINGLE_TAP..Gesture.TRIPLE_TAP) taps else swipes
            if (group.childCount > 0) group.divider(52)
            lateinit var row: SettingRow
            row = SettingRow(this, gesture.title, icon) {
                pickAction(gesture.title, if (group === taps) "Tap action" else "Swipe action",
                    Action.entries, Prefs.getAction(this, gesture)) { action ->
                    if (action != null) {
                        Prefs.setAction(this, gesture, action)
                        row.showValue(action.title)
                    }
                }
            }
            row.showValue(Prefs.getAction(this, gesture).title)
            group.place(row)
        }
        page.place(taps)
        page.section("Swipe actions")
        page.place(swipes)
        page.place(textView("Hold the floating button and drag it to either edge of your screen.", 14, Muted), top = 14, start = 4, end = 4)
    }

    private fun buildEdgePage() {
        detail = SettingRow(this, "Xposed setup", Icon.EDGES) { edgeSetup() }
        reset = SettingRow(this, "Reset system edges to off") { SystemEdgeSettings.reset(this) }
        error = textView("", 14, Amber).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        page.place(column(Panel).apply {
            place(detail)
            place(reset)
        }, top = 12)
        page.place(error, top = 12, start = 4, end = 4)
        page.place(Selector(this, "Left edge", "Right edge", left) {
            left = it
            previewFrame.removeAllViews()
            previewFrame.place(EdgePreview(this, false, left))
            refresh()
        }, top = 24)
        for (level in EdgeLevel.entries) {
            page.section("${level.title} swipes")
            val group = column(Panel)
            for (direction in EdgeDirection.entries) {
                val icon = when (direction) {
                    EdgeDirection.INWARD -> Icon.INWARD
                    EdgeDirection.DIAGONAL_UP -> Icon.DIAGONAL_UP
                    EdgeDirection.DIAGONAL_DOWN -> Icon.DIAGONAL_DOWN
                }
                val row = SettingRow(this, direction.title, icon) { chooseEdgeAction(direction, level) }
                systemRows[direction to level] = row
                if (group.childCount > 0) group.divider(52)
                group.place(row)
            }
            page.place(group)
        }
        page.section("Gesture angle")
        val angleRow = SettingRow(this, "Diagonal threshold", Icon.DIAGONAL_UP) { diagonalSettings() }
        diagonalRow = angleRow
        page.place(column(Panel).apply { place(angleRow) })
        val distance = SystemEdgeConfig.LONG_DISTANCE_DP.toInt()
        page.place(textView("A larger angle requires a steeper diagonal swipe. The setting applies to both edges and both swipe lengths. A long swipe travels at least $distance dp inward. You’ll feel a tick if system haptics are on.", 14, Muted), top = 14, start = 4, end = 4)
    }

    private fun diagonalSettings() {
        val state = SystemEdgeSettings.state(this)
        if (!state.canEdit) return
        showSheet("Diagonal threshold", "Both edges · short and long swipes") { sheet ->
            val initial = SystemEdgeSettings.state(context).saved.config.diagonalAngleDegrees
            var draft = initial
            val label = textView("$draft°", 20, Mint, 600)
            place(label, top = 16, start = 16, end = 16)
            val slider = SeekBar(context).apply {
                contentDescription = "Diagonal threshold angle"
                min = SystemEdgeConfig.MIN_DIAGONAL_ANGLE
                max = SystemEdgeConfig.MAX_DIAGONAL_ANGLE
                progress = initial
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                        if (fromUser) {
                            draft = value
                            label.text = "$value°"
                        }
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) {}
                })
            }
            place(slider, height = dp(48))
            place(textView("Lower: easier diagonals. Higher: straighter swipes stay straight. The arrow remains at 45°.", 14, Muted), start = 16, end = 16)
            val save = SettingRow(context, "Save angle", endIcon = Icon.CHECK) {
                if (!SystemEdgeSettings.state(context).canEdit) {
                    message("Could not save the angle. Check Xposed connection and try again.")
                } else if (draft == SystemEdgeSettings.state(context).saved.config.diagonalAngleDegrees ||
                    SystemEdgeSettings.setDiagonalAngle(context, draft)
                ) sheet.dismiss() else message("Could not save the angle. Check Xposed connection and try again.")
            }
            place(save, top = 16)
            refreshDialog = {
                val ready = SystemEdgeSettings.state(context).canEdit
                slider.isEnabled = ready
                save.isEnabled = ready
                save.alpha = if (ready) 1f else 0.55f
            }
            refreshDialog?.invoke()
        }
    }

    private fun chooseEdgeAction(direction: EdgeDirection, level: EdgeLevel) {
        val state = SystemEdgeSettings.state(this)
        if (!state.canEdit) return
        val available = SystemEdgeConfig.availableActions
        val actions = if (level == EdgeLevel.LONG) listOf(null) + available else available
        val side = if (left) "Left" else "Right"
        pickAction(direction.title, "$side edge · ${level.title} swipe", actions, state.saved.config.mapping(left, direction, level)) {
            SystemEdgeSettings.setAction(this, left, direction, level, it)
        }
    }

    private fun pickAction(title: String, subtitle: String, actions: List<Action?>, current: Action?, save: (Action?) -> Unit) {
        showSheet(title, subtitle) { dialog ->
            for (action in actions) {
                val selected = action == current
                val option = SettingRow(context, action?.title ?: "Same as short swipe", endIcon = if (selected) Icon.CHECK else null) {
                    save(action)
                    dialog.dismiss()
                    if ((action == Action.VOLUME_UP || action == Action.VOLUME_DOWN) && !Settings.canDrawOverlays(context)) {
                        message("Allow Display over other apps in Settings for volume buttons near your finger.")
                    }
                }
                option.minimumHeight = dp(52)
                if (selected) {
                    option.isSelected = true
                    option.background = shape(16, 0x1683F1D3)
                    option.trailing?.tint = Mint
                    option.post { option.requestRectangleOnScreen(android.graphics.Rect(0, 0, option.width, option.height), true) }
                }
                place(option)
            }
        }
    }

    private fun showSheet(title: String, subtitle: String? = null, build: LinearLayout.(Dialog) -> Unit) {
        val sheet = sheet(title, subtitle, build)
        dialog = sheet
        sheet.setOnDismissListener {
            if (dialog === it) {
                dialog = null
                refreshDialog = null
            }
        }
        sheet.show()
    }

    private fun appearance() {
        showSheet("Appearance", "Floating button") {
            val button = View(context).apply { background = GlassButton() }
            val preview = FrameLayout(context).apply {
                background = shape(18, Ink)
                clipToOutline = true
                addView(View(context).apply { background = CurrentArtwork() }, MATCH_PARENT, MATCH_PARENT)
                addView(button, FrameLayout.LayoutParams(0, 0, Gravity.CENTER))
            }
            place(preview, height = dp(110), start = 10, end = 10)
            fun updatePreview(size: Int, alpha: Int) {
                button.layoutParams = FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER)
                button.alpha = alpha / 100f
            }
            val size = Prefs.getButtonSizeDp(context)
            val opacity = Prefs.getButtonAlphaIdle(context)
            updatePreview(size, opacity)
            slider("Button size", size, 38..75, " dp") {
                Prefs.setButtonSizeDp(context, it)
                updatePreview(it, Prefs.getButtonAlphaIdle(context))
            }
            slider("Idle opacity", opacity, 20..100, "%") {
                Prefs.setButtonAlphaIdle(context, it)
                button.alpha = it / 100f
            }
            divider()
            lateinit var feedback: ToggleRow
            feedback = ToggleRow(context, "Haptic feedback") {
                Prefs.setVibrationEnabled(context, it)
                feedback.bind(it)
            }
            feedback.bind(Prefs.isVibrationEnabled(context))
            place(feedback)
        }
    }

    private fun LinearLayout.slider(title: String, current: Int, range: IntRange, unit: String, changed: (Int) -> Unit) {
        val number = textView("$current$unit", 16, Mint, 500)
        place(row().apply {
            place(textView(title, 16, weight = 500), 0, weight = 1f)
            place(number, WRAP_CONTENT)
        }, top = 20, start = 16, end = 16)
        place(SeekBar(context).apply {
            contentDescription = title
            min = range.first
            max = range.last
            progress = current
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                private var tracking = false
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    number.text = "$value$unit"
                    changed(value)
                    updateAppearance()
                    if (!tracking) reloadService()
                }
                override fun onStartTrackingTouch(bar: SeekBar) { tracking = true }
                override fun onStopTrackingTouch(bar: SeekBar) {
                    tracking = false
                    reloadService()
                }
            })
        }, height = dp(48))
    }

    private fun updateAppearance() {
        detail.showValue("${Prefs.getButtonSizeDp(this)} dp  ·  ${Prefs.getButtonAlphaIdle(this)}%")
    }

    private fun settings() {
        showSheet("Settings") {
            val overlay = SettingRow(context, "Display over other apps", endIcon = Icon.OPEN) { overlaySettings() }
            val accessibility = SettingRow(context, "Accessibility", endIcon = Icon.OPEN) {
                openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            val write = SettingRow(context, "Modify system settings", endIcon = Icon.OPEN) {
                openSettings(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
            }
            val root = ToggleRow(context, "Root mode") { enableRoot(it) }
            place(overlay)
            divider()
            place(accessibility)
            divider()
            place(write)
            divider()
            place(root)
            place(textView("Root mode requests superuser access and grants display and rotation permissions. It replaces the accessibility service for system actions.", 14, Muted), start = 17, end = 17)
            val rate = currentDisplay()?.refreshRate?.toInt()
            if (rate != null) {
                place(SettingRow(context, "Display refresh rate", endIcon = null).apply { showValue("$rate Hz") }, top = 10)
            }
            refreshDialog = {
                val rooted = Prefs.isRootMode(context)
                overlay.describe(if (Settings.canDrawOverlays(context)) "Allowed" else "Required for the floating button and pop-up volume buttons")
                accessibility.describe(when {
                    rooted -> "Using root mode"
                    EdgeAccessibilityService.isRunning() -> "Running"
                    else -> "Enable EdgePlus for navigation, screenshots and other system actions."
                })
                write.describe(when {
                    Settings.System.canWrite(context) -> "Allowed"
                    rooted -> "Using root mode"
                    else -> "Required to rotate the screen"
                })
                root.bind(rooted, if (checkingRoot) "Requesting access…" else null, !checkingRoot)
            }
            refreshDialog?.invoke()
        }
    }

    private fun edgeSetup() {
        showSheet("Xposed setup", "System edges") {
            val status = textView("", 16, Mint, 500)
            place(status, top = 8, start = 16, end = 16)
            refreshDialog = { status.text = connectionMessage(SystemEdgeSettings.state(context).connection) }
            refreshDialog?.invoke()
            for (line in listOf(
                "Enable EdgePlus in your Xposed manager and select System UI in the module scope.",
                "Restart your phone after enabling or updating the module, or changing its scope. Reopen EdgePlus and turn on System edges.",
                "System edges replace the floating button. Bottom navigation stays unchanged. Other actions use the permissions in Settings."
            )) place(textView(line, 15, White), top = 16, start = 16, end = 16)
            place(SettingRow(context, "Check connection", endIcon = Icon.EDGES) {
                if (SystemEdgeSettings.state(context).connection == Connection.DISCONNECTED) {
                    message("Reopen EdgePlus after enabling the module in Xposed.")
                } else SystemEdgeSettings.refresh()
            }, top = 10)
        }
    }

    private fun connectionMessage(connection: Connection) = when (connection) {
        Connection.DISCONNECTED -> "Xposed is disconnected."
        Connection.CHECKING -> "Checking System UI access…"
        Connection.UNSUPPORTED -> "Requires Xposed API 102 with system hooks and remote settings."
        Connection.SCOPE_MISSING -> "Select System UI in the module scope."
        Connection.UNKNOWN -> "Could not verify System UI access."
        Connection.READY -> "System UI is in scope. The gesture hook is unverified."
    }

    private fun refresh() {
        val state = SystemEdgeSettings.state(this)
        val blocked = SystemEdgeSettings.isEnabled(this)
        if (blocked) cancelStart()
        if (floating) {
            val running = FloatingService.isRunning
            val status = when {
                blocked -> "Turn off System edges to use the button."
                starting -> "Starting…"
                stopping -> "Stopping…"
                running -> "On outside EdgePlus"
                !Settings.canDrawOverlays(this) -> "Allow display over other apps to start."
                else -> "Off"
            }
            mode.bind(running, status, !blocked && !starting && !stopping)
            updateAppearance()
        } else {
            val saved = state.saved
            val status = when {
                state.busy -> "Saving settings…"
                saved.needsReset -> "Reset to off before using the floating button."
                saved.config.enabled -> "Enabled in settings"
                !state.canToggle -> "Complete Xposed setup to turn on."
                else -> "Replaces the floating button when enabled."
            }
            mode.bind(saved.config.enabled, status, state.canToggle)
            detail.describe(connectionMessage(state.connection))
            error.text = state.error
            error.visibility = if (state.error == null) View.GONE else View.VISIBLE
            reset.visibility = if (saved.needsReset) View.VISIBLE else View.GONE
            reset.isEnabled = state.canReset
            reset.alpha = if (state.canReset) 1f else 0.55f
            diagonalRow.showValue("${saved.config.diagonalAngleDegrees}°")
            diagonalRow.isEnabled = state.canEdit
            diagonalRow.alpha = if (state.canEdit || state.busy) 1f else 0.6f
            for ((key, row) in systemRows) {
                val (direction, level) = key
                row.symbol?.scaleX = if (left) -1f else 1f
                row.showValue(saved.config.mapping(left, direction, level)?.title ?: "Same as short")
                row.isEnabled = state.canEdit
                row.alpha = if (state.canEdit || state.busy) 1f else 0.6f
            }
        }
        refreshDialog?.invoke()
    }

    private fun enableRoot(enable: Boolean) {
        if (!enable) {
            Prefs.setRootMode(this, false)
            RootShell.close()
            refresh()
            return
        }
        checkingRoot = true
        refresh()
        Thread {
            val granted = RootShell.requestRootAndGrantPermissions(packageName)
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                checkingRoot = false
                Prefs.setRootMode(this, granted)
                if (!granted) message("Root access denied")
                refresh()
            }
        }.start()
    }

    private fun cancelStart() {
        request++
        starting = false
        awaitingPermission = false
    }

    private fun toggleButton(start: Boolean) {
        if (!start) {
            cancelStart()
            stopping = stopService(Intent(this, FloatingService::class.java))
            refresh()
            return
        }
        if (!canStart()) return
        if (Settings.canDrawOverlays(this)) {
            startButton()
        } else if (Prefs.isRootMode(this)) {
            val token = ++request
            starting = true
            refresh()
            Thread {
                val ok = RootShell.requestRootAndGrantPermissions(packageName)
                runOnUiThread {
                    if (token != request || !canStart()) return@runOnUiThread
                    if (ok && Settings.canDrawOverlays(this)) startButton() else {
                        starting = false
                        message("Allow display over other apps in Settings.")
                        refresh()
                    }
                }
            }.start()
        } else {
            awaitingPermission = overlaySettings()
        }
    }

    private fun overlaySettings() = openSettings(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))

    private fun openSettings(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        message("This setting is unavailable on your device.")
        false
    }

    private fun canStart() = !isDestroyed && !isFinishing && !SystemEdgeSettings.isEnabled(this)

    private fun startButton() {
        if (!canStart()) return
        starting = true
        refresh()
        startService(Intent(this, FloatingService::class.java))
    }

    private fun reloadService() {
        if (stopping || !FloatingService.isRunning || !canStart()) return
        startService(Intent(this, FloatingService::class.java).setAction(FloatingService.ACTION_RELOAD))
    }

    @Suppress("DEPRECATION")
    private fun currentDisplay() = if (Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay

    private fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("floating", floating)
        outState.putBoolean("left", left)
        outState.putInt("scroll", scroll.scrollY)
        outState.putBoolean("permission", awaitingPermission)
    }

    override fun onStart() {
        super.onStart()
        FloatingService.editorVisible(true)
    }

    override fun onStop() {
        FloatingService.editorVisible(false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        FloatingService.onRunningChanged = serviceObserver
        if (awaitingPermission) {
            awaitingPermission = false
            if (Settings.canDrawOverlays(this)) startButton()
        }
        if (!FloatingService.isRunning) stopping = false
        if (FloatingService.isRunning) starting = false
        refresh()
        SystemEdgeSettings.refresh()
    }

    override fun onDestroy() {
        cancelStart()
        if (FloatingService.onRunningChanged === serviceObserver) FloatingService.onRunningChanged = null
        SystemEdgeSettings.removeObserver(edgeObserver)
        dialog?.dismiss()
        super.onDestroy()
    }
}
