package com.dragony.bitkibakimi.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.LruCache
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.widget.NestedScrollView
import com.dragony.bitkibakimi.R
import com.dragony.bitkibakimi.data.BitkiCareType
import com.dragony.bitkibakimi.data.BitkiPhotos
import com.dragony.bitkibakimi.data.BitkiPlant
import com.dragony.bitkibakimi.data.BitkiPrefs
import com.dragony.bitkibakimi.data.BitkiPresets
import com.dragony.bitkibakimi.data.BitkiSchedule
import com.dragony.bitkibakimi.data.BitkiStore
import com.dragony.bitkibakimi.data.BitkiTask
import com.dragony.bitkibakimi.remind.BitkiNotifier
import com.dragony.bitkibakimi.remind.BitkiReminders
import java.text.Collator
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * The plant list. Two tabs in a segmented control:
 * - Today: a summary ring, "Water all", late / today task rows with a one-tap "Watered" pill
 *   (with Undo) and the coming-up rows (doable early).
 * - Plants: search, room chips, sort pill and a 2-column grid of glass plant cards.
 * With no plants a friendly empty card with ready-made plants is shown. Floating + adds a plant.
 */
class MainActivity : BitkiBaseActivity() {

    companion object {
        /** Int extra: [TAB_TODAY] or [TAB_PLANTS]. */
        const val EXTRA_TAB = "tab"
        const val TAB_TODAY = 0
        const val TAB_PLANTS = 1

        private const val K_TAB = "tab"
        private const val K_ROOM = "room"
        private const val ROOM_ALL = "\u0000all"
        private const val ROOM_NONE = "\u0000none"
        private const val CARD_RADIUS = 24f
        private const val ROW_RADIUS = 22f
        private const val MAIN_PREFS = "bitki_main"
        private const val K_ASKED_NOTIF = "asked_notif"
        private val LATE_COLOR: Int = 0xFFE5484D.toInt()
        private val PRESET_KEYS = listOf("pothos", "monstera", "succulent", "cactus", "orchid", "snake", "peace_lily", "basil")
    }

    private lateinit var scroll: NestedScrollView
    private lateinit var content: LinearLayout
    private lateinit var subtitle: TextView
    private lateinit var tabs: BitkiSegmentedControl
    private lateinit var empty: View
    private lateinit var presetsBox: BitkiFlowLayout
    private lateinit var todayBox: View
    private lateinit var summaryCard: View
    private lateinit var ring: BitkiCareRing
    private lateinit var summaryTitle: TextView
    private lateinit var summaryText: TextView
    private lateinit var waterAll: View
    private lateinit var waterAllLabel: TextView
    private lateinit var todayList: LinearLayout
    private lateinit var plantsBox: View
    private lateinit var searchBox: View
    private lateinit var search: EditText
    private lateinit var searchClear: ImageView
    private lateinit var roomsScroll: View
    private lateinit var roomsRow: LinearLayout
    private lateinit var plantsTitle: TextView
    private lateinit var sortPill: View
    private lateinit var sortLabel: TextView
    private lateinit var grid: LinearLayout
    private lateinit var noMatch: View
    private lateinit var fab: View

    private var tab = TAB_TODAY
    private var roomKey = ROOM_ALL
    private var query = ""
    private var roomKeys: List<String> = emptyList()
    private val roomChips = mutableListOf<Pair<String, TextView>>()
    private var presetsBuilt = false

    private var destroyed = false
    private var renderPosted = false
    /** "plantId/type" of rows whose tick animation is running (so a double tap logs once). */
    private val busy = mutableSetOf<String>()

    private val main = Handler(Looper.getMainLooper())
    private val loader: ExecutorService = Executors.newSingleThreadExecutor()
    private val thumbs = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val collator: Collator by lazy {
        Collator.getInstance(BitkiText.locale(this)).apply { strength = Collator.SECONDARY }
    }

    private val storeListener = BitkiStore.Listener { requestRender() }

    private val notifLauncher: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            BitkiReminders.schedule(applicationContext)
        }

    /* ====================================================================================== */
    /* Lifecycle                                                                              */
    /* ====================================================================================== */

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.bitki_activity_main)

        tab = (savedInstanceState?.getInt(K_TAB, TAB_TODAY) ?: intent.getIntExtra(EXTRA_TAB, TAB_TODAY))
            .coerceIn(TAB_TODAY, TAB_PLANTS)
        roomKey = savedInstanceState?.getString(K_ROOM) ?: ROOM_ALL

        scroll = findViewById(R.id.bitki_main_scroll)
        content = findViewById(R.id.bitki_main_content)
        subtitle = findViewById(R.id.bitki_main_subtitle)
        tabs = findViewById(R.id.bitki_main_tabs)
        empty = findViewById(R.id.bitki_main_empty)
        presetsBox = findViewById(R.id.bitki_main_presets)
        todayBox = findViewById(R.id.bitki_main_today)
        summaryCard = findViewById(R.id.bitki_main_summary)
        ring = findViewById(R.id.bitki_main_ring)
        summaryTitle = findViewById(R.id.bitki_main_summary_title)
        summaryText = findViewById(R.id.bitki_main_summary_text)
        waterAll = findViewById(R.id.bitki_main_water_all)
        waterAllLabel = findViewById(R.id.bitki_main_water_all_label)
        todayList = findViewById(R.id.bitki_main_today_list)
        plantsBox = findViewById(R.id.bitki_main_plants)
        searchBox = findViewById(R.id.bitki_main_search_box)
        search = findViewById(R.id.bitki_main_search)
        searchClear = findViewById(R.id.bitki_main_search_clear)
        roomsScroll = findViewById(R.id.bitki_main_rooms_scroll)
        roomsRow = findViewById(R.id.bitki_main_rooms)
        plantsTitle = findViewById(R.id.bitki_main_plants_title)
        sortPill = findViewById(R.id.bitki_main_sort)
        sortLabel = findViewById(R.id.bitki_main_sort_label)
        grid = findViewById(R.id.bitki_main_grid)
        noMatch = findViewById(R.id.bitki_main_no_match)
        fab = findViewById(R.id.bitki_main_add)

        // Edge-to-edge: content below the status bar, list clear of the nav bar and the + button.
        val side = bitkiDp(20)
        val fabMargin = bitkiDp(22)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.bitki_main_root)) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            content.setPadding(bars.left + side, bars.top, bars.right + side, maxOf(bars.bottom, ime.bottom) + bitkiDp(120))
            fab.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = bars.bottom + bitkiDp(24)
                marginEnd = bars.right + fabMargin
            }
            insets
        }

        // Header
        val settings = findViewById<ImageView>(R.id.bitki_main_settings)
        settings.background = BitkiGlass.circle(this)
        BitkiDialogs.asButton(settings)
        settings.bitkiPressSpring(0.9f)
        settings.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }

        // Tabs
        tabs.setSegments(listOf(getString(R.string.bitki_main_tab_today), getString(R.string.bitki_main_tab_plants)))
        tabs.setSelectedIndex(tab, false)
        tabs.setOnSegmentSelectedListener { i -> switchTab(i) }

        // Today
        summaryCard.background = BitkiGlass.card(this, 26f)
        ring.color = bitkiColor(R.attr.bitki_accent, Color.GREEN)
        waterAll.background = BitkiGlass.pill(this)
        BitkiDialogs.asButton(waterAll)
        waterAll.bitkiPressSpring(0.96f)

        // Plants: search
        searchBox.background = BitkiGlass.pill(this)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                searchClear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                val q = s?.toString()?.trim() ?: ""
                if (q == query) return
                query = q
                if (!destroyed) renderPlants(BitkiStore.all(this@MainActivity))
            }
        })
        search.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                hideKeyboard(v)
                true
            } else {
                false
            }
        }
        BitkiDialogs.asButton(searchClear)
        searchClear.bitkiPressSpring(0.88f)
        searchClear.setOnClickListener {
            search.setText("")
            hideKeyboard(search)
        }

        // Plants: sort
        sortPill.background = BitkiGlass.pill(this)
        BitkiDialogs.asButton(sortPill)
        sortPill.bitkiPressSpring(0.94f)
        sortPill.setOnClickListener { showSortSheet() }

        // Empty state
        empty.background = BitkiGlass.card(this, 28f)
        findViewById<TextView>(R.id.bitki_main_empty_add).apply {
            background = BitkiGlass.accentPill(this@MainActivity)
            BitkiDialogs.asButton(this)
            bitkiPressSpring()
            setOnClickListener { startActivity(EditPlantActivity.intent(this@MainActivity)) }
        }

        // Floating + button
        fab.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(bitkiColor(R.attr.bitki_accent, Color.GREEN), bitkiColor(R.attr.bitki_accent2, Color.GREEN)),
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(bitkiDp(1), 0x40FFFFFF)
        }
        BitkiDialogs.asButton(fab)
        fab.bitkiPressSpring(0.88f)
        fab.setOnClickListener { startActivity(EditPlantActivity.intent(this)) }

        applyTabVisibility(BitkiStore.all(this).isNotEmpty())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.hasExtra(EXTRA_TAB)) {
            val t = intent.getIntExtra(EXTRA_TAB, tab).coerceIn(TAB_TODAY, TAB_PLANTS)
            if (t != tab) {
                tabs.setSelectedIndex(t, true)
                switchTab(t)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(K_TAB, tab)
        outState.putString(K_ROOM, roomKey)
    }

    override fun onStart() {
        super.onStart()
        BitkiStore.addListener(storeListener)
    }

    override fun onResume() {
        super.onResume()
        // The day may have changed while the screen was away, so always draw again.
        render()
        maybeAskNotifications()
    }

    override fun onStop() {
        BitkiStore.removeListener(storeListener)
        super.onStop()
    }

    override fun onDestroy() {
        destroyed = true
        loader.shutdownNow()
        super.onDestroy()
    }

    /* ====================================================================================== */
    /* Tabs and rendering                                                                     */
    /* ====================================================================================== */

    private fun switchTab(i: Int) {
        if (i == tab) return
        if (tab == TAB_PLANTS) hideKeyboard(search)
        tab = i
        applyTabVisibility(BitkiStore.all(this).isNotEmpty())
        scroll.scrollTo(0, 0)
        val shown = if (tab == TAB_TODAY) todayBox else plantsBox
        if (shown.visibility == View.VISIBLE) {
            shown.alpha = 0f
            shown.translationY = bitkiDpf(10f)
            shown.animate().alpha(1f).translationY(0f).setDuration(240L).setInterpolator(DecelerateInterpolator(1.6f)).start()
        }
    }

    private fun applyTabVisibility(hasAny: Boolean) {
        empty.visibility = if (hasAny) View.GONE else View.VISIBLE
        todayBox.visibility = if (hasAny && tab == TAB_TODAY) View.VISIBLE else View.GONE
        plantsBox.visibility = if (hasAny && tab == TAB_PLANTS) View.VISIBLE else View.GONE
    }

    /** Coalesces several store changes (e.g. "Water all") into one redraw. */
    private fun requestRender() {
        if (renderPosted || destroyed) return
        renderPosted = true
        main.post {
            renderPosted = false
            render()
        }
    }

    private fun render() {
        if (destroyed) return
        val all = BitkiStore.all(this)
        val hasAny = all.isNotEmpty()
        val due = if (hasAny) BitkiSchedule.dueNow(this, all) else emptyList()
        renderHeader(all, due)
        applyTabVisibility(hasAny)
        if (!hasAny) {
            buildPresets()
            todayList.removeAllViews()
            grid.removeAllViews()
            return
        }
        renderToday(all, due)
        renderPlants(all)
    }

    private fun renderHeader(all: List<BitkiPlant>, due: List<BitkiTask>) {
        if (all.isEmpty()) {
            subtitle.visibility = View.GONE
            return
        }
        val second = if (due.isEmpty()) getString(R.string.bitki_main_subtitle_clear)
        else resources.getQuantityString(R.plurals.bitki_main_subtitle_due, due.size, due.size)
        subtitle.text = BitkiText.plants(this, all.size) + " · " + second
        subtitle.visibility = View.VISIBLE
    }

    /* ====================================================================================== */
    /* Today tab                                                                              */
    /* ====================================================================================== */

    private fun renderToday(all: List<BitkiPlant>, due: List<BitkiTask>) {
        val soonDays = BitkiPrefs.soonDays(this)
        val soon = BitkiSchedule.comingUp(this, all, soonDays)
        val done = BitkiSchedule.doneTodayCount(all)
        val total = done + due.size
        val late = due.filter { it.late }
        val today = due.filter { !it.late }

        // Summary card
        ring.color = bitkiColor(R.attr.bitki_accent, Color.GREEN)
        ring.centerText = if (total == 0) "✓" else "$done/$total"
        ring.subText = ""
        ring.setProgress(if (total == 0) 1f else done.toFloat() / total, true)
        ring.contentDescription = getString(R.string.bitki_main_ring_desc, done, total)
        summaryTitle.text = if (due.isEmpty()) getString(R.string.bitki_main_all_done)
        else resources.getQuantityString(R.plurals.bitki_main_left, due.size, due.size)
        val parts = ArrayList<String>()
        if (done > 0) parts += resources.getQuantityString(R.plurals.bitki_main_done_today, done, done)
        if (late.isNotEmpty()) parts += resources.getQuantityString(R.plurals.bitki_main_late_count, late.size, late.size)
        if (parts.isEmpty()) {
            if (due.isNotEmpty()) {
                val n = due.map { it.plant.id }.distinct().size
                parts += resources.getQuantityString(R.plurals.bitki_main_plants_waiting, n, n)
            } else {
                val next = BitkiSchedule.tasks(this, all, 3650).firstOrNull { it.daysLeft > 0 }
                parts += if (next != null) {
                    getString(R.string.bitki_main_next, next.plant.name, BitkiText.dueIn(this, next.daysLeft))
                } else {
                    getString(R.string.bitki_main_no_schedule_any)
                }
            }
        }
        summaryText.text = parts.joinToString(" · ")

        // Water all
        val waterIds = due.filter { it.type == BitkiCareType.WATER }.map { it.plant.id }.distinct()
        if (waterIds.size >= 2) {
            waterAll.visibility = View.VISIBLE
            val label = getString(R.string.bitki_main_water_all, waterIds.size)
            waterAllLabel.text = label
            waterAll.contentDescription = label
            waterAll.setOnClickListener { waterAllNow(waterIds) }
        } else {
            waterAll.visibility = View.GONE
            waterAll.setOnClickListener(null)
        }

        // Rows
        todayList.removeAllViews()
        if (late.isNotEmpty()) {
            addSection(todayList, getString(R.string.bitki_main_sec_late), LATE_COLOR)
            late.forEach { todayList.addView(taskRow(it, true)) }
        }
        if (today.isNotEmpty()) {
            addSection(todayList, getString(R.string.bitki_main_sec_today), null)
            today.forEach { todayList.addView(taskRow(it, true)) }
        }
        if (soon.isNotEmpty()) {
            addSection(todayList, getString(R.string.bitki_main_sec_soon), null)
            soon.forEach { todayList.addView(taskRow(it, false)) }
        } else if (due.isEmpty()) {
            addSection(todayList, getString(R.string.bitki_main_sec_soon), null)
            todayList.addView(TextView(this).apply {
                text = resources.getQuantityString(R.plurals.bitki_main_nothing_soon, soonDays, soonDays)
                textSize = 14f
                typeface = bitkiFont(R.font.inter_regular)
                includeFontPadding = false
                setTextColor(bitkiColor(R.attr.bitki_textMuted, Color.GRAY))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = bitkiDp(10)
                    marginStart = bitkiDp(6)
                    marginEnd = bitkiDp(6)
                }
            })
        }
    }

    private fun addSection(parent: LinearLayout, title: String, color: Int?) {
        val tv = layoutInflater.inflate(R.layout.bitki_main_section, parent, false) as TextView
        tv.text = title
        if (color != null) tv.setTextColor(color)
        parent.addView(tv)
    }

    @DrawableRes
    private fun careIcon(type: BitkiCareType): Int = when (type) {
        BitkiCareType.WATER -> R.drawable.bitki_ic_drop
        BitkiCareType.FEED -> R.drawable.bitki_ic_sprout
        BitkiCareType.MIST -> R.drawable.bitki_ic_mist
        BitkiCareType.REPOT -> R.drawable.bitki_ic_pot
        BitkiCareType.PRUNE -> R.drawable.bitki_ic_scissors
        BitkiCareType.ROTATE -> R.drawable.bitki_ic_rotate
        BitkiCareType.NOTE -> R.drawable.bitki_ic_note
    }

    private fun buttonLabel(type: BitkiCareType): String =
        getString(if (type == BitkiCareType.FEED) R.string.bitki_main_btn_fed else R.string.bitki_main_btn_watered)

    /** One task row. [dueNow] rows get the "Watered" pill, coming-up rows a small round tick. */
    private fun taskRow(task: BitkiTask, dueNow: Boolean): View {
        val p = task.plant
        val row = layoutInflater.inflate(R.layout.bitki_main_task_row, todayList, false)
        row.background = BitkiGlass.card(this, ROW_RADIUS)

        val accent = bitkiColor(R.attr.bitki_accent, Color.GREEN)
        val muted = bitkiColor(R.attr.bitki_textMuted, Color.GRAY)

        val thumb = row.findViewById<View>(R.id.bitki_task_thumb)
        thumb.background = BitkiGlass.iconTile(this, accent, 14f)
        thumb.clipToOutline = true
        val emoji = row.findViewById<TextView>(R.id.bitki_task_emoji)
        emoji.text = p.emoji
        bindPhoto(row.findViewById(R.id.bitki_task_image), emoji, p.photo, 180)

        row.findViewById<TextView>(R.id.bitki_task_title).text = p.name
        val dueText = BitkiText.dueIn(this, task.daysLeft)
        val tone = when {
            task.late -> LATE_COLOR
            task.daysLeft == 0 -> accent
            else -> muted
        }
        row.findViewById<ImageView>(R.id.bitki_task_icon).apply {
            setImageResource(careIcon(task.type))
            imageTintList = ColorStateList.valueOf(tone)
        }
        row.findViewById<TextView>(R.id.bitki_task_meta).apply {
            text = getString(task.type.label) + " · " + dueText
            setTextColor(tone)
        }

        val doneBtn = row.findViewById<View>(R.id.bitki_task_done)
        val early = row.findViewById<ImageView>(R.id.bitki_task_early)
        val label = buttonLabel(task.type)
        if (dueNow) {
            doneBtn.visibility = View.VISIBLE
            early.visibility = View.GONE
            doneBtn.background = BitkiGlass.accentPill(this)
            val icon = row.findViewById<ImageView>(R.id.bitki_task_done_icon)
            icon.setImageResource(careIcon(task.type))
            icon.imageTintList = ColorStateList.valueOf(Color.WHITE)
            row.findViewById<TextView>(R.id.bitki_task_done_label).text = label
            doneBtn.contentDescription = getString(R.string.bitki_main_btn_desc, label, p.name)
            BitkiDialogs.asButton(doneBtn)
            doneBtn.bitkiPressSpring(0.92f)
            doneBtn.setOnClickListener { complete(row, doneBtn, icon, task) }
        } else {
            doneBtn.visibility = View.GONE
            early.visibility = View.VISIBLE
            early.background = BitkiGlass.circle(this)
            early.setImageResource(R.drawable.bitki_ic_tick)
            // Theme text color: reads on glass in every mode (accent green was dim on dark glass)
            early.imageTintList = ColorStateList.valueOf(bitkiColor(R.attr.bitki_textPrimary, Color.BLACK))
            early.contentDescription = getString(R.string.bitki_main_early_desc, p.name, label)
            BitkiDialogs.asButton(early)
            early.bitkiPressSpring(0.88f)
            early.setOnClickListener { complete(row, early, early, task) }
        }

        row.contentDescription = p.name + ", " + getString(task.type.label) + ", " + dueText
        row.bitkiPressSpring(0.98f)
        row.setOnClickListener { startActivity(PlantActivity.intent(this, p.id)) }
        return row
    }

    /** Tick animation + haptic on the button, the row slides away, then the care is logged (with Undo). */
    private fun complete(row: View, button: View, icon: ImageView, task: BitkiTask) {
        val key = task.plant.id + "/" + task.type.key
        if (!busy.add(key)) return
        button.isEnabled = false
        button.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
        )
        icon.setImageResource(R.drawable.bitki_ic_check)
        icon.animate().cancel()
        icon.scaleX = 0.4f
        icon.scaleY = 0.4f
        icon.animate().scaleX(1f).scaleY(1f).setDuration(380L).setInterpolator(OvershootInterpolator(4f)).start()
        row.animate()
            .alpha(0f)
            .translationX(bitkiDpf(28f))
            .setStartDelay(260L)
            .setDuration(220L)
            .setInterpolator(DecelerateInterpolator())
            .start()

        val app = applicationContext
        val plantId = task.plant.id
        val type = task.type
        main.postDelayed({
            val care = BitkiStore.logCare(app, plantId, type)
            busy.remove(key)
            if (destroyed) return@postDelayed
            if (care == null) {
                render()
                return@postDelayed
            }
            val plant = BitkiStore.get(app, plantId) ?: task.plant
            BitkiDialogs.toast(this, BitkiText.logged(this, plant, type), getString(R.string.bitki_undo)) {
                BitkiStore.removeCare(app, plantId, care.id)
            }
        }, 500L)
    }

    private fun waterAllNow(ids: List<String>) {
        val app = applicationContext
        val logged = BitkiStore.logCareMany(app, ids, BitkiCareType.WATER)
        if (logged.isEmpty()) return
        waterAll.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
        )
        BitkiDialogs.toast(
            this,
            resources.getQuantityString(R.plurals.bitki_main_watered_many, logged.size, logged.size),
            getString(R.string.bitki_undo),
        ) {
            logged.forEach { (plantId, care) -> BitkiStore.removeCare(app, plantId, care.id) }
        }
    }

    private fun buildPresets() {
        if (presetsBuilt) return
        presetsBuilt = true
        presetsBox.removeAllViews()
        PRESET_KEYS.forEach { key ->
            val preset = BitkiPresets.of(key) ?: return@forEach
            val name = BitkiText.presetName(this, preset)
            val chip = BitkiChips.make(this, preset.emoji + "  " + name, 38)
            chip.contentDescription = name
            chip.setOnClickListener { startActivity(EditPlantActivity.intent(this, preset = key)) }
            presetsBox.addView(chip)
        }
    }

    /* ====================================================================================== */
    /* Plants tab                                                                             */
    /* ====================================================================================== */

    private fun renderRooms(all: List<BitkiPlant>) {
        val rooms = BitkiStore.rooms(this)
        val keys = if (rooms.isEmpty()) emptyList() else {
            val list = ArrayList<String>()
            list += ROOM_ALL
            list += rooms
            if (all.any { it.room.isBlank() }) list += ROOM_NONE
            list
        }
        if (roomKey !in keys) roomKey = ROOM_ALL
        roomsScroll.visibility = if (keys.isEmpty()) View.GONE else View.VISIBLE
        if (keys != roomKeys) {
            roomKeys = keys
            roomChips.clear()
            roomsRow.removeAllViews()
            keys.forEachIndexed { i, key ->
                val label = when (key) {
                    ROOM_ALL -> getString(R.string.bitki_main_room_all)
                    ROOM_NONE -> getString(R.string.bitki_no_room)
                    else -> key
                }
                val chip = BitkiChips.make(this, label, 38)
                chip.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, bitkiDp(38)).apply {
                    if (i > 0) marginStart = bitkiDp(8)
                }
                chip.setOnClickListener {
                    if (roomKey == key) return@setOnClickListener
                    roomKey = key
                    styleRoomChips()
                    renderPlants(BitkiStore.all(this))
                }
                roomChips += key to chip
                roomsRow.addView(chip)
            }
        }
        styleRoomChips()
    }

    private fun styleRoomChips() = roomChips.forEach { (key, chip) ->
        val on = key == roomKey
        BitkiChips.style(chip, on)
        val label = chip.text.toString()
        chip.contentDescription = if (on) getString(R.string.bitki_selected, label) else label
    }

    private fun matchesRoom(p: BitkiPlant): Boolean = when (roomKey) {
        ROOM_ALL -> true
        ROOM_NONE -> p.room.isBlank()
        else -> p.room.trim() == roomKey
    }

    private fun byName(list: List<BitkiPlant>): List<BitkiPlant> =
        list.sortedWith(Comparator { a: BitkiPlant, b: BitkiPlant -> collator.compare(a.name, b.name) })

    private fun byNext(list: List<BitkiPlant>): List<BitkiPlant> {
        val soonest = list.associate { it.id to BitkiSchedule.soonest(this, it) }
        return list.sortedWith(Comparator { a: BitkiPlant, b: BitkiPlant ->
            val c = (soonest[a.id] ?: Int.MAX_VALUE).compareTo(soonest[b.id] ?: Int.MAX_VALUE)
            if (c != 0) c else collator.compare(a.name, b.name)
        })
    }

    private fun sortLabelRes(sort: String): Int = when (sort) {
        BitkiPrefs.SORT_NAME -> R.string.bitki_main_sort_name
        BitkiPrefs.SORT_ROOM -> R.string.bitki_main_sort_room
        else -> R.string.bitki_main_sort_next
    }

    private fun renderPlants(all: List<BitkiPlant>) {
        if (all.isEmpty()) {
            grid.removeAllViews()
            return
        }
        renderRooms(all)
        val filtered = all.filter { matchesRoom(it) }
        val shown = if (query.isEmpty()) filtered else BitkiStore.search(filtered, query) { p ->
            p.preset?.let { BitkiText.presetName(this, it) } ?: ""
        }

        val sort = BitkiPrefs.sort(this)
        val sortName = getString(sortLabelRes(sort))
        sortLabel.text = sortName
        sortPill.contentDescription = getString(R.string.bitki_main_sort_desc, sortName)
        plantsTitle.text = if (query.isEmpty() && roomKey == ROOM_ALL) getString(R.string.bitki_main_all_plants)
        else BitkiText.plants(this, shown.size)

        grid.removeAllViews()
        if (sort == BitkiPrefs.SORT_ROOM) {
            val groups = shown.groupBy { it.room.trim() }
            val named = groups.keys.filter { it.isNotBlank() }
                .sortedWith(Comparator { a: String, b: String -> collator.compare(a, b) })
            val order = if (groups.containsKey("")) named + "" else named
            order.forEach { room ->
                val plants = byName(groups[room] ?: emptyList())
                if (plants.isEmpty()) return@forEach
                val title = (if (room.isBlank()) getString(R.string.bitki_no_room) else room) + " · " + plants.size
                addSection(grid, title, null)
                addGridRows(plants, true)
            }
        } else {
            addGridRows(if (sort == BitkiPrefs.SORT_NAME) byName(shown) else byNext(shown), false)
        }
        noMatch.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun addGridRows(plants: List<BitkiPlant>, afterHeader: Boolean) {
        var row: LinearLayout? = null
        plants.forEachIndexed { i, p ->
            if (i % 2 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    isBaselineAligned = false
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = bitkiDp(if (afterHeader && i == 0) 10 else 12)
                    }
                }
                grid.addView(row)
            }
            val parent = row ?: return@forEachIndexed
            parent.addView(plantCard(p, parent, i % 2 == 1))
        }
        if (plants.size % 2 == 1) {
            row?.addView(Space(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, bitkiDp(1), 1f).apply { marginStart = bitkiDp(12) }
            })
        }
    }

    private fun placeholderTile(): GradientDrawable {
        val a1 = bitkiColor(R.attr.bitki_accent, Color.GREEN)
        val a2 = bitkiColor(R.attr.bitki_accent2, a1)
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(bitkiAlpha(a1, 0.26f), bitkiAlpha(a2, 0.12f)),
        )
    }

    /** Clips a view to rounded top corners only (the bottom of the outline lies below the view). */
    private fun roundTop(v: View, radiusDp: Float) {
        val r = bitkiDpf(radiusDp)
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height + r.toInt() + 1, r)
            }
        }
        v.clipToOutline = true
    }

    private fun plantCard(p: BitkiPlant, parent: ViewGroup, second: Boolean): View {
        val card = layoutInflater.inflate(R.layout.bitki_main_item_card, parent, false)
        card.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
            if (second) marginStart = bitkiDp(12)
        }
        card.background = BitkiGlass.card(this, CARD_RADIUS)
        card.clipToOutline = true

        val imageBox = card.findViewById<View>(R.id.bitki_card_image_box)
        imageBox.background = placeholderTile()
        roundTop(imageBox, CARD_RADIUS)
        val emoji = card.findViewById<TextView>(R.id.bitki_card_emoji)
        emoji.text = p.emoji
        bindPhoto(card.findViewById(R.id.bitki_card_image), emoji, p.photo, 600)

        card.findViewById<TextView>(R.id.bitki_card_title).text = p.name
        val meta = BitkiText.meta(this, p).ifBlank { BitkiText.every(this, p.waterEvery) }
        card.findViewById<TextView>(R.id.bitki_card_meta).text = meta

        val accent = bitkiColor(R.attr.bitki_accent, Color.GREEN)
        val muted = bitkiColor(R.attr.bitki_textMuted, Color.GRAY)
        var dueText = getString(R.string.bitki_no_schedule)
        var tone = muted
        val left: Int = BitkiSchedule.daysLeft(this, p, BitkiCareType.WATER) ?: Int.MIN_VALUE
        if (left != Int.MIN_VALUE) {
            if (left > 0 && BitkiSchedule.doneToday(p, BitkiCareType.WATER)) {
                dueText = getString(R.string.bitki_main_watered_today)
                tone = accent
            } else {
                dueText = BitkiText.dueIn(this, left)
                tone = when {
                    left < 0 -> LATE_COLOR
                    left == 0 -> accent
                    else -> muted
                }
            }
        }
        card.findViewById<TextView>(R.id.bitki_card_due).apply {
            text = dueText
            setTextColor(tone)
        }
        card.findViewById<ImageView>(R.id.bitki_card_drop).imageTintList = ColorStateList.valueOf(tone)

        card.contentDescription = getString(R.string.bitki_main_card_desc, p.name, meta, dueText)
        card.bitkiPressSpring(0.97f)
        card.setOnClickListener { startActivity(PlantActivity.intent(this, p.id)) }
        card.setOnLongClickListener {
            showPlantActions(p.id)
            true
        }
        return card
    }

    /** Shows the photo when there is one (decoded on a background thread), else the emoji tile. */
    private fun bindPhoto(image: ImageView, emoji: TextView, photo: String, maxPx: Int) {
        if (photo.isBlank()) {
            image.tag = null
            image.setImageDrawable(null)
            image.visibility = View.GONE
            emoji.visibility = View.VISIBLE
            return
        }
        val key = "$photo@$maxPx"
        image.tag = key
        val cached = thumbs.get(key)
        if (cached != null) {
            image.setImageBitmap(cached)
            image.visibility = View.VISIBLE
            emoji.visibility = View.GONE
            return
        }
        image.visibility = View.GONE
        emoji.visibility = View.VISIBLE
        val app = applicationContext
        try {
            loader.execute {
                val bmp = BitkiPhotos.load(app, photo, maxPx)
                main.post {
                    if (destroyed || bmp == null) return@post
                    thumbs.put(key, bmp)
                    if (image.tag == key) {
                        image.setImageBitmap(bmp)
                        image.alpha = 0f
                        image.visibility = View.VISIBLE
                        image.animate().alpha(1f).setDuration(180L).withEndAction { emoji.visibility = View.GONE }.start()
                    }
                }
            }
        } catch (e: RejectedExecutionException) {
            // Screen is closing.
        }
    }

    /* ====================================================================================== */
    /* Sheets and actions                                                                     */
    /* ====================================================================================== */

    private fun showPlantActions(id: String) {
        val p = BitkiStore.get(this, id) ?: return
        val items = ArrayList<BitkiAction>()
        if (p.waterEvery > 0 || p.feedEvery <= 0) {
            items += BitkiAction(getString(R.string.bitki_main_btn_watered), R.drawable.bitki_ic_drop) {
                logWithUndo(id, BitkiCareType.WATER)
            }
        }
        if (p.feedEvery > 0) {
            items += BitkiAction(getString(R.string.bitki_main_btn_fed), R.drawable.bitki_ic_sprout) {
                logWithUndo(id, BitkiCareType.FEED)
            }
        }
        items += BitkiAction(getString(R.string.bitki_edit), R.drawable.bitki_ic_pencil) {
            startActivity(EditPlantActivity.intent(this, id))
        }
        items += BitkiAction(getString(R.string.bitki_delete), R.drawable.bitki_ic_trash, true) {
            confirmDelete(id)
        }
        BitkiDialogs.actions(this, p.name, items)
    }

    private fun logWithUndo(plantId: String, type: BitkiCareType) {
        val app = applicationContext
        val care = BitkiStore.logCare(app, plantId, type) ?: return
        val plant = BitkiStore.get(app, plantId) ?: return
        BitkiDialogs.toast(this, BitkiText.logged(this, plant, type), getString(R.string.bitki_undo)) {
            BitkiStore.removeCare(app, plantId, care.id)
        }
    }

    private fun confirmDelete(id: String) {
        val p = BitkiStore.get(this, id) ?: return
        BitkiDialogs.confirm(
            this,
            getString(R.string.bitki_main_delete_title, p.name),
            getString(R.string.bitki_main_delete_text),
            getString(R.string.bitki_delete),
            true,
        ) {
            BitkiStore.delete(applicationContext, id)
            BitkiDialogs.toast(this, getString(R.string.bitki_deleted))
        }
    }

    private fun showSortSheet() {
        val current = BitkiPrefs.sort(this)
        fun item(sort: String, @DrawableRes icon: Int): BitkiAction = BitkiAction(
            getString(sortLabelRes(sort)) + (if (sort == current) "  ✓" else ""),
            icon,
        ) {
            if (BitkiPrefs.sort(this) != sort) {
                BitkiPrefs.setSort(this, sort)
                renderPlants(BitkiStore.all(this))
            }
        }
        BitkiDialogs.actions(
            this,
            getString(R.string.bitki_main_sort),
            listOf(
                item(BitkiPrefs.SORT_NEXT, R.drawable.bitki_ic_calendar),
                item(BitkiPrefs.SORT_NAME, R.drawable.bitki_ic_list),
                item(BitkiPrefs.SORT_ROOM, R.drawable.bitki_ic_home),
            ),
        )
    }

    /* ====================================================================================== */
    /* Notification permission (Android 13+), asked once                                     */
    /* ====================================================================================== */

    private fun maybeAskNotifications() {
        if (Build.VERSION.SDK_INT < 33) return
        if (!BitkiPrefs.remindOn(this)) return
        if (BitkiStore.all(this).isEmpty()) return
        if (!BitkiNotifier.needsPermission(this)) return
        val sp = getSharedPreferences(MAIN_PREFS, Context.MODE_PRIVATE)
        if (sp.getBoolean(K_ASKED_NOTIF, false)) return
        sp.edit().putBoolean(K_ASKED_NOTIF, true).apply()
        try {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } catch (e: Exception) {
            // No permission UI on this device.
        }
    }

    private fun hideKeyboard(v: View) {
        v.clearFocus()
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
    }
}
