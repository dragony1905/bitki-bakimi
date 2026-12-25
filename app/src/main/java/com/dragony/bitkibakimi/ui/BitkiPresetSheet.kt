package com.dragony.bitkibakimi.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import com.dragony.bitkibakimi.R
import com.dragony.bitkibakimi.data.BitkiPreset
import com.dragony.bitkibakimi.data.BitkiPresets
import com.dragony.bitkibakimi.data.BitkiStore

/**
 * Glass bottom sheet listing the ready-made plants ([BitkiPresets.all]) with a search box and a
 * "No ready-made plant" row on top. [onPick] gets the chosen preset, or null for "None".
 * Closing the sheet any other way calls nothing.
 */
object BitkiPresetSheet {

    fun show(activity: Activity, selectedKey: String?, onPick: (BitkiPreset?) -> Unit): Dialog {
        val ctx: Context = activity
        val root = activity.layoutInflater.inflate(R.layout.bitki_preset_sheet, FrameLayout(activity), false)
        val card = root.findViewById<LinearLayout>(R.id.bitki_preset_card)
        card.background = BitkiDialogs.sheetBackground(ctx, 28f)

        val primary = ctx.bitkiColor(R.attr.bitki_textPrimary, Color.BLACK)
        val muted = ctx.bitkiColor(R.attr.bitki_textMuted, Color.GRAY)
        val accent = ctx.bitkiColor(R.attr.bitki_accent, Color.BLUE)

        root.findViewById<View>(R.id.bitki_preset_grabber).background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = ctx.bitkiDpf(3f)
            setColor(bitkiAlpha(primary, 0.18f))
        }
        val closeButton = root.findViewById<ImageView>(R.id.bitki_preset_close)
        closeButton.background = BitkiGlass.circle(ctx)
        closeButton.bitkiPressSpring(0.9f)
        BitkiDialogs.asButton(closeButton)

        val searchBox = root.findViewById<View>(R.id.bitki_preset_search_box)
        searchBox.background = BitkiGlass.pill(ctx)
        val search = root.findViewById<EditText>(R.id.bitki_preset_search)
        val clear = root.findViewById<ImageView>(R.id.bitki_preset_clear)
        clear.bitkiPressSpring(0.9f)
        BitkiDialogs.asButton(clear)

        val scroll = root.findViewById<NestedScrollView>(R.id.bitki_preset_scroll)
        val list = root.findViewById<LinearLayout>(R.id.bitki_preset_list)
        val empty = root.findViewById<TextView>(R.id.bitki_preset_empty)

        val selected = selectedKey?.takeIf { it.isNotBlank() && BitkiPresets.of(it) != null }

        // "None" row
        val none = root.findViewById<LinearLayout>(R.id.bitki_preset_none)
        root.findViewById<View>(R.id.bitki_preset_none_tile).background = BitkiGlass.iconTile(ctx, muted, 14f)
        root.findViewById<ImageView>(R.id.bitki_preset_none_icon).imageTintList = ColorStateList.valueOf(muted)
        root.findViewById<View>(R.id.bitki_preset_none_check).visibility =
            if (selected == null) View.VISIBLE else View.INVISIBLE
        none.background = if (selected == null) selectedBackground(ctx, accent) else null
        none.contentDescription = ctx.getString(R.string.bitki_preset_none).let {
            if (selected == null) ctx.getString(R.string.bitki_selected, it) else it
        }
        none.bitkiPressSpring(0.97f)
        BitkiDialogs.asButton(none)

        val dialog = BitkiDialogs.newDialog(activity, root)
        var closing = false
        fun close(after: (() -> Unit)?) {
            if (closing) return
            closing = true
            hideKeyboard(ctx, search)
            val dy = card.height.toFloat().coerceAtLeast(ctx.bitkiDpf(240f))
            card.animate()
                .translationY(dy)
                .alpha(0.6f)
                .setDuration(180L)
                .setInterpolator(DecelerateInterpolator())
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        card.animate().setListener(null)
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

        none.setOnClickListener { close { onPick(null) } }

        // One row per preset
        val rows = ArrayList<Row>()
        var selectedRow: View? = null
        for (p in BitkiPresets.all) {
            val row = activity.layoutInflater.inflate(R.layout.bitki_preset_item, list, false)
            val name = BitkiText.presetName(ctx, p)
            val care = ctx.getString(
                R.string.bitki_preset_care,
                BitkiText.every(ctx, p.waterDays),
                p.light.emoji,
                ctx.getString(p.light.label),
            )
            row.findViewById<TextView>(R.id.bitki_preset_item_emoji).apply {
                text = p.emoji
                background = BitkiGlass.iconTile(ctx, accent, 14f)
            }
            row.findViewById<TextView>(R.id.bitki_preset_item_name).text = name
            row.findViewById<TextView>(R.id.bitki_preset_item_latin).text = p.latin
            row.findViewById<TextView>(R.id.bitki_preset_item_care).text = care
            val isSelected = p.key == selected
            row.findViewById<View>(R.id.bitki_preset_item_check).visibility =
                if (isSelected) View.VISIBLE else View.INVISIBLE
            row.background = if (isSelected) selectedBackground(ctx, accent) else null
            val cd = "$name, ${p.latin}, $care"
            row.contentDescription = if (isSelected) ctx.getString(R.string.bitki_selected, cd) else cd
            row.bitkiPressSpring(0.97f)
            BitkiDialogs.asButton(row)
            row.setOnClickListener { close { onPick(p) } }
            list.addView(row)
            if (isSelected) selectedRow = row
            rows += Row(p, row, BitkiStore.fold(name + " " + p.latin + " " + p.key.replace('_', ' ')))
        }

        fun filter() {
            val words = BitkiStore.fold(search.text?.toString().orEmpty())
                .split(' ').map { it.trim() }.filter { it.isNotEmpty() }
            var shown = 0
            for (r in rows) {
                val match = words.all { r.hay.contains(it) }
                r.view.visibility = if (match) View.VISIBLE else View.GONE
                if (match) shown++
            }
            none.visibility = if (words.isEmpty()) View.VISIBLE else View.GONE
            empty.visibility = if (shown == 0 && words.isNotEmpty()) View.VISIBLE else View.GONE
            clear.visibility = if (search.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                filter()
                scroll.scrollTo(0, 0)
            }
        })
        search.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                hideKeyboard(ctx, v)
                true
            } else {
                false
            }
        }
        searchBox.setOnClickListener {
            search.requestFocus()
            showKeyboard(ctx, search)
        }
        clear.setOnClickListener {
            search.setText("")
            search.requestFocus()
        }
        filter()

        closeButton.setOnClickListener { close(null) }
        root.setOnClickListener { close(null) }

        dialog.show()
        BitkiDialogs.styleWindow(activity, dialog, Gravity.BOTTOM)
        dialog.window?.let { w ->
            // Full height so the list can grow, and resized above the keyboard while searching.
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            w.clearFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
            )
            w.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
        }

        card.translationY = activity.resources.displayMetrics.heightPixels / 2f
        card.animate()
            .translationY(0f)
            .setDuration(320L)
            .setInterpolator(DecelerateInterpolator(2.2f))
            .start()

        // Bring the chosen plant into view.
        val target = selectedRow
        if (target != null) {
            scroll.post {
                val y = list.top + target.top - ctx.bitkiDp(72)
                scroll.scrollTo(0, y.coerceAtLeast(0))
            }
        }
        return dialog
    }

    private class Row(val preset: BitkiPreset, val view: View, val hay: String)

    /** Soft accent wash behind the chosen row. */
    private fun selectedBackground(ctx: Context, accent: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = ctx.bitkiDpf(16f)
        setColor(bitkiAlpha(accent, 0.12f))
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
