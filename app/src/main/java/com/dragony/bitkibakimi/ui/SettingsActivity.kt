package com.dragony.bitkibakimi.ui

import android.Manifest
import android.animation.ObjectAnimator
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.dragony.bitkibakimi.R
import com.dragony.bitkibakimi.data.BitkiPhotos
import com.dragony.bitkibakimi.data.BitkiPrefs
import com.dragony.bitkibakimi.data.BitkiStore
import com.dragony.bitkibakimi.remind.BitkiNotifier
import com.dragony.bitkibakimi.remind.BitkiReminders
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Settings, laid out like iOS Settings: grouped Liquid Glass cards for the look (theme mode +
 * accent), language, the daily watering reminder (on/off, time, test notification), watering
 * (seasonal adjustment, how far "Coming up" looks), data (backup / restore / delete all) and about.
 */
class SettingsActivity : BitkiBaseActivity() {

    private var timeDialog: Dialog? = null
    private var resetDialog: Dialog? = null
    private var recreatePending = false
    private var storageLine: TextView? = null

    private var timeRow: View? = null
    private var timeValue: TextView? = null
    private var warnRow: View? = null
    private var warnDivider: View? = null

    /** True while a backup or restore runs on its thread, so a second tap waits for it. */
    private var busy = false

    private val storeListener = BitkiStore.Listener { refreshStorage() }

    /** Android 13+: the notification permission, asked when the reminder is turned on. */
    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!alive()) return@registerForActivityResult
            if (granted) {
                BitkiNotifier.createChannels(this)
                BitkiReminders.settingsChanged(this)
            }
            refreshRemindState()
        }

    private val backupLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) writeBackup(uri)
        }

    private val restoreLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) readBackup(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.bitki_activity_settings)

        val content = findViewById<LinearLayout>(R.id.bitki_set_content)
        val side = bitkiDp(20)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.bitki_set_root)) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            content.setPadding(bars.left + side, bars.top, bars.right + side, bars.bottom + bitkiDp(28))
            insets
        }

        val back = findViewById<ImageView>(R.id.bitki_set_back)
        back.background = BitkiGlass.circle(this)
        back.bitkiPressSpring()
        back.setOnClickListener { finish() }

        listOf(
            R.id.bitki_set_card_appearance,
            R.id.bitki_set_card_language,
            R.id.bitki_set_card_reminders,
            R.id.bitki_set_card_watering,
            R.id.bitki_set_card_data,
            R.id.bitki_set_card_about,
        ).forEach { id ->
            findViewById<View>(id).apply {
                background = BitkiGlass.card(this@SettingsActivity, CARD_RADIUS)
                clipToOutline = true
            }
        }
        findViewById<View>(R.id.bitki_set_appearance_divider).setBackgroundColor(hairlineColor())
        storageLine = findViewById(R.id.bitki_set_storage)

        buildThemeTiles()
        buildSwatches()
        buildLanguage()
        buildReminderRows()
        buildWateringRows()
        buildDataRows()
        buildAboutRows()

        BitkiStore.addListener(storeListener)
    }

    override fun onResume() {
        super.onResume()
        refreshRemindState()
        refreshStorage()
    }

    override fun onDestroy() {
        BitkiStore.removeListener(storeListener)
        timeDialog?.setOnDismissListener(null)
        timeDialog?.dismiss()
        timeDialog = null
        resetDialog?.dismiss()
        resetDialog = null
        storageLine = null
        timeRow = null
        timeValue = null
        warnRow = null
        warnDivider = null
        super.onDestroy()
    }

    private fun alive(): Boolean = !isFinishing && !isDestroyed

    private fun toast(message: String) {
        if (alive()) BitkiDialogs.toast(this, message)
    }

    private fun toast(@StringRes message: Int) {
        toast(getString(message))
    }

    /** Remembers that a recreate is on its way (AppCompat may start one for a light/dark switch). */
    override fun recreate() {
        recreatePending = true
        super.recreate()
    }

    /* ---------------- Appearance: theme mode ---------------- */

    private fun themeLabel(mode: String): Int = when (mode) {
        BitkiPrefs.MODE_LIGHT -> R.string.bitki_set_theme_light
        BitkiPrefs.MODE_DARK -> R.string.bitki_set_theme_dark
        BitkiPrefs.MODE_BLACK -> R.string.bitki_set_theme_black
        BitkiPrefs.MODE_WHITE -> R.string.bitki_set_theme_white
        else -> R.string.bitki_set_theme_system
    }

    private fun buildThemeTiles() {
        val row = findViewById<LinearLayout>(R.id.bitki_set_theme_tiles)
        row.removeAllViews()
        val current = BitkiPrefs.themeMode(this)
        val accent = bitkiColor(R.attr.bitki_accent, Color.BLUE)
        val accent2 = bitkiColor(R.attr.bitki_accent2, accent)
        val muted = bitkiColor(R.attr.bitki_textMuted, Color.GRAY)
        BitkiPrefs.modes.forEach { mode ->
            val selected = mode == current
            val tile = layoutInflater.inflate(R.layout.bitki_item_theme_tile, row, false)
            tile.findViewById<View>(R.id.bitki_set_tile_ring).background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = bitkiDpf(17f)
                setColor(Color.TRANSPARENT)
                setStroke(bitkiDp(2), if (selected) accent else Color.TRANSPARENT)
            }
            tile.findViewById<View>(R.id.bitki_set_tile_preview).background =
                ThemePreviewDrawable(mode, accent, accent2, bitkiDpf(14f), bitkiDpf(1f))
            val name = getString(themeLabel(mode))
            tile.findViewById<TextView>(R.id.bitki_set_tile_label).apply {
                text = name
                setTextColor(if (selected) accent else muted)
                typeface = bitkiFont(if (selected) R.font.inter_semibold else R.font.inter_medium)
            }
            tile.contentDescription = if (selected) getString(R.string.bitki_selected, name) else name
            tile.isSelected = selected
            tile.isClickable = true
            tile.isFocusable = true
            announceAsButton(tile)
            tile.bitkiPressSpring(0.93f)
            tile.setOnClickListener { pickTheme(mode) }
            row.addView(tile)
        }
    }

    private fun pickTheme(mode: String) {
        if (mode == BitkiPrefs.themeMode(this) || recreatePending) return
        val nightBefore = bitkiIsNight()
        val nightAfter = when (mode) {
            BitkiPrefs.MODE_LIGHT, BitkiPrefs.MODE_WHITE -> false
            BitkiPrefs.MODE_DARK, BitkiPrefs.MODE_BLACK -> true
            else -> systemIsNight()
        }
        // Also switches AppCompat's light/dark mode. When that flips, AppCompat recreates the
        // open screens by itself (on Android 9+ through our recreate(), which sets the flag).
        BitkiPrefs.setThemeMode(this, mode)
        if (recreatePending) return
        if (nightBefore == nightAfter || Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) recreate()
    }

    private fun systemIsNight(): Boolean =
        (Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    /* ---------------- Appearance: accent ---------------- */

    private class Swatch(val id: String, @StringRes val label: Int, @ColorInt val c1: Int, @ColorInt val c2: Int)

    private val swatches = listOf(
        Swatch(BitkiPrefs.ACCENT_LEAF, R.string.bitki_set_accent_leaf, 0xFF16A34A.toInt(), 0xFF84CC16.toInt()),
        Swatch(BitkiPrefs.ACCENT_OCEAN, R.string.bitki_set_accent_ocean, 0xFF2563EB.toInt(), 0xFF06B6D4.toInt()),
        Swatch(BitkiPrefs.ACCENT_TEAL, R.string.bitki_set_accent_teal, 0xFF0D9488.toInt(), 0xFF34D399.toInt()),
        Swatch(BitkiPrefs.ACCENT_LAVENDER, R.string.bitki_set_accent_lavender, 0xFF7C3AED.toInt(), 0xFFEC4899.toInt()),
        Swatch(BitkiPrefs.ACCENT_ROSE, R.string.bitki_set_accent_rose, 0xFFE11D48.toInt(), 0xFFF472B6.toInt()),
        Swatch(BitkiPrefs.ACCENT_SUNSET, R.string.bitki_set_accent_sunset, 0xFFEA580C.toInt(), 0xFFF59E0B.toInt()),
    )

    private fun buildSwatches() {
        val row = findViewById<LinearLayout>(R.id.bitki_set_swatches)
        row.removeAllViews()
        val current = BitkiPrefs.accent(this)
        swatches.firstOrNull { it.id == current }?.let {
            findViewById<TextView>(R.id.bitki_set_accent_name).setText(it.label)
        }
        // Six swatches share the row: keep each dot small enough for narrow phones too.
        val size = bitkiDp(42)
        swatches.forEach { s ->
            val selected = s.id == current
            val cell = FrameLayout(this)
            cell.layoutParams = LinearLayout.LayoutParams(0, bitkiDp(52), 1f)

            val dot = FrameLayout(this)
            dot.layoutParams = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
            val fill = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(s.c1, s.c2)).apply {
                shape = GradientDrawable.OVAL
                setStroke(bitkiDp(1), 0x33FFFFFF)
            }
            dot.background = if (selected) {
                val ring = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke(bitkiDp(2), s.c1)
                }
                LayerDrawable(arrayOf<Drawable>(ring, fill)).apply {
                    val i = bitkiDp(5)
                    setLayerInset(1, i, i, i, i)
                }
            } else {
                LayerDrawable(arrayOf<Drawable>(fill)).apply {
                    val i = bitkiDp(3)
                    setLayerInset(0, i, i, i, i)
                }
            }
            if (selected) {
                val tick = ImageView(this)
                tick.layoutParams = FrameLayout.LayoutParams(bitkiDp(18), bitkiDp(18), Gravity.CENTER)
                tick.setImageResource(R.drawable.bitki_ic_tick)
                tick.imageTintList = ColorStateList.valueOf(Color.WHITE)
                tick.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                dot.addView(tick)
            }
            val name = getString(s.label)
            dot.contentDescription = if (selected) getString(R.string.bitki_selected, name) else name
            dot.isSelected = selected
            dot.isClickable = true
            dot.isFocusable = true
            announceAsButton(dot)
            dot.bitkiPressSpring(0.86f)
            dot.setOnClickListener {
                if (s.id == BitkiPrefs.accent(this) || recreatePending) return@setOnClickListener
                BitkiPrefs.setAccent(this, s.id)
                recreate()
            }
            cell.addView(dot)
            row.addView(cell)
        }
    }

    /* ---------------- Language ---------------- */

    private fun buildLanguage() {
        val seg = findViewById<BitkiSegmentedControl>(R.id.bitki_set_language)
        val langs = BitkiPrefs.languages
        seg.setSegments(
            listOf(
                getString(R.string.bitki_set_lang_system),
                getString(R.string.bitki_set_lang_tr),
                getString(R.string.bitki_set_lang_en),
            )
        )
        seg.setSelectedIndex(langs.indexOf(BitkiPrefs.language(this)).coerceAtLeast(0))
        seg.setOnSegmentSelectedListener { i ->
            val lang = langs.getOrElse(i) { "" }
            if (lang == BitkiPrefs.language(this)) return@setOnSegmentSelectedListener
            // Let the thumb finish its slide before the screens are recreated.
            seg.postDelayed({
                if (alive()) {
                    BitkiPrefs.setLanguage(this, lang)
                    // The channel's name follows the app's language.
                    BitkiNotifier.createChannels(applicationContext)
                }
            }, 260L)
        }
    }

    /* ---------------- Reminders ---------------- */

    private fun buildReminderRows() {
        val card = findViewById<LinearLayout>(R.id.bitki_set_card_reminders)

        val remind = addSwitchRow(
            card, R.drawable.bitki_ic_bell, R.string.bitki_set_remind, R.string.bitki_set_remind_sub,
            BitkiPrefs.remindOn(this),
        ) { on -> onRemindToggled(on) }
        remind.id = R.id.bitki_set_remind

        // Shown only while the reminder is on but Android won't let notifications through.
        val before = card.childCount
        val warn = addRow(
            card, R.drawable.bitki_ic_info, R.string.bitki_set_notif_off, R.string.bitki_set_notif_off_sub, ORANGE,
        )
        warn.id = R.id.bitki_set_notif_warning
        showChevron(warn)
        makeTappable(warn) { askForNotifications() }
        warnRow = warn
        warnDivider = if (card.childCount - before == 2) card.getChildAt(before) else null

        val time = addRow(card, R.drawable.bitki_ic_clock, R.string.bitki_set_remind_time, R.string.bitki_set_remind_time_sub)
        time.id = R.id.bitki_set_remind_time
        timeValue = time.findViewById<TextView>(R.id.bitki_set_row_value).apply {
            text = BitkiText.clock(BitkiPrefs.remindMinute(this@SettingsActivity))
            visibility = View.VISIBLE
        }
        showChevron(time)
        makeTappable(time) { showTimeDialog() }
        timeRow = time

        val test = addRow(card, R.drawable.bitki_ic_play, R.string.bitki_set_test, R.string.bitki_set_test_sub)
        test.id = R.id.bitki_set_test
        showChevron(test)
        makeTappable(test) { onTestTapped() }

        refreshRemindState()
    }

    private fun onRemindToggled(on: Boolean) {
        BitkiPrefs.setRemindOn(this, on)
        BitkiReminders.settingsChanged(this)
        refreshRemindState()
        if (on && BitkiNotifier.needsPermission(this)) requestNotifPermission()
    }

    /** Dims the time row while the reminder is off and shows the warning when notifications are blocked. */
    private fun refreshRemindState() {
        val on = BitkiPrefs.remindOn(this)
        timeRow?.alpha = if (on) 1f else 0.5f
        val blocked = on && !BitkiNotifier.canPost(this)
        val vis = if (blocked) View.VISIBLE else View.GONE
        warnRow?.visibility = vis
        warnDivider?.visibility = vis
    }

    private fun requestNotifPermission() {
        if (Build.VERSION.SDK_INT < 33) {
            openNotificationSettings()
            return
        }
        BitkiPrefs.prefs(this).edit().putBoolean(K_ASKED_NOTIF, true).apply()
        try {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } catch (e: ActivityNotFoundException) {
            openNotificationSettings()
        }
    }

    /** Asks for the permission while Android still shows its prompt, else opens the app's notification settings. */
    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && BitkiNotifier.needsPermission(this)) {
            val asked = BitkiPrefs.prefs(this).getBoolean(K_ASKED_NOTIF, false)
            if (!asked || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                requestNotifPermission()
                return
            }
        }
        openNotificationSettings()
    }

    private fun openNotificationSettings() {
        openFirst(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
            Intent(Settings.ACTION_SETTINGS),
        )
    }

    private fun onTestTapped() {
        BitkiNotifier.createChannels(this)
        val sent = try {
            BitkiNotifier.showTest(this)
        } catch (e: Exception) {
            false
        }
        if (sent) {
            toast(R.string.bitki_set_test_sent)
        } else if (alive()) {
            BitkiDialogs.toast(
                this, getString(R.string.bitki_set_test_failed), getString(R.string.bitki_set_turn_on),
            ) { if (alive()) askForNotifications() }
        }
    }

    /** Glass sheet with preset pills and two boxes (hour, minute) to type any time. */
    private fun showTimeDialog() {
        if (timeDialog?.isShowing == true) return
        val root = layoutInflater.inflate(R.layout.bitki_set_dialog_time, FrameLayout(this), false)
        val card = root.findViewById<View>(R.id.bitki_set_time_card)
        card.background = BitkiDialogs.sheetBackground(this, 28f)
        // Taps on the card itself must not reach the dim area's "close" listener.
        card.isClickable = true
        val accent = bitkiColor(R.attr.bitki_accent, Color.BLUE)
        root.findViewById<View>(R.id.bitki_set_time_icon_tile).background = BitkiGlass.iconTile(this, accent, 26f)
        root.findViewById<ImageView>(R.id.bitki_set_time_icon).imageTintList = ColorStateList.valueOf(accent)

        val hourBox = root.findViewById<EditText>(R.id.bitki_set_time_hh)
        val minuteBox = root.findViewById<EditText>(R.id.bitki_set_time_mm)
        listOf(hourBox, minuteBox).forEach { box ->
            box.background = BitkiGlass.pill(this)
            box.typeface = bitkiFont(R.font.inter_semibold)
        }
        val current = BitkiPrefs.remindMinute(this)
        hourBox.setText(String.format(Locale.ROOT, "%02d", current / 60))
        minuteBox.setText(String.format(Locale.ROOT, "%02d", current % 60))

        // Preset pills: two rows of three.
        val presetsBox = root.findViewById<LinearLayout>(R.id.bitki_set_time_presets)
        val primary = bitkiColor(R.attr.bitki_textPrimary, Color.BLACK)
        val pills = ArrayList<Pair<Int, TextView>>()
        fun typedMinute(): Int? {
            val h = hourBox.text?.toString()?.trim().orEmpty().toIntOrNull() ?: return null
            val mText = minuteBox.text?.toString()?.trim().orEmpty()
            val m = if (mText.isEmpty()) 0 else (mText.toIntOrNull() ?: return null)
            if (h !in 0..23 || m !in 0..59) return null
            return h * 60 + m
        }
        fun highlight() {
            val typed = typedMinute()
            pills.forEach { (minute, pill) ->
                val on = minute == typed
                // Selected: accent pill with white text (readable in every theme, dark included).
                pill.background = if (on) BitkiGlass.accentPill(this) else BitkiGlass.pill(this)
                pill.setTextColor(if (on) Color.WHITE else primary)
                pill.isSelected = on
                val label = BitkiText.clock(minute)
                pill.contentDescription = if (on) getString(R.string.bitki_selected, label) else label
            }
        }
        TIME_PRESETS.chunked(3).forEachIndexed { rowIndex, chunk ->
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { if (rowIndex > 0) topMargin = bitkiDp(8) }
            chunk.forEachIndexed { i, minute ->
                val pill = TextView(this)
                pill.layoutParams = LinearLayout.LayoutParams(0, bitkiDp(42), 1f).apply {
                    if (i > 0) marginStart = bitkiDp(8)
                }
                pill.gravity = Gravity.CENTER
                pill.includeFontPadding = false
                pill.maxLines = 1
                pill.textSize = 15f
                pill.typeface = bitkiFont(R.font.inter_semibold)
                pill.text = BitkiText.clock(minute)
                pill.isClickable = true
                pill.isFocusable = true
                announceAsButton(pill)
                pill.bitkiPressSpring(0.93f)
                pill.setOnClickListener {
                    hourBox.setText(String.format(Locale.ROOT, "%02d", minute / 60))
                    minuteBox.setText(String.format(Locale.ROOT, "%02d", minute % 60))
                    highlight()
                }
                pills += minute to pill
                row.addView(pill)
            }
            presetsBox.addView(row)
        }
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = highlight()
        }
        hourBox.addTextChangedListener(watcher)
        minuteBox.addTextChangedListener(watcher)
        highlight()

        val cancel = root.findViewById<TextView>(R.id.bitki_set_time_cancel)
        cancel.background = BitkiGlass.pill(this)
        val ok = root.findViewById<TextView>(R.id.bitki_set_time_ok)
        ok.background = BitkiGlass.accentPill(this)
        listOf(cancel, ok).forEach {
            announceAsButton(it)
            it.bitkiPressSpring(0.95f)
        }

        val dialog = BitkiDialogs.newDialog(this, root)
        root.setOnClickListener { dialog.dismiss() }
        cancel.setOnClickListener { dialog.dismiss() }
        fun submit() {
            val minute = typedMinute()
            if (minute == null) {
                // The toast sits behind the dialog's dim, so shake the boxes as well.
                ObjectAnimator.ofFloat(
                    root.findViewById<View>(R.id.bitki_set_time_hh).parent as View,
                    View.TRANSLATION_X, 0f, 14f, -14f, 9f, -9f, 4f, 0f,
                ).setDuration(360L).start()
                toast(R.string.bitki_set_time_invalid)
                return
            }
            BitkiPrefs.setRemindMinute(this, minute)
            BitkiReminders.settingsChanged(this)
            val shown = BitkiText.clock(BitkiPrefs.remindMinute(this))
            timeValue?.text = shown
            dialog.dismiss()
            toast(getString(R.string.bitki_set_time_saved, shown))
        }
        ok.setOnClickListener { submit() }
        minuteBox.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }
        dialog.setOnDismissListener { timeDialog = null }
        timeDialog = dialog
        dialog.show()
        BitkiDialogs.styleWindow(this, dialog, Gravity.CENTER)
        dialog.window?.let { w ->
            // Let the boxes take focus and bring up the keyboard when tapped.
            w.clearFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
            )
            w.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
        }
        BitkiDialogs.popIn(card)
    }

    /* ---------------- Watering ---------------- */

    private fun buildWateringRows() {
        val card = findViewById<LinearLayout>(R.id.bitki_set_card_watering)

        val seasonal = addSwitchRow(
            card, R.drawable.bitki_ic_sun, R.string.bitki_set_seasonal, R.string.bitki_set_seasonal_sub,
            BitkiPrefs.seasonal(this),
        ) { on ->
            BitkiPrefs.setSeasonal(this, on)
            // Due dates move with the season: drop today's notification if nothing is due any more.
            try {
                BitkiNotifier.cancelIfNothingDue(this)
            } catch (e: Exception) {
                // the notification just stays
            }
            BitkiReminders.schedule(this)
        }
        seasonal.id = R.id.bitki_set_seasonal

        // "Coming up shows: 1 / 3 / 7 days"
        addDivider(card)
        val row = layoutInflater.inflate(R.layout.bitki_set_item_segment, card, false)
        row.findViewById<View>(R.id.bitki_set_seg_tile).background = tileBackground(
            bitkiColor(R.attr.bitki_accent, Color.BLUE),
        )
        row.findViewById<ImageView>(R.id.bitki_set_seg_icon).apply {
            setImageResource(R.drawable.bitki_ic_calendar)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
        }
        row.findViewById<TextView>(R.id.bitki_set_seg_title).setText(R.string.bitki_set_soon)
        row.findViewById<TextView>(R.id.bitki_set_seg_subtitle).setText(R.string.bitki_set_soon_sub)
        val seg = row.findViewById<BitkiSegmentedControl>(R.id.bitki_set_seg_control)
        seg.id = R.id.bitki_set_soon
        seg.setSegments(SOON_OPTIONS.map { BitkiText.days(this, it) })
        val currentSoon = BitkiPrefs.soonDays(this)
        val selected = SOON_OPTIONS.indices.minByOrNull { abs(SOON_OPTIONS[it] - currentSoon) } ?: 1
        seg.setSelectedIndex(selected)
        seg.setOnSegmentSelectedListener { i ->
            BitkiPrefs.setSoonDays(this, SOON_OPTIONS.getOrElse(i) { 3 })
        }
        card.addView(row)
    }

    /* ---------------- Data ---------------- */

    private fun buildDataRows() {
        val card = findViewById<LinearLayout>(R.id.bitki_set_card_data)

        val backup = addRow(card, R.drawable.bitki_ic_upload, R.string.bitki_set_backup, R.string.bitki_set_backup_sub)
        backup.id = R.id.bitki_set_backup
        showChevron(backup)
        makeTappable(backup) {
            if (busy) return@makeTappable
            try {
                backupLauncher.launch(BACKUP_FILE_NAME)
            } catch (e: ActivityNotFoundException) {
                toast(R.string.bitki_set_open_failed)
            }
        }

        val restore = addRow(card, R.drawable.bitki_ic_download, R.string.bitki_set_restore, R.string.bitki_set_restore_sub)
        restore.id = R.id.bitki_set_restore
        showChevron(restore)
        makeTappable(restore) {
            if (busy) return@makeTappable
            try {
                restoreLauncher.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
            } catch (e: ActivityNotFoundException) {
                toast(R.string.bitki_set_open_failed)
            }
        }

        val row = addRow(card, R.drawable.bitki_ic_trash, R.string.bitki_set_reset, 0, RED)
        row.id = R.id.bitki_set_reset
        row.findViewById<TextView>(R.id.bitki_set_row_title).setTextColor(RED)
        makeTappable(row) { confirmReset() }
    }

    /** "5 bitki · 2 fotoğraf · 1,2 MB" under the data card, counted off the main thread. */
    private fun refreshStorage() {
        val line = storageLine ?: return
        val app = applicationContext
        Thread {
            val plants = try {
                BitkiStore.all(app).size
            } catch (e: Exception) {
                0
            }
            val photos = try {
                BitkiPhotos.dir(app).listFiles()?.filter { it.isFile } ?: emptyList()
            } catch (e: Exception) {
                emptyList<File>()
            }
            val plantsFile = File(app.filesDir, PLANTS_FILE)
            var bytes = 0L
            photos.forEach { bytes += it.length() }
            if (plantsFile.isFile) bytes += plantsFile.length()
            runOnUiThread {
                if (!alive()) return@runOnUiThread
                line.text = listOf(
                    BitkiText.plants(this, plants),
                    resources.getQuantityString(R.plurals.bitki_set_storage_photos, photos.size, photos.size),
                    Formatter.formatShortFileSize(this, bytes),
                ).joinToString(" · ")
            }
        }.start()
    }

    /** Builds the backup (photos included, so it can take a moment) on a thread, then writes it. */
    private fun writeBackup(uri: Uri) {
        if (busy) return
        busy = true
        val app = applicationContext
        Thread {
            val ok = try {
                val bytes = BitkiStore.exportJson(app).toByteArray(Charsets.UTF_8)
                val out = app.contentResolver.openOutputStream(uri)
                if (out == null) {
                    false
                } else {
                    out.use { it.write(bytes) }
                    true
                }
            } catch (e: Exception) {
                false
            } catch (e: OutOfMemoryError) {
                false
            }
            runOnUiThread {
                busy = false
                toast(if (ok) R.string.bitki_set_backup_done else R.string.bitki_set_backup_failed)
            }
        }.start()
    }

    private fun readBackup(uri: Uri) {
        if (busy) return
        busy = true
        val app = applicationContext
        Thread {
            val text = try {
                app.contentResolver.openInputStream(uri)?.use { it.bufferedReader(Charsets.UTF_8).readText() }
            } catch (e: Exception) {
                null
            } catch (e: OutOfMemoryError) {
                null
            }
            val n = if (text == null) {
                READ_FAILED
            } else {
                try {
                    BitkiStore.importJson(app, text)
                } catch (e: Exception) {
                    -1
                } catch (e: OutOfMemoryError) {
                    -1
                }
            }
            if (n >= 0) {
                try {
                    BitkiReminders.schedule(app)
                } catch (e: Exception) {
                    // the next app start sets the alarm again
                }
            }
            runOnUiThread {
                busy = false
                when {
                    n == READ_FAILED -> toast(R.string.bitki_set_restore_failed)
                    n < 0 -> toast(R.string.bitki_set_restore_invalid)
                    else -> toast(resources.getQuantityString(R.plurals.bitki_set_restore_done, n, n))
                }
                refreshStorage()
            }
        }.start()
    }

    private fun confirmReset() {
        if (resetDialog?.isShowing == true) return
        resetDialog = BitkiDialogs.confirm(
            this,
            getString(R.string.bitki_set_reset_title),
            getString(R.string.bitki_set_reset_message),
            getString(R.string.bitki_set_delete),
            true,
        ) {
            BitkiStore.clearAll(this)
            BitkiNotifier.cancel(this)
            BitkiReminders.schedule(this)
            toast(R.string.bitki_set_reset_done)
            refreshStorage()
        }
    }

    /* ---------------- About ---------------- */

    private fun buildAboutRows() {
        val card = findViewById<LinearLayout>(R.id.bitki_set_card_about)
        val version = addRow(card, R.drawable.bitki_ic_info, R.string.bitki_set_version)
        version.findViewById<TextView>(R.id.bitki_set_row_value).apply {
            text = appVersion()
            visibility = View.VISIBLE
        }
        val source = addRow(card, R.drawable.bitki_ic_code, R.string.bitki_set_source, R.string.bitki_set_source_sub)
        source.id = R.id.bitki_set_source_row
        showChevron(source)
        makeTappable(source) {
            openFirst(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL)))
        }
    }

    @Suppress("DEPRECATION")
    private fun appVersion(): String =
        try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }

    /* ---------------- Rows ---------------- */

    private fun hairlineColor(): Int = bitkiAlpha(bitkiColor(R.attr.bitki_textPrimary, Color.BLACK), 0.10f)

    /** A hairline between two rows (not before the first one). Returns it, or null when none was added. */
    private fun addDivider(card: LinearLayout): View? {
        if (card.childCount == 0) return null
        val line = View(this)
        val h = (resources.displayMetrics.density * 0.6f).roundToInt().coerceAtLeast(1)
        line.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h).apply {
            marginStart = bitkiDp(58)
        }
        line.setBackgroundColor(hairlineColor())
        line.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        card.addView(line)
        return line
    }

    /** iOS Settings look: a solid colored tile behind a white glyph, readable in every theme. */
    private fun tileBackground(@ColorInt tint: Int): Drawable = GradientDrawable().apply {
        cornerRadius = bitkiDpf(9f)
        setColor(tint)
    }

    /** Adds a row (with a hairline above it when it isn't the first) and returns it. */
    private fun addRow(
        card: LinearLayout,
        @DrawableRes icon: Int,
        @StringRes title: Int,
        @StringRes subtitle: Int = 0,
        @ColorInt tint: Int = bitkiColor(R.attr.bitki_accent, Color.BLUE),
    ): View {
        addDivider(card)
        val row = layoutInflater.inflate(R.layout.bitki_item_setting_row, card, false)
        row.findViewById<View>(R.id.bitki_set_row_tile).background = tileBackground(tint)
        row.findViewById<ImageView>(R.id.bitki_set_row_icon).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
        }
        row.findViewById<TextView>(R.id.bitki_set_row_title).setText(title)
        if (subtitle != 0) {
            row.findViewById<TextView>(R.id.bitki_set_row_subtitle).apply {
                setText(subtitle)
                visibility = View.VISIBLE
            }
        }
        card.addView(row)
        return row
    }

    private fun showChevron(row: View) {
        row.findViewById<View>(R.id.bitki_set_row_chevron).visibility = View.VISIBLE
    }

    private fun pressedBackground(): Drawable = StateListDrawable().apply {
        setEnterFadeDuration(60)
        setExitFadeDuration(240)
        addState(
            intArrayOf(android.R.attr.state_pressed),
            ColorDrawable(bitkiColor(R.attr.bitki_glassPressed, 0x14000000)),
        )
        addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
    }

    /** Whole-row action: pressed highlight, a soft spring and TalkBack reads it as a button. */
    private fun makeTappable(row: View, onTap: () -> Unit) {
        row.background = pressedBackground()
        row.isClickable = true
        row.isFocusable = true
        announceAsButton(row)
        row.bitkiPressSpring(0.98f)
        row.setOnClickListener { onTap() }
    }

    /**
     * A row with a trailing [BitkiSwitch]; tapping anywhere on the row flips it.
     * Returns the switch (give it the test id; the row itself has none).
     */
    private fun addSwitchRow(
        card: LinearLayout,
        @DrawableRes icon: Int,
        @StringRes title: Int,
        @StringRes subtitle: Int,
        checked: Boolean,
        onChange: (Boolean) -> Unit,
    ): BitkiSwitch {
        val row = addRow(card, icon, title, subtitle)
        val sw = row.findViewById<BitkiSwitch>(R.id.bitki_set_row_switch)
        sw.visibility = View.VISIBLE
        sw.setChecked(checked, false)
        sw.contentDescription = getString(title)
        sw.onCheckedChange = onChange
        row.background = pressedBackground()
        row.bitkiPressSpring(0.98f)
        row.setOnClickListener { sw.performClick() }
        // TalkBack goes to the texts and the switch itself, not the row.
        row.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        return sw
    }

    private fun announceAsButton(v: View) {
        ViewCompat.setAccessibilityDelegate(v, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Button::class.java.name
            }
        })
    }

    /** Starts the first intent some app can handle. */
    private fun openFirst(vararg intents: Intent) {
        for (intent in intents) {
            try {
                startActivity(intent)
                return
            } catch (e: ActivityNotFoundException) {
                // try the next one
            } catch (e: SecurityException) {
                // try the next one
            }
        }
        toast(R.string.bitki_set_open_failed)
    }

    /* ---------------- Theme preview tile ---------------- */

    /** A mini phone screen for one theme mode: background, a title line, a card and an accent bar. */
    private class ThemePreviewDrawable(
        private val mode: String,
        @ColorInt private val accent: Int,
        @ColorInt private val accent2: Int,
        private val radius: Float,
        private val unit: Float,
    ) : Drawable() {

        private class Look(val top: Int, val bottom: Int, val card: Int, val line: Int, val border: Int)

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val clip = Path()
        private val half = Path()

        private val light = Look(0xFFF5F7FC.toInt(), 0xFFE2E7F2.toInt(), 0xE6FFFFFF.toInt(), 0x330B0C12, 0x1F000000)
        private val dark = Look(0xFF1A1D29.toInt(), 0xFF05060A.toInt(), 0x2EFFFFFF, 0x59FFFFFF, 0x2EFFFFFF)

        private fun look(): Look = when (mode) {
            BitkiPrefs.MODE_LIGHT -> light
            BitkiPrefs.MODE_DARK -> dark
            BitkiPrefs.MODE_BLACK -> Look(0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF1C1C1E.toInt(), 0x59FFFFFF, 0x38FFFFFF)
            BitkiPrefs.MODE_WHITE -> Look(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFFF2F2F7.toInt(), 0x26000000, 0x24000000)
            else -> Look(0, 0, 0x99FFFFFF.toInt(), 0x66808080, 0x24000000)
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.isEmpty) return
            val l = b.left.toFloat()
            val t = b.top.toFloat()
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            val lk = look()

            val save = canvas.save()
            rect.set(l, t, l + w, t + h)
            clip.reset()
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
            canvas.clipPath(clip)

            paint.style = Paint.Style.FILL
            if (mode == BitkiPrefs.MODE_SYSTEM) {
                // Light in the upper-left half, dark in the lower-right half.
                paint.shader = LinearGradient(l, t, l, t + h, light.top, light.bottom, Shader.TileMode.CLAMP)
                canvas.drawRect(rect, paint)
                paint.shader = LinearGradient(l, t, l, t + h, dark.top, dark.bottom, Shader.TileMode.CLAMP)
                half.reset()
                half.moveTo(l + w, t)
                half.lineTo(l + w, t + h)
                half.lineTo(l, t + h)
                half.close()
                canvas.drawPath(half, paint)
            } else {
                paint.shader = LinearGradient(l, t, l, t + h, lk.top, lk.bottom, Shader.TileMode.CLAMP)
                canvas.drawRect(rect, paint)
            }
            paint.shader = null

            val pad = 7f * unit
            // Title line
            paint.color = lk.line
            rect.set(l + pad, t + 11f * unit, l + pad + w * 0.42f, t + 15f * unit)
            canvas.drawRoundRect(rect, 2f * unit, 2f * unit, paint)
            // Card
            paint.color = lk.card
            rect.set(l + pad - unit, t + h * 0.32f, l + w - pad + unit, t + h * 0.62f)
            canvas.drawRoundRect(rect, 6f * unit, 6f * unit, paint)
            // Accent button
            paint.shader = LinearGradient(l + pad, t, l + w - pad, t, accent, accent2, Shader.TileMode.CLAMP)
            rect.set(l + pad, t + h - pad - 10f * unit, l + w - pad, t + h - pad)
            canvas.drawRoundRect(rect, 5f * unit, 5f * unit, paint)
            paint.shader = null
            canvas.restoreToCount(save)

            // Hairline border so every preview stands out on any background
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = unit
            paint.color = lk.border
            val i = unit / 2f
            rect.set(l + i, t + i, l + w - i, t + h - i)
            canvas.drawRoundRect(rect, radius - i, radius - i, paint)
            paint.style = Paint.Style.FILL
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }


    private companion object {
        const val CARD_RADIUS = 22f
        const val RED = 0xFFFF3B30.toInt()
        const val ORANGE = 0xFFFF9500.toInt()
        const val READ_FAILED = -2
        /** BitkiStore's plant file in filesDir, only measured for the storage line. */
        const val PLANTS_FILE = "bitki_plants.json"
        /** Our own flag in BitkiPrefs' file: the notification prompt was shown from Settings. */
        const val K_ASKED_NOTIF = "set_asked_notif"
        const val SOURCE_URL = "https://github.com/dragony1905/bitki-bakimi"
        const val BACKUP_FILE_NAME = "bitki-bakimi-yedek.json"
        val TIME_PRESETS = listOf(7 * 60, 8 * 60, 9 * 60, 12 * 60, 18 * 60, 20 * 60)
        val SOON_OPTIONS = listOf(1, 3, 7)
    }
}
