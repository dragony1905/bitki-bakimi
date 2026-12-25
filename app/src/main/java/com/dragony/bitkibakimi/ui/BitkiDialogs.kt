package com.dragony.bitkibakimi.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.dragony.bitkibakimi.R
import java.lang.ref.WeakReference

/** One row of [BitkiDialogs.actions]. */
data class BitkiAction(
    val label: String,
    @DrawableRes val icon: Int,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * Liquid Glass dialogs shared by every screen: confirm, number entry, bottom action sheet and a
 * glass "snackbar". No default AlertDialog / BottomSheetDialog / Toast look.
 */
object BitkiDialogs {

    /** iOS system red, for destructive actions. */
    @ColorInt
    val RED: Int = 0xFFFF3B30.toInt()

    /**
     * An activity with a fixed bar at the bottom (e.g. "Start cooking") can implement this so
     * the glass toast floats above that bar instead of covering it. Pixels above the nav bar.
     */
    interface ToastHost {
        val bitkiToastBottomOffset: Int
    }

    private const val TOAST_MS = 3500L
    private var toastRef: WeakReference<View>? = null

    /* ====================================================================================== */
    /* Confirm                                                                                */
    /* ====================================================================================== */

    /** Centered glass card: title, message, Cancel + confirm pill (red when destructive). */
    fun confirm(
        activity: Activity,
        title: String,
        message: String,
        confirmText: String,
        destructive: Boolean = true,
        onConfirm: () -> Unit,
    ): Dialog {
        val root = activity.layoutInflater.inflate(R.layout.bitki_dlg_confirm, FrameLayout(activity), false)
        val card = root.findViewById<View>(R.id.bitki_dlg_card)
        card.background = sheetBackground(activity, 28f)

        val accent = activity.bitkiColor(R.attr.bitki_accent, Color.BLUE)
        val tone = if (destructive) RED else accent
        root.findViewById<View>(R.id.bitki_dlg_icon_tile).background = BitkiGlass.iconTile(activity, tone, 26f)
        root.findViewById<ImageView>(R.id.bitki_dlg_icon).apply {
            setImageResource(if (destructive) R.drawable.bitki_ic_trash else R.drawable.bitki_ic_info)
            imageTintList = ColorStateList.valueOf(tone)
        }
        root.findViewById<TextView>(R.id.bitki_dlg_title).text = title
        root.findViewById<TextView>(R.id.bitki_dlg_message).apply {
            text = message
            visibility = if (message.isBlank()) View.GONE else View.VISIBLE
        }

        val cancel = root.findViewById<TextView>(R.id.bitki_dlg_cancel)
        cancel.background = BitkiGlass.pill(activity)
        val ok = root.findViewById<TextView>(R.id.bitki_dlg_confirm)
        ok.text = confirmText
        ok.background = if (destructive) redPill(activity) else BitkiGlass.accentPill(activity)
        listOf(cancel, ok).forEach {
            asButton(it)
            it.bitkiPressSpring(0.95f)
        }

        val dialog = newDialog(activity, root)
        root.setOnClickListener { dialog.dismiss() }
        cancel.setOnClickListener { dialog.dismiss() }
        ok.setOnClickListener {
            dialog.dismiss()
            onConfirm()
        }
        dialog.show()
        styleWindow(activity, dialog, Gravity.CENTER)
        popIn(card)
        return dialog
    }

    /* ====================================================================================== */
    /* Number input                                                                           */
    /* ====================================================================================== */

    /** Glass sheet: big number EditText (direct typing, number keyboard opens) + a row of preset pills + OK. Clamped to min..max. */
    fun numberInput(
        activity: Activity,
        title: String,
        initial: Int,
        min: Int,
        max: Int,
        presets: List<Int>,
        suffix: String = "",
        onDone: (Int) -> Unit,
    ): Dialog {
        val lo = minOf(min, max)
        val hi = maxOf(min, max)
        val root = activity.layoutInflater.inflate(R.layout.bitki_dlg_number, FrameLayout(activity), false)
        val card = root.findViewById<View>(R.id.bitki_dlg_card)
        card.background = sheetBackground(activity, 28f)
        root.findViewById<TextView>(R.id.bitki_dlg_title).text = title

        val box = root.findViewById<View>(R.id.bitki_dlg_number_box)
        box.background = BitkiGlass.pill(activity)
        val input = root.findViewById<EditText>(R.id.bitki_dlg_number_input)
        input.typeface = activity.bitkiFont(R.font.inter_bold)
        val digits = maxOf(hi.toString().length, lo.toString().length).coerceAtLeast(1)
        input.filters = arrayOf<InputFilter>(InputFilter.LengthFilter(digits))
        input.setText(initial.coerceIn(lo, hi).toString())
        input.hint = lo.toString()

        val suffixView = root.findViewById<TextView>(R.id.bitki_dlg_suffix)
        if (suffix.isNotBlank()) {
            suffixView.text = suffix
            suffixView.visibility = View.VISIBLE
        }
        root.findViewById<TextView>(R.id.bitki_dlg_range).text =
            activity.getString(R.string.bitki_dlg_range, lo, hi)

        // Preset pills
        val presetsBox = root.findViewById<BitkiFlowLayout>(R.id.bitki_dlg_presets)
        val chips = ArrayList<Pair<Int, TextView>>()
        val shown = presets.filter { it in lo..hi }.distinct()
        presetsBox.visibility = if (shown.isEmpty()) View.GONE else View.VISIBLE

        val ok = root.findViewById<TextView>(R.id.bitki_dlg_ok)
        ok.background = BitkiGlass.accentPill(activity)
        val cancel = root.findViewById<TextView>(R.id.bitki_dlg_cancel)
        cancel.background = BitkiGlass.pill(activity)
        listOf(cancel, ok).forEach {
            asButton(it)
            it.bitkiPressSpring(0.95f)
        }

        fun typed(): Int? = input.text?.toString()?.trim().orEmpty().toIntOrNull()

        fun refresh() {
            val v = typed()
            chips.forEach { (value, chip) ->
                val on = v != null && v == value
                BitkiChips.style(chip, on)
                val label = chip.text.toString()
                chip.contentDescription = if (on) activity.getString(R.string.bitki_selected, label) else label
            }
            val enabled = v != null
            ok.isEnabled = enabled
            ok.alpha = if (enabled) 1f else 0.45f
        }

        shown.forEach { value ->
            val chip = BitkiChips.make(activity, value.toString(), 40)
            chip.minWidth = activity.bitkiDp(52)
            chip.setOnClickListener {
                input.setText(value.toString())
                input.setSelection(input.text?.length ?: 0)
                refresh()
            }
            chips += value to chip
            presetsBox.addView(chip)
        }

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = refresh()
        })
        refresh()

        val dialog = newDialog(activity, root)
        // Let the box take focus and bring up the number keyboard by itself.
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

        fun submit() {
            val v = typed() ?: return
            hideKeyboard(activity, input)
            dialog.dismiss()
            onDone(v.coerceIn(lo, hi))
        }

        ok.setOnClickListener { submit() }
        cancel.setOnClickListener {
            hideKeyboard(activity, input)
            dialog.dismiss()
        }
        root.setOnClickListener {
            hideKeyboard(activity, input)
            dialog.dismiss()
        }
        box.setOnClickListener {
            input.requestFocus()
            showKeyboard(activity, input)
        }
        input.setOnEditorActionListener { _, actionId, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER &&
                event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_DONE || enter) {
                submit()
                true
            } else {
                false
            }
        }

        dialog.show()
        styleWindow(activity, dialog, Gravity.CENTER)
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
        input.requestFocus()
        input.selectAll()
        input.postDelayed({
            if (dialog.isShowing) {
                input.requestFocus()
                showKeyboard(activity, input)
            }
        }, 180L)
        popIn(card)
        return dialog
    }

    /* ====================================================================================== */
    /* Action sheet                                                                           */
    /* ====================================================================================== */

    /** Bottom glass action sheet: optional title, one row per action (icon + label), Cancel. */
    fun actions(activity: Activity, title: String?, items: List<BitkiAction>): Dialog {
        val root = activity.layoutInflater.inflate(R.layout.bitki_dlg_actions, FrameLayout(activity), false)
        val sheet = root.findViewById<View>(R.id.bitki_dlg_sheet)
        val card = root.findViewById<LinearLayout>(R.id.bitki_dlg_card)
        card.background = sheetBackground(activity, 26f)
        val titleView = root.findViewById<TextView>(R.id.bitki_dlg_title)
        if (!title.isNullOrBlank()) {
            titleView.text = title
            titleView.visibility = View.VISIBLE
        }
        val list = root.findViewById<LinearLayout>(R.id.bitki_dlg_actions_list)
        val cancel = root.findViewById<TextView>(R.id.bitki_dlg_cancel)
        cancel.background = sheetBackground(activity, 999f)
        asButton(cancel)
        cancel.bitkiPressSpring(0.97f)

        val dialog = newDialog(activity, root)
        var closing = false
        fun close(after: (() -> Unit)?) {
            if (closing) return
            closing = true
            val dy = sheet.height.toFloat().coerceAtLeast(activity.bitkiDpf(240f))
            sheet.animate()
                .translationY(dy)
                .alpha(0.6f)
                .setDuration(180L)
                .setInterpolator(DecelerateInterpolator())
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        sheet.animate().setListener(null)
                        if (dialog.isShowing) {
                            try {
                                dialog.dismiss()
                            } catch (e: Exception) {
                                // window already gone
                            }
                        }
                        after?.invoke()
                    }
                })
                .start()
        }

        val primary = activity.bitkiColor(R.attr.bitki_textPrimary, Color.BLACK)
        val accent = activity.bitkiColor(R.attr.bitki_accent, Color.BLUE)
        val hair = bitkiAlpha(primary, 0.08f)
        items.forEachIndexed { index, item ->
            if (index > 0 || titleView.visibility == View.VISIBLE) {
                list.addView(View(activity).apply {
                    setBackgroundColor(hair)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, activity.bitkiDp(1)).apply {
                        marginStart = activity.bitkiDp(if (index == 0) 0 else 68)
                    }
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
            }
            val tone = if (item.destructive) RED else accent
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = activity.bitkiDp(58)
                setPadding(activity.bitkiDp(16), activity.bitkiDp(8), activity.bitkiDp(16), activity.bitkiDp(8))
                isClickable = true
                isFocusable = true
                contentDescription = item.label
            }
            val tile = FrameLayout(activity).apply {
                background = BitkiGlass.iconTile(activity, tone, 11f)
                layoutParams = LinearLayout.LayoutParams(activity.bitkiDp(36), activity.bitkiDp(36))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            tile.addView(ImageView(activity).apply {
                setImageResource(item.icon)
                imageTintList = ColorStateList.valueOf(tone)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = FrameLayout.LayoutParams(activity.bitkiDp(20), activity.bitkiDp(20), Gravity.CENTER)
            })
            row.addView(tile)
            row.addView(TextView(activity).apply {
                text = item.label
                textSize = 16f
                typeface = activity.bitkiFont(R.font.inter_medium)
                includeFontPadding = false
                setTextColor(if (item.destructive) RED else primary)
                maxLines = 2
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = activity.bitkiDp(16)
                }
            })
            asButton(row)
            row.bitkiPressSpring(0.97f)
            row.setOnClickListener { close { item.onClick() } }
            list.addView(row)
        }

        cancel.setOnClickListener { close(null) }
        root.setOnClickListener { close(null) }

        // Keep the sheet above the navigation bar (when the dialog window reaches under it).
        val basePad = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, basePad + bars.bottom)
            insets
        }

        dialog.show()
        styleWindow(activity, dialog, Gravity.BOTTOM)
        sheet.translationY = activity.resources.displayMetrics.heightPixels / 2f
        sheet.animate()
            .translationY(0f)
            .setDuration(320L)
            .setInterpolator(DecelerateInterpolator(2.2f))
            .start()
        return dialog
    }

    /* ====================================================================================== */
    /* Toast                                                                                  */
    /* ====================================================================================== */

    /** Glass "snackbar" floating above the bottom inset for ~3.5 s, with an optional action ("Undo"). */
    fun toast(activity: Activity, message: String, actionText: String? = null, onAction: (() -> Unit)? = null) {
        if (activity.isFinishing || activity.isDestroyed) return
        val host = activity.findViewById<View>(android.R.id.content) as? FrameLayout ?: return

        // Only one at a time.
        toastRef?.get()?.let { old -> (old.parent as? ViewGroup)?.removeView(old) }
        toastRef = null

        val ctx: Context = activity
        val primary = ctx.bitkiColor(R.attr.bitki_textPrimary, Color.BLACK)
        val accent = ctx.bitkiColor(R.attr.bitki_accent, Color.BLUE)
        val hasAction = !actionText.isNullOrBlank() && onAction != null

        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.bitkiDp(52)
            background = sheetBackground(ctx, 22f)
            elevation = ctx.bitkiDpf(10f)
            setPadding(ctx.bitkiDp(18), ctx.bitkiDp(10), ctx.bitkiDp(if (hasAction) 6 else 18), ctx.bitkiDp(10))
            isClickable = true
        }
        val text = TextView(ctx).apply {
            this.text = message
            textSize = 14.5f
            typeface = ctx.bitkiFont(R.font.inter_medium)
            includeFontPadding = false
            setLineSpacing(ctx.bitkiDpf(2f), 1f)
            setTextColor(primary)
            maxLines = 4
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        ViewCompat.setAccessibilityLiveRegion(text, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
        bar.addView(text)

        var gone = false
        fun hide() {
            if (gone) return
            gone = true
            if (bar.parent == null) return
            bar.animate()
                .alpha(0f)
                .translationY(ctx.bitkiDpf(16f))
                .setDuration(200L)
                .setInterpolator(DecelerateInterpolator())
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        bar.animate().setListener(null)
                        (bar.parent as? ViewGroup)?.removeView(bar)
                        if (toastRef?.get() === bar) toastRef = null
                    }
                })
                .start()
        }

        if (hasAction) {
            val action = TextView(ctx).apply {
                this.text = actionText
                textSize = 15f
                typeface = ctx.bitkiFont(R.font.inter_semibold)
                includeFontPadding = false
                gravity = Gravity.CENTER
                setTextColor(accent)
                maxLines = 1
                isClickable = true
                isFocusable = true
                setPadding(ctx.bitkiDp(14), 0, ctx.bitkiDp(14), 0)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ctx.bitkiDp(40)).apply {
                    marginStart = ctx.bitkiDp(6)
                }
            }
            asButton(action)
            action.bitkiPressSpring(0.93f)
            action.setOnClickListener {
                if (!gone) {
                    onAction?.invoke()
                    hide()
                }
            }
            bar.addView(action)
        }

        val insets = ViewCompat.getRootWindowInsets(host)
        val sys = insets?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val ime = insets?.getInsets(WindowInsetsCompat.Type.ime())
        val bottomInset = maxOf(sys?.bottom ?: 0, ime?.bottom ?: 0)
        val extra = (activity as? ToastHost)?.bitkiToastBottomOffset ?: 0
        val side = ctx.bitkiDp(16)
        val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            leftMargin = side + (sys?.left ?: 0)
            rightMargin = side + (sys?.right ?: 0)
            bottomMargin = bottomInset + extra + ctx.bitkiDp(14)
        }
        bar.alpha = 0f
        bar.translationY = ctx.bitkiDpf(24f)
        host.addView(bar, lp)
        toastRef = WeakReference(bar)
        bar.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(280L)
            .setInterpolator(DecelerateInterpolator(2f))
            .start()
        bar.postDelayed({ hide() }, if (hasAction) TOAST_MS + 1000L else TOAST_MS)
    }

    /* ====================================================================================== */
    /* Shared helpers (also used by BitkiShoppingSheet)                                       */
    /* ====================================================================================== */

    /** Opaque base + glass card on top, so a dialog reads well over the dim. */
    internal fun sheetBackground(ctx: Context, radiusDp: Float): Drawable {
        val solid = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = ctx.bitkiDpf(radiusDp)
            setColor(ctx.bitkiColor(android.R.attr.colorBackground, Color.WHITE))
        }
        return LayerDrawable(arrayOf(solid, BitkiGlass.card(ctx, radiusDp)))
    }

    internal fun redPill(ctx: Context): Drawable {
        val r = ctx.bitkiDpf(999f)
        val base = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
            setColor(RED)
        }
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x33FFFFFF, 0x00FFFFFF, 0x00FFFFFF),
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
        }
        return LayerDrawable(arrayOf(base, sheen))
    }

    /** Reads the view as a button to TalkBack. */
    internal fun asButton(v: View) {
        ViewCompat.setAccessibilityDelegate(v, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Button::class.java.name
            }
        })
    }

    internal fun newDialog(activity: Activity, root: View): Dialog {
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(root)
        dialog.setCanceledOnTouchOutside(true)
        return dialog
    }

    /** Transparent, dimmed, full-width window. Call after show(). */
    internal fun styleWindow(activity: Activity, dialog: Dialog, gravity: Int) {
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setGravity(gravity)
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(if (activity.bitkiIsNight()) 0.55f else 0.32f)
        }
    }

    internal fun popIn(card: View) {
        card.alpha = 0f
        card.scaleX = 0.9f
        card.scaleY = 0.9f
        card.animate()
            .alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(320L)
            .setInterpolator(OvershootInterpolator(1.3f))
            .start()
    }

    private fun showKeyboard(ctx: Context, v: View) {
        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard(ctx: Context, v: View) {
        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.hideSoftInputFromWindow(v.windowToken, 0)
    }
}
