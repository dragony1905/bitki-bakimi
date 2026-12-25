package com.dragony.bitkibakimi.ui

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import com.dragony.bitkibakimi.R
import com.dragony.bitkibakimi.data.BitkiCare
import com.dragony.bitkibakimi.data.BitkiCareType
import com.dragony.bitkibakimi.data.BitkiPhotos
import com.dragony.bitkibakimi.data.BitkiPlant
import com.dragony.bitkibakimi.data.BitkiSchedule
import com.dragony.bitkibakimi.data.BitkiStore
import java.time.LocalDate

/**
 * One plant: photo (or emoji) hero, name, room and light, two care cards with rings
 * (water, fertilize) and one-tap "Watered" / "Fertilized", other care, a care tip from the
 * preset, the plant's notes and the care history grouped by day.
 */
class PlantActivity : BitkiBaseActivity() {

    companion object {
        const val EXTRA_ID = "plant_id"
        private const val STATE_SHOW_ALL = "bitki_plant_state_show_all"
        private const val HERO_DP = 300
        private const val HISTORY_LIMIT = 30
        private const val NARROW_DP = 340

        fun intent(ctx: Context, id: String): Intent =
            Intent(ctx, PlantActivity::class.java).putExtra(EXTRA_ID, id)

        /** The line icon for a care type. */
        @DrawableRes
        internal fun iconOf(type: BitkiCareType): Int = when (type) {
            BitkiCareType.WATER -> R.drawable.bitki_ic_drop
            BitkiCareType.FEED -> R.drawable.bitki_ic_sprout
            BitkiCareType.MIST -> R.drawable.bitki_ic_mist
            BitkiCareType.REPOT -> R.drawable.bitki_ic_pot
            BitkiCareType.PRUNE -> R.drawable.bitki_ic_scissors
            BitkiCareType.ROTATE -> R.drawable.bitki_ic_rotate
            BitkiCareType.NOTE -> R.drawable.bitki_ic_note
        }
    }

    /** The views of one care card (water or fertilize). */
    private class CareViews(
        val type: BitkiCareType,
        val card: LinearLayout,
        val tile: View,
        val icon: ImageView,
        val ring: BitkiCareRing,
        val due: TextView,
        val last: TextView,
        val every: TextView,
        val action: View,
        val actionIcon: ImageView,
        val actionText: TextView,
    )

    private lateinit var plantId: String
    private var plant: BitkiPlant? = null
    private var photoName: String? = null
    private var showAllHistory = false
    private var activeDialog: Dialog? = null
    private var listening = false

    private lateinit var root: View
    private lateinit var scroll: NestedScrollView
    private lateinit var content: View
    private lateinit var hero: FrameLayout
    private lateinit var photo: ImageView
    private lateinit var emoji: TextView
    private lateinit var heroFade: View
    private lateinit var body: View
    private lateinit var topbar: View
    private lateinit var topbarTitle: TextView
    private lateinit var title: TextView
    private lateinit var meta: TextView
    private lateinit var lightChip: TextView
    private lateinit var cares: LinearLayout
    private lateinit var caresGap: View
    private lateinit var water: CareViews
    private lateinit var feed: CareViews
    private lateinit var season: View
    private lateinit var seasonText: TextView
    private lateinit var moreCare: View
    private lateinit var tipCard: View
    private lateinit var tipText: TextView
    private lateinit var tipSuggested: TextView
    private lateinit var notesCard: View
    private lateinit var notesText: TextView
    private lateinit var historyCount: TextView
    private lateinit var historyEmpty: TextView
    private lateinit var historyList: LinearLayout
    private lateinit var historyAll: TextView

    private val storeListener = BitkiStore.Listener { rebind(force = false) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getStringExtra(EXTRA_ID)
        val p = if (id.isNullOrBlank()) null else BitkiStore.get(this, id)
        if (id.isNullOrBlank() || p == null) {
            finish()
            return
        }
        plantId = id
        showAllHistory = savedInstanceState?.getBoolean(STATE_SHOW_ALL, false) ?: false
        setContentView(R.layout.bitki_activity_plant)
        findViews()
        setupChrome()
        setupInsets()
        layoutCares()
        bind(p, animate = false)
    }

    override fun onStart() {
        super.onStart()
        if (::plantId.isInitialized && !listening) {
            BitkiStore.addListener(storeListener)
            listening = true
        }
    }

    override fun onStop() {
        if (listening) {
            BitkiStore.removeListener(storeListener)
            listening = false
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (!::plantId.isInitialized || isFinishing) return
        // Always rebind: the day may have changed, or the seasonal setting.
        rebind(force = true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_SHOW_ALL, showAllHistory)
    }

    override fun onDestroy() {
        if (listening) {
            BitkiStore.removeListener(storeListener)
            listening = false
        }
        activeDialog?.let {
            try {
                if (it.isShowing) it.dismiss()
            } catch (e: Exception) {
                // already gone
            }
        }
        activeDialog = null
        super.onDestroy()
    }

    /* ---------------- Setup ---------------- */

    private fun findViews() {
        root = findViewById(R.id.bitki_plant_root)
        scroll = findViewById(R.id.bitki_plant_scroll)
        content = findViewById(R.id.bitki_plant_content)
        hero = findViewById(R.id.bitki_plant_hero)
        photo = findViewById(R.id.bitki_plant_photo)
        emoji = findViewById(R.id.bitki_plant_emoji)
        heroFade = findViewById(R.id.bitki_plant_hero_fade)
        body = findViewById(R.id.bitki_plant_body)
        topbar = findViewById(R.id.bitki_plant_topbar)
        topbarTitle = findViewById(R.id.bitki_plant_topbar_title)
        title = findViewById(R.id.bitki_plant_title)
        meta = findViewById(R.id.bitki_plant_meta)
        lightChip = findViewById(R.id.bitki_plant_light)
        cares = findViewById(R.id.bitki_plant_cares)
        caresGap = findViewById(R.id.bitki_plant_cares_gap)
        water = CareViews(
            type = BitkiCareType.WATER,
            card = findViewById(R.id.bitki_plant_water_card),
            tile = findViewById(R.id.bitki_plant_water_tile),
            icon = findViewById(R.id.bitki_plant_water_icon),
            ring = findViewById(R.id.bitki_plant_water_ring),
            due = findViewById(R.id.bitki_plant_water_due),
            last = findViewById(R.id.bitki_plant_water_last),
            every = findViewById(R.id.bitki_plant_water_every),
            action = findViewById(R.id.bitki_plant_water),
            actionIcon = findViewById(R.id.bitki_plant_water_action_icon),
            actionText = findViewById(R.id.bitki_plant_water_action_text),
        )
        feed = CareViews(
            type = BitkiCareType.FEED,
            card = findViewById(R.id.bitki_plant_feed_card),
            tile = findViewById(R.id.bitki_plant_feed_tile),
            icon = findViewById(R.id.bitki_plant_feed_icon),
            ring = findViewById(R.id.bitki_plant_feed_ring),
            due = findViewById(R.id.bitki_plant_feed_due),
            last = findViewById(R.id.bitki_plant_feed_last),
            every = findViewById(R.id.bitki_plant_feed_every),
            action = findViewById(R.id.bitki_plant_feed),
            actionIcon = findViewById(R.id.bitki_plant_feed_action_icon),
            actionText = findViewById(R.id.bitki_plant_feed_action_text),
        )
        season = findViewById(R.id.bitki_plant_season)
        seasonText = findViewById(R.id.bitki_plant_season_text)
        moreCare = findViewById(R.id.bitki_plant_more_care)
        tipCard = findViewById(R.id.bitki_plant_tip_card)
        tipText = findViewById(R.id.bitki_plant_tip_text)
        tipSuggested = findViewById(R.id.bitki_plant_tip_suggested)
        notesCard = findViewById(R.id.bitki_plant_notes_card)
        notesText = findViewById(R.id.bitki_plant_notes_text)
        historyCount = findViewById(R.id.bitki_plant_history_count)
        historyEmpty = findViewById(R.id.bitki_plant_history_empty)
        historyList = findViewById(R.id.bitki_plant_history_list)
        historyAll = findViewById(R.id.bitki_plant_history_all)
    }

    private fun setupChrome() {
        val accent = bitkiColor(R.attr.bitki_accent, Color.GREEN)
        val bg = bitkiColor(android.R.attr.colorBackground, Color.WHITE)

        // Round glass buttons over the hero
        val back = findViewById<ImageView>(R.id.bitki_plant_back)
        val edit = findViewById<ImageView>(R.id.bitki_plant_edit)
        listOf(back, edit).forEach { b ->
            b.background = BitkiGlass.circle(this)
            b.bitkiPressSpring(0.9f)
            BitkiDialogs.asButton(b)
        }
        back.setOnClickListener { finish() }
        edit.setOnClickListener {
            try {
                startActivity(EditPlantActivity.intent(this, plantId))
            } catch (e: ActivityNotFoundException) {
                // nothing to open
            }
        }

        // The bar behind the floating buttons fades in (with the name) once the hero scrolls away.
        val topBg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(bitkiAlpha(bg, 0.96f), bitkiAlpha(bg, 0.82f), bitkiAlpha(bg, 0f)),
        )
        topBg.alpha = 0
        topbar.background = topBg
        scroll.setOnScrollChangeListener(NestedScrollView.OnScrollChangeListener { _, _, y, _, _ ->
            val start = hero.height - topbar.height * 2
            val p = if (start <= 0) 1f else ((y - start).toFloat() / topbar.height.coerceAtLeast(1)).coerceIn(0f, 1f)
            topBg.alpha = (p * 255).toInt()
            topbarTitle.alpha = p
        })

        heroFade.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(bitkiAlpha(bg, 0f), bitkiAlpha(bg, 0.55f), bg),
        )

        // Glass surfaces
        listOf(water.card, feed.card, tipCard, notesCard, findViewById<View>(R.id.bitki_plant_history_card))
            .forEach { it.background = BitkiGlass.card(this, 24f) }
        season.background = BitkiGlass.card(this, 18f)
        lightChip.background = BitkiGlass.pill(this)
        lightChip.typeface = bitkiFont(R.font.inter_medium)

        // Care cards
        listOf(water, feed).forEach { v ->
            v.tile.background = BitkiGlass.iconTile(this, v.type.color, 9f)
            v.icon.imageTintList = ColorStateList.valueOf(v.type.color)
            v.ring.color = v.type.color
            v.actionText.typeface = bitkiFont(R.font.inter_semibold)
            BitkiDialogs.asButton(v.action)
            v.action.bitkiPressSpring(0.94f)
            v.action.setOnClickListener { logCare(v.type, "", v) }
        }
        findViewById<ImageView>(R.id.bitki_plant_season_icon).imageTintList =
            ColorStateList.valueOf(BitkiCareType.WATER.color)

        // Log other care
        moreCare.background = BitkiGlass.pill(this)
        findViewById<ImageView>(R.id.bitki_plant_more_care_icon).imageTintList = ColorStateList.valueOf(accent)
        BitkiDialogs.asButton(moreCare)
        moreCare.bitkiPressSpring(0.96f)
        moreCare.setOnClickListener { showMoreCare() }

        // Care tip
        findViewById<View>(R.id.bitki_plant_tip_tile).background = BitkiGlass.iconTile(this, accent, 11f)
        findViewById<ImageView>(R.id.bitki_plant_tip_icon).imageTintList = ColorStateList.valueOf(accent)

        // History "Show all"
        historyAll.background = BitkiGlass.pill(this)
        historyAll.typeface = bitkiFont(R.font.inter_semibold)
        BitkiDialogs.asButton(historyAll)
        historyAll.bitkiPressSpring(0.94f)
        historyAll.setOnClickListener {
            showAllHistory = !showAllHistory
            plant?.let { bindHistory(it) }
        }
    }

    private fun setupInsets() {
        val side = bitkiDp(20)
        val heroBase = bitkiDp(HERO_DP)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            topbar.setPadding(bars.left + bitkiDp(16), bars.top + bitkiDp(8), bars.right + bitkiDp(16), bitkiDp(10))
            hero.layoutParams = hero.layoutParams.apply { height = heroBase + bars.top }
            emoji.translationY = bars.top / 2f - bitkiDpf(12f)
            body.setPadding(bars.left + side, 0, bars.right + side, 0)
            content.setPadding(0, 0, 0, bars.bottom + bitkiDp(28))
            insets
        }
    }

    /** Water and fertilize side by side; stacked on narrow screens. */
    private fun layoutCares() {
        val narrow = resources.configuration.screenWidthDp in 1 until NARROW_DP
        cares.orientation = if (narrow) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        listOf(water.card, feed.card).forEach { card ->
            card.layoutParams = if (narrow) {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            } else {
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            }
        }
        caresGap.layoutParams = LinearLayout.LayoutParams(bitkiDp(12), bitkiDp(12))
    }

    /* ---------------- Binding ---------------- */

    private fun rebind(force: Boolean) {
        if (!::plantId.isInitialized || isFinishing || isDestroyed) return
        val p = BitkiStore.get(this, plantId)
        if (p == null) {
            finish()
            return
        }
        if (!force && p == plant) return
        bind(p, animate = true)
    }

    private fun bind(p: BitkiPlant, animate: Boolean) {
        plant = p
        bindHero(p)
        title.text = p.name
        topbarTitle.text = p.name

        val metaText = BitkiText.meta(this, p)
        meta.text = metaText
        meta.visibility = if (metaText.isBlank()) View.GONE else View.VISIBLE

        val lightLabel = getString(p.light.label)
        lightChip.text = getString(R.string.bitki_plant_light_chip, p.light.emoji, lightLabel)
        lightChip.contentDescription = getString(R.string.bitki_plant_light_desc, lightLabel)

        bindCare(water, p, animate)
        bindCare(feed, p, animate)

        val note = BitkiText.seasonNote(this, p)
        season.visibility = if (note == null) View.GONE else View.VISIBLE
        seasonText.text = note ?: ""

        bindTip(p)

        val notes = p.note.trim()
        notesCard.visibility = if (notes.isEmpty()) View.GONE else View.VISIBLE
        notesText.text = notes

        bindHistory(p)
    }

    private fun bindHero(p: BitkiPlant) {
        val a1 = bitkiColor(R.attr.bitki_accent, Color.GREEN)
        val a2 = bitkiColor(R.attr.bitki_accent2, a1)
        hero.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(bitkiAlpha(a1, 0.42f), bitkiAlpha(a2, 0.24f)),
        )
        emoji.text = p.emoji.ifBlank { "🪴" }
        photo.contentDescription = getString(R.string.bitki_plant_photo_desc, p.name)

        val name = p.photo
        if (name.isBlank() || !BitkiPhotos.exists(this, name)) {
            photoName = null
            photo.setImageDrawable(null)
            photo.visibility = View.GONE
            emoji.visibility = View.VISIBLE
            return
        }
        if (name == photoName) return
        photoName = name
        val app = applicationContext
        Thread {
            val bmp = BitkiPhotos.load(app, name, 1200)
            runOnUiThread {
                if (isDestroyed || photoName != name) return@runOnUiThread
                if (bmp != null) {
                    photo.setImageBitmap(bmp)
                    photo.visibility = View.VISIBLE
                    emoji.visibility = View.GONE
                    photo.alpha = 0f
                    photo.animate().alpha(1f).setDuration(260L).start()
                } else {
                    photo.visibility = View.GONE
                    emoji.visibility = View.VISIBLE
                }
            }
        }.start()
    }

    private fun bindCare(v: CareViews, p: BitkiPlant, animate: Boolean) {
        val type = v.type
        val primary = bitkiColor(R.attr.bitki_textPrimary, Color.BLACK)
        val scheduled = p.every(type) > 0
        val every = BitkiSchedule.effectiveEvery(this, p, type)
        val left = BitkiSchedule.daysLeft(this, p, type)
        val done = BitkiSchedule.doneToday(p, type)
        val last = p.last(type)

        // Ring
        when {
            done -> {
                v.ring.centerText = "✓"
                v.ring.subText = ""
            }
            left == null -> {
                v.ring.centerText = "–"
                v.ring.subText = ""
            }
            left!! < 0 -> {
                v.ring.centerText = "!"
                v.ring.subText = ""
            }
            else -> {
                v.ring.centerText = left.toString()
                v.ring.subText = getString(R.string.bitki_days_suffix)
            }
        }
        v.ring.color = type.color
        v.ring.setProgress(if (every <= 0) 0f else BitkiSchedule.progress(this, p, type), animate)

        // Texts
        val dueText = BitkiText.due(this, p, type)
        v.due.text = dueText
        val dueColor = if (done || left == null) primary
        else if (left < 0) BitkiDialogs.RED
        else if (left == 0) type.color
        else primary
        v.due.setTextColor(dueColor)
        v.last.text = if (last <= 0L) getString(R.string.bitki_plant_last_never)
        else getString(R.string.bitki_plant_last, BitkiText.ago(this, last))
        v.every.text = if (!scheduled) getString(R.string.bitki_plant_set_in_edit) else BitkiText.every(this, every)

        // Action pill: filled with the care color; soft tint once done today (still tappable).
        if (done) {
            v.action.background = tintPill(type.color)
            v.actionText.setTextColor(type.color)
            v.actionIcon.imageTintList = ColorStateList.valueOf(type.color)
        } else {
            v.action.background = colorPill(type.color)
            v.actionText.setTextColor(Color.WHITE)
            v.actionIcon.imageTintList = ColorStateList.valueOf(Color.WHITE)
        }
        v.due.contentDescription = if (done) "$dueText, ${getString(R.string.bitki_plant_done_today)}" else null
    }

    private fun bindTip(p: BitkiPlant) {
        val preset = p.preset
        if (preset == null) {
            tipCard.visibility = View.GONE
            return
        }
        tipCard.visibility = View.VISIBLE
        tipText.text = getString(preset.tip)
        val parts = ArrayList<String>()
        if (preset.waterDays > 0) {
            parts += resources.getQuantityString(R.plurals.bitki_plant_sugg_water, preset.waterDays, preset.waterDays)
        }
        if (preset.feedDays > 0) {
            parts += resources.getQuantityString(R.plurals.bitki_plant_sugg_feed, preset.feedDays, preset.feedDays)
        }
        if (parts.isEmpty()) {
            tipSuggested.visibility = View.GONE
        } else {
            tipSuggested.visibility = View.VISIBLE
            tipSuggested.text = getString(R.string.bitki_plant_suggested, parts.joinToString(" · "))
        }
    }

    /* ---------------- History ---------------- */

    private fun bindHistory(p: BitkiPlant) {
        historyList.removeAllViews()
        val all = p.history.sortedByDescending { it.at }
        historyCount.text =
            if (all.isEmpty()) "" else resources.getQuantityString(R.plurals.bitki_plant_entries, all.size, all.size)
        historyEmpty.visibility = if (all.isEmpty()) View.VISIBLE else View.GONE
        historyList.visibility = if (all.isEmpty()) View.GONE else View.VISIBLE

        val shown = if (showAllHistory) all else all.take(HISTORY_LIMIT)
        val today = BitkiSchedule.today()
        var lastDay: LocalDate? = null
        for (c in shown) {
            val day = BitkiSchedule.dayOf(c.at)
            if (day != lastDay) {
                historyList.addView(dayHeader(day, today, lastDay == null))
                lastDay = day
            }
            historyList.addView(historyRow(c))
        }

        val more = all.size > HISTORY_LIMIT
        historyAll.visibility = if (more) View.VISIBLE else View.GONE
        historyAll.text = getString(if (showAllHistory) R.string.bitki_plant_show_less else R.string.bitki_plant_show_all)
    }

    private fun dayHeader(day: LocalDate, today: LocalDate, first: Boolean): View {
        val label = when (day) {
            today -> getString(R.string.bitki_plant_today)
            today.minusDays(1) -> getString(R.string.bitki_plant_yesterday)
            else -> {
                val long = BitkiText.longDate(this, day)
                if (day.year != today.year) "$long ${day.year}" else long
            }
        }
        return TextView(this).apply {
            text = label
            textSize = 12.5f
            typeface = bitkiFont(R.font.inter_semibold)
            letterSpacing = 0.03f
            includeFontPadding = false
            setTextColor(bitkiColor(R.attr.bitki_textMuted, Color.GRAY))
            maxLines = 1
            setPadding(0, bitkiDp(if (first) 12 else 18), bitkiDp(6), bitkiDp(4))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            ViewCompat.setAccessibilityHeading(this, true)
        }
    }

    private fun historyRow(c: BitkiCare): View {
        val row = layoutInflater.inflate(R.layout.bitki_plant_history_row, historyList, false)
        val tone = c.type.color
        row.findViewById<View>(R.id.bitki_plant_history_tile).background = BitkiGlass.iconTile(this, tone, 11f)
        row.findViewById<ImageView>(R.id.bitki_plant_history_icon).apply {
            setImageResource(iconOf(c.type))
            imageTintList = ColorStateList.valueOf(tone)
        }
        val label = getString(c.type.doneLabel)
        row.findViewById<TextView>(R.id.bitki_plant_history_label).text = label
        val note = c.note.trim()
        row.findViewById<TextView>(R.id.bitki_plant_history_note).apply {
            text = note
            visibility = if (note.isEmpty()) View.GONE else View.VISIBLE
        }
        val time = BitkiText.time(c.at)
        row.findViewById<TextView>(R.id.bitki_plant_history_time).text = time
        row.contentDescription = listOf(label, note, time).filter { it.isNotBlank() }.joinToString(", ")

        row.bitkiPressSpring(0.98f)
        row.setOnLongClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            confirmDeleteEntry(c)
            true
        }
        val more = row.findViewById<ImageView>(R.id.bitki_plant_history_more)
        BitkiDialogs.asButton(more)
        more.bitkiPressSpring(0.88f)
        more.setOnClickListener { confirmDeleteEntry(c) }
        return row
    }

    private fun confirmDeleteEntry(c: BitkiCare) {
        val dateText = BitkiText.shortDate(this, BitkiSchedule.dayOf(c.at))
        val message = getString(
            R.string.bitki_plant_entry_delete_msg,
            getString(c.type.doneLabel),
            dateText,
            BitkiText.time(c.at),
        )
        activeDialog = BitkiDialogs.confirm(
            this,
            getString(R.string.bitki_plant_entry_delete_title),
            message,
            getString(R.string.bitki_delete),
            true,
        ) {
            BitkiStore.removeCare(this, plantId, c.id)
            BitkiDialogs.toast(this, getString(R.string.bitki_plant_entry_deleted), getString(R.string.bitki_undo)) {
                // Put it back with the same time and note.
                BitkiStore.logCare(this, plantId, c.type, c.note, c.at)
            }
        }
    }

    /* ---------------- Logging care ---------------- */

    private fun logCare(type: BitkiCareType, note: String, views: CareViews?) {
        val p = plant ?: return
        val care = BitkiStore.logCare(this, p.id, type, note)
        if (care == null) {
            finish()
            return
        }
        haptic(views?.action ?: root)
        BitkiStore.get(this, p.id)?.let { bind(it, animate = true) }
        views?.let { pop(it.ring) }
        val message = if (type == BitkiCareType.NOTE) getString(R.string.bitki_plant_note_saved) else BitkiText.logged(this, p, type)
        BitkiDialogs.toast(this, message, getString(R.string.bitki_undo)) {
            BitkiStore.removeCare(this, p.id, care.id)
        }
    }

    private fun haptic(v: View) {
        val c = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
        else HapticFeedbackConstants.VIRTUAL_KEY
        v.performHapticFeedback(c)
    }

    private fun pop(v: View) {
        v.animate().cancel()
        v.scaleX = 0.82f
        v.scaleY = 0.82f
        v.animate()
            .scaleX(1f).scaleY(1f)
            .setDuration(480L)
            .setInterpolator(OvershootInterpolator(3f))
            .start()
    }

    private fun showMoreCare() {
        val items = BitkiCareType.extra.map { t ->
            BitkiAction(getString(t.label), iconOf(t)) {
                if (t == BitkiCareType.NOTE) showNoteSheet() else logCare(t, "", null)
            }
        }
        activeDialog = BitkiDialogs.actions(this, getString(R.string.bitki_plant_more_care), items)
    }

    /* ---------------- Note sheet ---------------- */

    private fun showNoteSheet() {
        if (plant == null || isFinishing) return
        val accent = bitkiColor(R.attr.bitki_accent, Color.GREEN)
        val sheetRoot = layoutInflater.inflate(R.layout.bitki_plant_note_sheet, FrameLayout(this), false)
        val card = sheetRoot.findViewById<View>(R.id.bitki_plant_note_card)
        card.background = BitkiDialogs.sheetBackground(this, 28f)
        sheetRoot.findViewById<View>(R.id.bitki_plant_note_tile).background = BitkiGlass.iconTile(this, accent, 11f)
        sheetRoot.findViewById<ImageView>(R.id.bitki_plant_note_icon).imageTintList = ColorStateList.valueOf(accent)

        val input = sheetRoot.findViewById<EditText>(R.id.bitki_plant_note_input)
        input.background = BitkiGlass.card(this, 18f)
        input.typeface = bitkiFont(R.font.inter_regular)

        val cancel = sheetRoot.findViewById<TextView>(R.id.bitki_plant_note_cancel)
        val save = sheetRoot.findViewById<TextView>(R.id.bitki_plant_note_save)
        cancel.background = BitkiGlass.pill(this)
        save.background = BitkiGlass.accentPill(this)
        listOf(cancel, save).forEach {
            BitkiDialogs.asButton(it)
            it.bitkiPressSpring(0.95f)
            it.typeface = bitkiFont(R.font.inter_semibold)
        }

        fun refresh() {
            val ok = !input.text?.toString().isNullOrBlank()
            save.isEnabled = ok
            save.alpha = if (ok) 1f else 0.45f
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = refresh()
        })
        refresh()

        val dialog = BitkiDialogs.newDialog(this, sheetRoot)
        activeDialog = dialog
        fun close() {
            hideKeyboard(input)
            try {
                if (dialog.isShowing) dialog.dismiss()
            } catch (e: Exception) {
                // window already gone
            }
        }
        save.setOnClickListener {
            val text = input.text?.toString()?.trim().orEmpty()
            if (text.isEmpty()) return@setOnClickListener
            close()
            logCare(BitkiCareType.NOTE, text, null)
        }
        cancel.setOnClickListener { close() }
        sheetRoot.setOnClickListener { close() }

        // Keep the sheet above the navigation bar.
        val basePad = sheetRoot.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(sheetRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, basePad + bars.bottom)
            insets
        }

        dialog.show()
        BitkiDialogs.styleWindow(this, dialog, Gravity.BOTTOM)
        dialog.window?.let { w ->
            w.clearFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
            )
            w.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
        }
        card.translationY = resources.displayMetrics.heightPixels / 3f
        card.animate()
            .translationY(0f)
            .setDuration(320L)
            .setInterpolator(DecelerateInterpolator(2.2f))
            .start()
        input.requestFocus()
        input.postDelayed({
            if (dialog.isShowing) {
                input.requestFocus()
                showKeyboard(input)
            }
        }, 200L)
    }

    private fun showKeyboard(v: View) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard(v: View) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.hideSoftInputFromWindow(v.windowToken, 0)
    }

    /* ---------------- Drawables ---------------- */

    /** A pill filled with a care color (white text on it), with a soft sheen. */
    private fun colorPill(@ColorInt color: Int): Drawable {
        val r = bitkiDpf(999f)
        val base = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(color, blend(color, Color.WHITE, 0.18f)),
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
        }
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x40FFFFFF, 0x00FFFFFF, 0x00FFFFFF),
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
            setStroke(bitkiDp(1), 0x33FFFFFF)
        }
        return LayerDrawable(arrayOf<Drawable>(base, sheen))
    }

    /** A soft tinted pill with a thin colored stroke (after the care was done today). */
    private fun tintPill(@ColorInt color: Int): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = bitkiDpf(999f)
        setColor(bitkiAlpha(color, 0.14f))
        setStroke(bitkiDp(1), bitkiAlpha(color, 0.45f))
    }

    @ColorInt
    private fun blend(@ColorInt a: Int, @ColorInt b: Int, t: Float): Int {
        val r = (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt()
        val g = (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt()
        val bl = (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
        return Color.rgb(r, g, bl)
    }
}
