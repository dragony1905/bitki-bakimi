package com.dragony.bitkibakimi.ui

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doAfterTextChanged
import com.dragony.bitkibakimi.R
import com.dragony.bitkibakimi.data.BitkiCareType
import com.dragony.bitkibakimi.data.BitkiLight
import com.dragony.bitkibakimi.data.BitkiPhotos
import com.dragony.bitkibakimi.data.BitkiPlant
import com.dragony.bitkibakimi.data.BitkiPreset
import com.dragony.bitkibakimi.data.BitkiPresets
import com.dragony.bitkibakimi.data.BitkiSchedule
import com.dragony.bitkibakimi.data.BitkiStore
import java.time.temporal.ChronoUnit

/**
 * Add or edit one plant: photo or emoji, ready-made plant, name / species / room, watering and
 * fertilizing intervals with when they were last done, light, reminder and notes.
 * The text boxes are XML EditTexts with ids (Android keeps their text across a rotation); the
 * rest of the form is kept in the saved state.
 */
class EditPlantActivity : BitkiBaseActivity() {

    companion object {
        const val EXTRA_ID = "plant_id"
        const val EXTRA_PRESET = "preset"

        fun intent(ctx: Context, id: String? = null, preset: String? = null): Intent =
            Intent(ctx, EditPlantActivity::class.java).apply {
                if (id != null) putExtra(EXTRA_ID, id)
                if (preset != null) putExtra(EXTRA_PRESET, preset)
            }

        private const val S_DRAFT_ID = "draft_id"
        private const val S_EMOJI = "emoji"
        private const val S_PRESET = "preset_key"
        private const val S_PHOTO = "photo"
        private const val S_WATER_ON = "water_on"
        private const val S_WATER_DAYS = "water_days"
        private const val S_FEED_ON = "feed_on"
        private const val S_FEED_DAYS = "feed_days"
        private const val S_LAST_WATER = "last_water"
        private const val S_LAST_FEED = "last_feed"
        private const val S_LIGHT = "light"
        private const val S_REMIND = "remind"
        private const val S_INITIAL = "initial"

        private const val PHOTO_PX = 600
        private const val NEVER = -1
        private const val DEFAULT_WATER = 7
        private const val DEFAULT_FEED = 30
        private const val NOON_MS = 12L * 60L * 60L * 1000L
        private const val AMBER = 0xFFF59E0B.toInt()

        private val EMOJIS = listOf("🪴", "🌿", "🌱", "🌵", "🌸", "🌺", "🌻", "🌷", "💐", "🍃", "🌳", "🌴")
        private val WATER_PRESETS = listOf(2, 3, 5, 7, 10, 14, 21, 30)
        private val FEED_PRESETS = listOf(14, 21, 30, 45, 60, 90)
        private val AGO_OPTIONS = listOf(0, 1, 2, 3, 7, NEVER)
        private val AGO_PRESETS = listOf(4, 5, 6, 10, 14, 21, 30)
    }

    /** The plant being edited, or null for a new one. */
    private var editing: BitkiPlant? = null
    /** The id a new plant will get (also names its photo file). */
    private var draftId = ""
    private val plantId: String get() = editing?.id ?: draftId

    private var emoji = EMOJIS[0]
    private var presetKey = ""
    /** The photo shown now ("" = none). A name other than the saved plant's is a new, unsaved file. */
    private var photo = ""
    private var photoBitmap: Bitmap? = null
    private var importing = false
    private var waterOn = true
    private var waterDays = DEFAULT_WATER
    private var feedOn = false
    private var feedDays = DEFAULT_FEED
    /** Days since the last watering / feeding, [NEVER] = never. */
    private var lastWaterDays = 0
    private var lastFeedDays = 0
    private var origLastWaterDays = NEVER
    private var origLastFeedDays = NEVER
    private var light = BitkiLight.MEDIUM
    private var remind = true
    private var initialState = ""
    private var saved = false

    private lateinit var root: FrameLayout
    private lateinit var scroll: NestedScrollView
    private lateinit var content: LinearLayout
    private lateinit var nameField: EditText
    private lateinit var speciesField: EditText
    private lateinit var roomField: EditText
    private lateinit var noteField: EditText
    private lateinit var nameError: TextView
    private lateinit var infoCard: View
    private lateinit var photoTile: FrameLayout
    private lateinit var photoEmoji: TextView
    private lateinit var photoImage: ImageView
    private lateinit var photoBusy: TextView
    private lateinit var emojiRow: LinearLayout
    private lateinit var presetEmoji: TextView
    private lateinit var presetValue: TextView
    private lateinit var roomChips: BitkiFlowLayout
    private lateinit var waterValue: TextView
    private lateinit var waterSwitch: BitkiSwitch
    private lateinit var lastWaterBox: View
    private lateinit var lastWaterFlow: BitkiFlowLayout
    private lateinit var feedValue: TextView
    private lateinit var feedSwitch: BitkiSwitch
    private lateinit var lastFeedBox: View
    private lateinit var lastFeedFlow: BitkiFlowLayout
    private lateinit var lightControl: BitkiSegmentedControl
    private lateinit var lightValue: TextView
    private lateinit var remindSwitch: BitkiSwitch

    private val roomChipViews = ArrayList<TextView>()
    private var dialog: Dialog? = null
    private var imeOpen = false

    private val photoPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) importPhoto(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.bitki_activity_edit)

        val id = intent.getStringExtra(EXTRA_ID)
        if (id != null) {
            editing = BitkiStore.get(this, id)
            if (editing == null) {
                // Deleted meanwhile: nothing to edit.
                finish()
                return
            }
        }
        val e = editing
        draftId = savedInstanceState?.getString(S_DRAFT_ID) ?: BitkiStore.newId()
        if (e != null) {
            origLastWaterDays = daysAgo(e.lastWatered)
            origLastFeedDays = daysAgo(e.lastFed)
        }

        bindViews()
        setUpInsets()
        setUpChrome(e)

        if (savedInstanceState == null) {
            if (e != null) {
                fill(e)
            } else {
                BitkiPresets.of(intent.getStringExtra(EXTRA_PRESET))?.let { applyPreset(it, silent = true) }
            }
        } else {
            restore(savedInstanceState)
        }
        if (photo.isNotEmpty() && !BitkiPhotos.exists(this, photo)) photo = ""

        setUpFields()
        buildEmojis()
        buildRoomChips()
        setUpCare()
        renderPreset()
        renderCare()
        loadPhoto()
        initialState = savedInstanceState?.getString(S_INITIAL) ?: state()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = attemptExit()
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(S_DRAFT_ID, draftId)
        outState.putString(S_EMOJI, emoji)
        outState.putString(S_PRESET, presetKey)
        outState.putString(S_PHOTO, photo)
        outState.putBoolean(S_WATER_ON, waterOn)
        outState.putInt(S_WATER_DAYS, waterDays)
        outState.putBoolean(S_FEED_ON, feedOn)
        outState.putInt(S_FEED_DAYS, feedDays)
        outState.putInt(S_LAST_WATER, lastWaterDays)
        outState.putInt(S_LAST_FEED, lastFeedDays)
        outState.putString(S_LIGHT, light.key)
        outState.putBoolean(S_REMIND, remind)
        outState.putString(S_INITIAL, initialState)
    }

    override fun onDestroy() {
        dialog?.dismiss()
        dialog = null
        // Leaving without saving: a photo picked here was never used, so remove its file.
        if (isFinishing && !saved && isNewPhoto(photo)) BitkiPhotos.delete(applicationContext, photo)
        super.onDestroy()
    }

    /* ---------------- Set-up ---------------- */

    private fun bindViews() {
        root = findViewById(R.id.bitki_edit_root)
        scroll = findViewById(R.id.bitki_edit_scroll)
        content = findViewById(R.id.bitki_edit_content)
        nameField = findViewById(R.id.bitki_edit_name)
        speciesField = findViewById(R.id.bitki_edit_species)
        roomField = findViewById(R.id.bitki_edit_room)
        noteField = findViewById(R.id.bitki_edit_note)
        nameError = findViewById(R.id.bitki_edit_name_error)
        infoCard = findViewById(R.id.bitki_edit_info_card)
        photoTile = findViewById(R.id.bitki_edit_photo)
        photoEmoji = findViewById(R.id.bitki_edit_photo_emoji)
        photoImage = findViewById(R.id.bitki_edit_photo_image)
        photoBusy = findViewById(R.id.bitki_edit_photo_busy)
        emojiRow = findViewById(R.id.bitki_edit_emojis)
        presetEmoji = findViewById(R.id.bitki_edit_preset_emoji)
        presetValue = findViewById(R.id.bitki_edit_preset_value)
        roomChips = findViewById(R.id.bitki_edit_room_chips)
        waterValue = findViewById(R.id.bitki_edit_water_value)
        waterSwitch = findViewById(R.id.bitki_edit_water_switch)
        lastWaterBox = findViewById(R.id.bitki_edit_last_water_box)
        lastWaterFlow = findViewById(R.id.bitki_edit_last_water)
        feedValue = findViewById(R.id.bitki_edit_feed_value)
        feedSwitch = findViewById(R.id.bitki_edit_feed_switch)
        lastFeedBox = findViewById(R.id.bitki_edit_last_feed_box)
        lastFeedFlow = findViewById(R.id.bitki_edit_last_feed)
        lightControl = findViewById(R.id.bitki_edit_light)
        lightValue = findViewById(R.id.bitki_edit_light_value)
        remindSwitch = findViewById(R.id.bitki_edit_remind)
    }

    private fun setUpInsets() {
        val side = bitkiDp(20)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val open = ime.bottom > bars.bottom
            // Edge-to-edge: adjustResize alone does not shrink anything, so end the scroll view
            // at the keyboard's top and let a focused box scroll above it.
            val lp = scroll.layoutParams as FrameLayout.LayoutParams
            val want = if (open) ime.bottom else 0
            if (lp.bottomMargin != want) {
                lp.bottomMargin = want
                scroll.layoutParams = lp
            }
            val bar = findViewById<View>(R.id.bitki_edit_topbar)
            bar.setPadding(bars.left + side, bars.top + bitkiDp(8), bars.right + side, bitkiDp(10))
            content.setPadding(
                bars.left + side,
                bars.top + bitkiDp(70),
                bars.right + side,
                if (open) bitkiDp(28) else bars.bottom + bitkiDp(40),
            )
            if (open && !imeOpen) scroll.post { revealFocused() }
            imeOpen = open
            insets
        }
    }

    private fun setUpChrome(e: BitkiPlant?) {
        // Fixed top bar: fades from the window color into the form below it.
        val base = bitkiColor(android.R.attr.colorBackground, Color.WHITE)
        findViewById<View>(R.id.bitki_edit_topbar).background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(bitkiAlpha(base, 0.94f), bitkiAlpha(base, 0.80f), bitkiAlpha(base, 0f)),
        )
        findViewById<TextView>(R.id.bitki_edit_heading)
            .setText(if (e == null) R.string.bitki_edit_new else R.string.bitki_edit_heading_edit)
        findViewById<ImageView>(R.id.bitki_edit_back).apply {
            background = BitkiGlass.circle(this@EditPlantActivity)
            bitkiPressSpring(0.9f)
            BitkiDialogs.asButton(this)
            setOnClickListener { attemptExit() }
        }
        findViewById<TextView>(R.id.bitki_edit_save).apply {
            background = BitkiGlass.accentPill(this@EditPlantActivity)
            bitkiPressSpring()
            BitkiDialogs.asButton(this)
            setOnClickListener { save() }
        }

        // Photo tile, clipped to its rounded corners.
        photoTile.background = BitkiGlass.card(this, 36f)
        photoTile.clipToOutline = true
        photoTile.bitkiPressSpring(0.96f)
        BitkiDialogs.asButton(photoTile)
        photoTile.setOnClickListener { if (!importing) photoActions() }
        photoBusy.background = BitkiGlass.pill(this)
        findViewById<ImageView>(R.id.bitki_edit_photo_badge).background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(accent(), bitkiColor(R.attr.bitki_accent2, accent())),
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(bitkiDp(2), bitkiColor(android.R.attr.colorBackground, Color.WHITE))
        }

        listOf(
            R.id.bitki_edit_preset, R.id.bitki_edit_info_card, R.id.bitki_edit_care_card, R.id.bitki_edit_note_card,
        ).forEach { findViewById<View>(it).background = BitkiGlass.card(this, 22f) }
        val hair = bitkiAlpha(bitkiColor(R.attr.bitki_textPrimary, Color.BLACK), 0.08f)
        listOf(R.id.bitki_edit_div1, R.id.bitki_edit_div2, R.id.bitki_edit_div3, R.id.bitki_edit_div4, R.id.bitki_edit_div5)
            .forEach { findViewById<View>(it).setBackgroundColor(hair) }

        // Icon tiles of the care rows
        tile(R.id.bitki_edit_water_icon, BitkiCareType.WATER.color)
        tile(R.id.bitki_edit_feed_icon, BitkiCareType.FEED.color)
        tile(R.id.bitki_edit_light_icon, AMBER)
        tile(R.id.bitki_edit_remind_icon, accent())
        presetEmoji.background = BitkiGlass.iconTile(this, accent(), 12f)

        findViewById<View>(R.id.bitki_edit_preset).apply {
            bitkiPressSpring(0.98f)
            BitkiDialogs.asButton(this)
            setOnClickListener { openPresets() }
        }

        if (e != null) {
            findViewById<View>(R.id.bitki_edit_delete).apply {
                visibility = View.VISIBLE
                background = BitkiGlass.pill(this@EditPlantActivity)
                bitkiPressSpring()
                BitkiDialogs.asButton(this)
                setOnClickListener { confirmDelete() }
            }
        }
    }

    private fun tile(viewId: Int, color: Int) {
        findViewById<ImageView>(viewId).apply {
            background = BitkiGlass.iconTile(this@EditPlantActivity, color, 11f)
            imageTintList = ColorStateList.valueOf(color)
        }
    }

    private fun accent(): Int = bitkiColor(R.attr.bitki_accent, Color.BLUE)

    /** First open of an existing plant: its values in the form. */
    private fun fill(p: BitkiPlant) {
        nameField.setText(p.name)
        speciesField.setText(p.species)
        roomField.setText(p.room)
        noteField.setText(p.note)
        emoji = p.emoji.ifBlank { EMOJIS[0] }
        presetKey = p.presetKey
        photo = p.photo
        waterOn = p.waterEvery > 0
        waterDays = if (p.waterEvery > 0) p.waterEvery else DEFAULT_WATER
        feedOn = p.feedEvery > 0
        feedDays = if (p.feedEvery > 0) p.feedEvery else DEFAULT_FEED
        lastWaterDays = origLastWaterDays
        lastFeedDays = origLastFeedDays
        light = p.light
        remind = p.remind
    }

    private fun restore(b: Bundle) {
        emoji = b.getString(S_EMOJI) ?: emoji
        presetKey = b.getString(S_PRESET) ?: ""
        photo = b.getString(S_PHOTO) ?: ""
        waterOn = b.getBoolean(S_WATER_ON, true)
        waterDays = b.getInt(S_WATER_DAYS, DEFAULT_WATER).coerceIn(1, 365)
        feedOn = b.getBoolean(S_FEED_ON, false)
        feedDays = b.getInt(S_FEED_DAYS, DEFAULT_FEED).coerceIn(1, 365)
        lastWaterDays = b.getInt(S_LAST_WATER, 0)
        lastFeedDays = b.getInt(S_LAST_FEED, 0)
        light = BitkiLight.of(b.getString(S_LIGHT))
        remind = b.getBoolean(S_REMIND, true)
    }

    private fun setUpFields() {
        nameField.doAfterTextChanged { nameError.visibility = View.GONE }
        roomField.doAfterTextChanged { refreshRoomChips() }
        roomField.setOnEditorActionListener { v, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) {
                hideKeyboard(v)
                true
            } else {
                false
            }
        }
        // A box that gets focus while the keyboard is already up: bring it into view.
        for (f in listOf(nameField, speciesField, roomField, noteField)) {
            f.setOnFocusChangeListener { _, has -> if (has && imeOpen) scroll.postDelayed({ revealFocused() }, 120L) }
        }
    }

    /* ---------------- Photo and emoji ---------------- */

    private fun buildEmojis() {
        emojiRow.removeAllViews()
        val list = if (emoji in EMOJIS) EMOJIS else listOf(emoji) + EMOJIS
        for (em in list) {
            val v = TextView(this).apply {
                text = em
                textSize = 24f
                gravity = android.view.Gravity.CENTER
                includeFontPadding = false
                isClickable = true
                isFocusable = true
                tag = em
                layoutParams = LinearLayout.LayoutParams(bitkiDp(50), bitkiDp(50)).apply { marginEnd = bitkiDp(8) }
            }
            v.bitkiPressSpring(0.88f)
            BitkiDialogs.asButton(v)
            v.setOnClickListener {
                emoji = em
                refreshEmojis()
                renderPhoto()
                renderPreset()
            }
            emojiRow.addView(v)
        }
        refreshEmojis()
    }

    private fun refreshEmojis() {
        for (i in 0 until emojiRow.childCount) {
            val v = emojiRow.getChildAt(i) as? TextView ?: continue
            val em = v.tag as? String ?: continue
            val on = em == emoji
            v.background = emojiBackground(on)
            val cd = getString(R.string.bitki_edit_emoji_cd, em)
            v.contentDescription = if (on) getString(R.string.bitki_selected, cd) else cd
        }
    }

    /** Glass circle; the chosen emoji gets an accent ring and a soft accent wash. */
    private fun emojiBackground(on: Boolean): Drawable {
        val base = BitkiGlass.circle(this)
        if (!on) return base
        val ring = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(bitkiAlpha(accent(), 0.14f))
            setStroke(bitkiDp(2), accent())
        }
        return LayerDrawable(arrayOf(base, ring))
    }

    private fun isNewPhoto(name: String): Boolean = name.isNotEmpty() && name != (editing?.photo ?: "")

    private fun photoActions() {
        if (dialog?.isShowing == true) return
        hideKeyboard(currentFocus ?: nameField)
        val items = ArrayList<BitkiAction>()
        items += BitkiAction(getString(R.string.bitki_edit_photo_choose), R.drawable.bitki_ic_image) { pickPhoto() }
        if (photo.isNotEmpty()) {
            items += BitkiAction(getString(R.string.bitki_edit_photo_remove), R.drawable.bitki_ic_trash, true) { removePhoto() }
        }
        dialog = BitkiDialogs.actions(this, getString(R.string.bitki_photo), items)
    }

    private fun pickPhoto() {
        try {
            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (ex: Exception) {
            BitkiDialogs.toast(this, getString(R.string.bitki_edit_photo_failed))
        }
    }

    private fun importPhoto(uri: Uri) {
        importing = true
        renderPhoto()
        val app = applicationContext
        val pid = plantId
        Thread {
            val name = BitkiPhotos.importFromUri(app, uri, pid)
            val bmp = if (name != null) BitkiPhotos.load(app, name, PHOTO_PX) else null
            runOnUiThread { onPhotoImported(name, bmp) }
        }.start()
    }

    private fun onPhotoImported(name: String?, bmp: Bitmap?) {
        if (isFinishing || isDestroyed) {
            // The screen went away meanwhile: nothing uses this file.
            if (name != null) BitkiPhotos.delete(applicationContext, name)
            return
        }
        importing = false
        if (name == null || bmp == null) {
            if (name != null) BitkiPhotos.delete(this, name)
            renderPhoto()
            BitkiDialogs.toast(this, getString(R.string.bitki_edit_photo_failed))
            return
        }
        // Replacing a photo picked earlier on this screen: that one was never saved.
        if (isNewPhoto(photo) && photo != name) BitkiPhotos.delete(this, photo)
        photo = name
        photoBitmap = bmp
        renderPhoto()
        photoImage.alpha = 0f
        photoImage.animate().alpha(1f).setDuration(260L).start()
    }

    private fun removePhoto() {
        if (importing) return
        // A new, unsaved file goes now; the saved plant's photo is removed by BitkiStore.save.
        if (isNewPhoto(photo)) BitkiPhotos.delete(this, photo)
        photo = ""
        photoBitmap = null
        renderPhoto()
    }

    private fun loadPhoto() {
        val name = photo
        photoBitmap = null
        renderPhoto()
        if (name.isEmpty()) return
        val app = applicationContext
        Thread {
            val bmp = BitkiPhotos.load(app, name, PHOTO_PX)
            runOnUiThread {
                if (isDestroyed || photo != name) return@runOnUiThread
                if (bmp == null) photo = ""
                photoBitmap = bmp
                renderPhoto()
            }
        }.start()
    }

    private fun renderPhoto() {
        val bmp = photoBitmap
        val shown = !importing && photo.isNotEmpty() && bmp != null
        photoImage.visibility = if (shown) View.VISIBLE else View.GONE
        photoImage.setImageBitmap(if (shown) bmp else null)
        photoEmoji.text = emoji
        photoEmoji.visibility = if (shown) View.INVISIBLE else View.VISIBLE
        photoEmoji.alpha = if (importing) 0.35f else 1f
        photoBusy.visibility = if (importing) View.VISIBLE else View.GONE
    }

    /* ---------------- Ready-made plant ---------------- */

    private fun openPresets() {
        if (dialog?.isShowing == true) return
        hideKeyboard(currentFocus ?: nameField)
        dialog = BitkiPresetSheet.show(this, presetKey) { p ->
            if (p == null) {
                presetKey = ""
                renderPreset()
            } else {
                applyPreset(p, silent = false)
            }
        }
    }

    /** Fills in the preset's care; name and species only when empty or still the previous preset's name. */
    private fun applyPreset(p: BitkiPreset, silent: Boolean) {
        val prevName = BitkiPresets.of(presetKey)?.let { BitkiText.presetName(this, it) }
        val newName = BitkiText.presetName(this, p)
        val species = speciesField.text.toString().trim()
        if (species.isEmpty() || species == prevName) speciesField.setText(newName)
        val name = nameField.text.toString().trim()
        if (name.isEmpty() || name == prevName) nameField.setText(newName)
        presetKey = p.key
        emoji = p.emoji
        waterOn = p.waterDays > 0
        if (p.waterDays > 0) waterDays = p.waterDays.coerceIn(1, 365)
        feedOn = p.feedDays > 0
        if (p.feedDays > 0) feedDays = p.feedDays.coerceIn(1, 365)
        if (feedOn && lastFeedDays == NEVER && (editing?.feedEvery ?: 0) == 0) lastFeedDays = 0
        light = p.light
        if (silent) return
        buildEmojis()
        renderPhoto()
        renderPreset()
        renderCare()
        BitkiDialogs.toast(this, getString(R.string.bitki_edit_preset_applied))
    }

    private fun renderPreset() {
        val p = BitkiPresets.of(presetKey)
        if (p == null) {
            presetEmoji.text = "✨"
            presetValue.setText(R.string.bitki_edit_preset_pick)
            presetValue.setTextColor(bitkiColor(R.attr.bitki_textMuted, Color.GRAY))
        } else {
            presetEmoji.text = p.emoji
            presetValue.text = BitkiText.presetName(this, p)
            presetValue.setTextColor(accent())
        }
        findViewById<View>(R.id.bitki_edit_preset).contentDescription =
            getString(R.string.bitki_edit_preset_row) + ", " + presetValue.text
    }

    /* ---------------- Room suggestions ---------------- */

    private fun buildRoomChips() {
        val defaults = listOf(
            R.string.bitki_edit_room_1, R.string.bitki_edit_room_2, R.string.bitki_edit_room_3,
            R.string.bitki_edit_room_4, R.string.bitki_edit_room_5, R.string.bitki_edit_room_6,
        ).map { getString(it) }
        val seen = HashSet<String>()
        val names = (BitkiStore.rooms(this) + defaults)
            .map { it.trim() }
            .filter { it.isNotEmpty() && seen.add(BitkiStore.fold(it)) }
            .take(12)
        roomChips.removeAllViews()
        roomChipViews.clear()
        for (n in names) {
            val chip = BitkiChips.make(this, n, 34)
            chip.textSize = 13f
            chip.setOnClickListener {
                roomField.setText(n)
                roomField.setSelection(roomField.text.length)
                refreshRoomChips()
            }
            roomChipViews += chip
            roomChips.addView(chip)
        }
        refreshRoomChips()
    }

    private fun refreshRoomChips() {
        val now = BitkiStore.fold(roomField.text.toString().trim())
        for (c in roomChipViews) {
            val on = now.isNotEmpty() && BitkiStore.fold(c.text.toString()) == now
            BitkiChips.style(c, on)
            val label = c.text.toString()
            c.contentDescription = if (on) getString(R.string.bitki_selected, label) else label
        }
    }

    /* ---------------- Care ---------------- */

    private fun setUpCare() {
        waterSwitch.setChecked(waterOn, false)
        waterSwitch.onCheckedChange = { on ->
            waterOn = on
            renderCare()
        }
        findViewById<View>(R.id.bitki_edit_water).apply {
            bitkiPressSpring(0.98f)
            BitkiDialogs.asButton(this)
            setOnClickListener { askInterval(true) }
        }

        feedSwitch.setChecked(feedOn, false)
        feedSwitch.onCheckedChange = { on ->
            feedOn = on
            if (on && lastFeedDays == NEVER && (editing?.feedEvery ?: 0) == 0) lastFeedDays = 0
            renderCare()
        }
        findViewById<View>(R.id.bitki_edit_feed).apply {
            bitkiPressSpring(0.98f)
            BitkiDialogs.asButton(this)
            setOnClickListener { askInterval(false) }
        }

        lightControl.setSegments(
            listOf(
                getString(R.string.bitki_edit_light_low),
                getString(R.string.bitki_edit_light_medium),
                getString(R.string.bitki_edit_light_bright),
                getString(R.string.bitki_edit_light_direct),
            )
        )
        lightControl.setSelectedIndex(light.ordinal, false)
        lightControl.setOnSegmentSelectedListener { i ->
            light = BitkiLight.values()[i.coerceIn(0, BitkiLight.values().size - 1)]
            renderLight()
        }

        remindSwitch.setChecked(remind, false)
        remindSwitch.onCheckedChange = { on -> remind = on }
        findViewById<View>(R.id.bitki_edit_remind_row).apply {
            bitkiPressSpring(0.98f)
            setOnClickListener { remindSwitch.performClick() }
        }
    }

    private fun askInterval(water: Boolean) {
        if (dialog?.isShowing == true) return
        hideKeyboard(currentFocus ?: nameField)
        dialog = BitkiDialogs.numberInput(
            this,
            getString(if (water) R.string.bitki_edit_water_title else R.string.bitki_edit_feed_title),
            if (water) waterDays else feedDays,
            1,
            365,
            if (water) WATER_PRESETS else FEED_PRESETS,
            getString(R.string.bitki_days_suffix),
        ) { v ->
            if (water) {
                waterDays = v
                waterOn = true
            } else {
                feedDays = v
                if (!feedOn && lastFeedDays == NEVER && (editing?.feedEvery ?: 0) == 0) lastFeedDays = 0
                feedOn = true
            }
            renderCare()
        }
    }

    /** Puts the care state on screen (switches, values, last-done chips, light). */
    private fun renderCare() {
        waterSwitch.setChecked(waterOn, true)
        feedSwitch.setChecked(feedOn, true)
        waterValue.text = BitkiText.every(this, if (waterOn) waterDays else 0)
        waterValue.setTextColor(if (waterOn) BitkiCareType.WATER.color else bitkiColor(R.attr.bitki_textMuted, Color.GRAY))
        feedValue.text = BitkiText.every(this, if (feedOn) feedDays else 0)
        feedValue.setTextColor(if (feedOn) BitkiCareType.FEED.color else bitkiColor(R.attr.bitki_textMuted, Color.GRAY))
        lastWaterBox.visibility = if (waterOn) View.VISIBLE else View.GONE
        lastFeedBox.visibility = if (feedOn) View.VISIBLE else View.GONE
        buildAgo(lastWaterFlow, true)
        buildAgo(lastFeedFlow, false)
        if (lightControl.selectedIndex != light.ordinal) lightControl.setSelectedIndex(light.ordinal, true)
        remindSwitch.setChecked(remind, false)
        renderLight()
    }

    private fun renderLight() {
        lightValue.text = light.emoji + " " + getString(light.label)
    }

    private fun agoLabel(n: Int): String = when (n) {
        NEVER -> getString(R.string.bitki_never)
        0 -> getString(R.string.bitki_edit_ago_today)
        1 -> getString(R.string.bitki_edit_ago_yesterday)
        7 -> getString(R.string.bitki_edit_ago_week)
        else -> resources.getQuantityString(R.plurals.bitki_days_ago, n, n)
    }

    /** "Today · Yesterday · 2 days ago · 3 days ago · 1 week ago · Never · Other…" for one care. */
    private fun buildAgo(flow: BitkiFlowLayout, water: Boolean) {
        flow.removeAllViews()
        val current = if (water) lastWaterDays else lastFeedDays
        for (n in AGO_OPTIONS) {
            val chip = agoChip(agoLabel(n), n == current)
            chip.setOnClickListener { setAgo(water, n) }
            flow.addView(chip)
        }
        val custom = current >= 0 && current !in AGO_OPTIONS
        val other = agoChip(if (custom) agoLabel(current) else getString(R.string.bitki_edit_ago_other), custom)
        other.setOnClickListener { askAgo(water) }
        flow.addView(other)
    }

    private fun agoChip(label: String, on: Boolean): TextView {
        val chip = BitkiChips.make(this, label, 34)
        chip.textSize = 13f
        chip.minWidth = bitkiDp(40)
        chip.setPadding(bitkiDp(13), 0, bitkiDp(13), 0)
        BitkiChips.style(chip, on)
        chip.contentDescription = if (on) getString(R.string.bitki_selected, label) else label
        return chip
    }

    private fun setAgo(water: Boolean, n: Int) {
        if (water) lastWaterDays = n else lastFeedDays = n
        buildAgo(if (water) lastWaterFlow else lastFeedFlow, water)
    }

    private fun askAgo(water: Boolean) {
        if (dialog?.isShowing == true) return
        hideKeyboard(currentFocus ?: nameField)
        val current = if (water) lastWaterDays else lastFeedDays
        dialog = BitkiDialogs.numberInput(
            this,
            getString(R.string.bitki_edit_ago_title),
            if (current >= 0) current else 0,
            0,
            365,
            AGO_PRESETS,
            getString(R.string.bitki_days_suffix),
        ) { v -> setAgo(water, v) }
    }

    /** Whole days since [millis], [NEVER] for 0. */
    private fun daysAgo(millis: Long): Int {
        if (millis <= 0L) return NEVER
        val d = ChronoUnit.DAYS.between(BitkiSchedule.dayOf(millis), BitkiSchedule.today()).toInt()
        return d.coerceAtLeast(0)
    }

    /** The stored time for "n days ago": unchanged from the plant when the choice is the same, else noon of that day. */
    private fun millisFor(days: Int, origDays: Int, origMillis: Long): Long {
        if (editing != null && days == origDays) return origMillis
        if (days < 0) return 0L
        val noon = BitkiSchedule.startOfDay(BitkiSchedule.today().minusDays(days.toLong())) + NOON_MS
        return minOf(noon, System.currentTimeMillis())
    }

    /* ---------------- Save / leave / delete ---------------- */

    private fun cleanName(): String = nameField.text.toString().replace(Regex("\\s+"), " ").trim()

    /** What the form says now, as a plant (the name may be empty). Edits keep everything else (history...). */
    private fun build(): BitkiPlant {
        val e = editing
        val base = e ?: BitkiPlant(id = draftId, name = "")
        return base.copy(
            name = cleanName().take(80),
            species = speciesField.text.toString().replace(Regex("\\s+"), " ").trim().take(80),
            presetKey = presetKey,
            room = roomField.text.toString().replace(Regex("\\s+"), " ").trim().take(40),
            photo = photo,
            emoji = emoji,
            waterEvery = if (waterOn) waterDays else 0,
            feedEvery = if (feedOn) feedDays else 0,
            lastWatered = millisFor(lastWaterDays, origLastWaterDays, e?.lastWatered ?: 0L),
            lastFed = millisFor(lastFeedDays, origLastFeedDays, e?.lastFed ?: 0L),
            light = light,
            remind = remind,
            note = noteField.text.toString().trim().take(2000),
        )
    }

    /** A fingerprint of the form, to tell whether anything changed since the screen opened. */
    private fun state(): String = listOf(
        cleanName(),
        speciesField.text.toString().trim(),
        roomField.text.toString().trim(),
        noteField.text.toString().trim(),
        emoji,
        presetKey,
        photo,
        waterOn.toString(),
        if (waterOn) waterDays.toString() else "-",
        if (waterOn) lastWaterDays.toString() else "-",
        feedOn.toString(),
        if (feedOn) feedDays.toString() else "-",
        if (feedOn) lastFeedDays.toString() else "-",
        light.key,
        remind.toString(),
    ).joinToString("\u0001")

    private fun hasChanges(): Boolean = importing || state() != initialState

    private fun save() {
        if (importing) return
        val p = build()
        if (p.name.isEmpty()) {
            nameError.visibility = View.VISIBLE
            scroll.smoothScrollTo(0, maxOf(0, infoCard.top - bitkiDp(80)))
            infoCard.animate().cancel()
            infoCard.animate().translationX(bitkiDpf(9f)).setDuration(60L).withEndAction {
                infoCard.animate().translationX(0f).setDuration(260L).setInterpolator(OvershootInterpolator(4f)).start()
            }.start()
            BitkiDialogs.toast(this, getString(R.string.bitki_edit_err_name))
            focusAndType(nameField)
            return
        }
        BitkiStore.save(this, p)
        saved = true
        hideKeyboard(currentFocus ?: nameField)
        setResult(Activity.RESULT_OK)
        finish()
    }

    private fun attemptExit() {
        if (dialog?.isShowing == true) return
        if (!hasChanges()) {
            finish()
            return
        }
        hideKeyboard(currentFocus ?: nameField)
        dialog = BitkiDialogs.confirm(
            this,
            getString(R.string.bitki_edit_discard_title),
            getString(R.string.bitki_edit_discard_message),
            getString(R.string.bitki_edit_discard_confirm),
            true,
        ) { finish() }
    }

    private fun confirmDelete() {
        val e = editing ?: return
        if (dialog?.isShowing == true) return
        hideKeyboard(currentFocus ?: nameField)
        dialog = BitkiDialogs.confirm(
            this,
            getString(R.string.bitki_edit_delete_title),
            getString(R.string.bitki_edit_delete_message, e.name),
            getString(R.string.bitki_delete),
            true,
        ) {
            BitkiStore.delete(this, e.id)
            finish()
        }
    }

    /* ---------------- Keyboard ---------------- */

    private fun focusAndType(field: EditText) {
        field.requestFocus()
        field.setSelection(field.text.length)
        getSystemService(InputMethodManager::class.java)?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard(v: View) {
        v.clearFocus()
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
    }

    /**
     * Scrolls so the focused box shows above the keyboard: the whole box when it fits,
     * otherwise the line with the cursor (plus a little room under it).
     */
    private fun revealFocused() {
        val f = currentFocus as? EditText ?: return
        val pad = bitkiDp(16)
        val r = Rect()
        val layout = f.layout
        if (layout == null || f.height + bitkiDp(72) <= scroll.height) {
            r.set(0, -pad, f.width, f.height + pad)
        } else {
            val line = layout.getLineForOffset(maxOf(0, f.selectionEnd))
            val top = layout.getLineTop(line) + f.totalPaddingTop - f.scrollY
            val bottom = layout.getLineBottom(line) + f.totalPaddingTop - f.scrollY
            r.set(0, top - pad, f.width, bottom + bitkiDp(56))
        }
        f.requestRectangleOnScreen(r, false)
    }
}
