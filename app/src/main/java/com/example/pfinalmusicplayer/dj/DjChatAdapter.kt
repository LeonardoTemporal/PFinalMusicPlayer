package com.example.pfinalmusicplayer.dj

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.pfinalmusicplayer.R
import com.example.pfinalmusicplayer.databinding.ItemDjMessageBinding
import com.google.android.material.chip.Chip

// Adaptador DiffUtil de chat agéntico con negritas Markdown, multi-insignias y chips contextuales
class DjChatAdapter(
    private val accentColor: Int,
    private val onSuggestionClick: (String) -> Unit,
    private val onRetryClick: (String) -> Unit
) : ListAdapter<MensajeChatUi, DjChatAdapter.Holder>(DIFF) {

    class Holder(val binding: ItemDjMessageBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemDjMessageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = getItem(position)
        val ctx = holder.itemView.context
        val density = ctx.resources.displayMetrics.density
        val b = holder.binding
        val esUltimo = position == itemCount - 1

        val lp = b.bubbleCard.layoutParams as LinearLayout.LayoutParams
        if (item.esUsuario) {
            b.tvMessageRole.text = ctx.getString(R.string.dj_role_user)
            b.tvMessageRole.setTextColor(ColorUtils.blendARGB(accentColor, 0xFFFFFFFF.toInt(), 0.35f))
            b.tvMessageBody.text = item.texto
            b.bubbleCard.background = crearFondoBurbujaUsuario(density)
            lp.gravity = Gravity.END
            lp.marginStart = (44 * density).toInt()
            lp.marginEnd = 0
        } else {
            b.tvMessageRole.text = ctx.getString(R.string.dj_role_assistant)
            b.tvMessageRole.setTextColor(if (item.esError) 0xFFF59E0B.toInt() else accentColor)
            b.tvMessageBody.text = renderizarNegritas(item.texto)
            if (item.esError) {
                b.bubbleCard.background = crearFondoError(density)
            } else {
                b.bubbleCard.setBackgroundResource(R.drawable.bg_dj_bubble_ai)
            }
            lp.gravity = Gravity.START
            lp.marginStart = 0
            lp.marginEnd = (24 * density).toInt()
        }
        b.bubbleCard.layoutParams = lp

        b.cgActionBadges.removeAllViews()
        if (item.etiquetasAcciones.isNotEmpty() && !item.esUsuario) {
            b.cgActionBadges.visibility = View.VISIBLE
            val badgeBg = ColorStateList.valueOf(ColorUtils.setAlphaComponent(accentColor, 0x24))
            val badgeStroke = ColorStateList.valueOf(ColorUtils.setAlphaComponent(accentColor, 0x88))
            item.etiquetasAcciones.forEach { etiqueta ->
                val chip = Chip(ctx).apply {
                    text = etiqueta
                    textSize = 11f
                    chipMinHeight = 28 * density
                    ensureAccessibleTouchTarget(0)
                    chipBackgroundColor = badgeBg
                    chipStrokeColor = badgeStroke
                    chipStrokeWidth = density
                    setTextColor(ctx.getColor(R.color.studio_text_primary))
                    isClickable = false
                    isFocusable = false
                }
                b.cgActionBadges.addView(chip)
            }
        } else {
            b.cgActionBadges.visibility = View.GONE
        }

        b.cgFollowUpSuggestions.removeAllViews()
        val mostrarChips = !item.esUsuario && esUltimo &&
            (item.sugerencias.isNotEmpty() || (item.esError && item.ordenOriginalReintento.isNotBlank()))
        if (mostrarChips) {
            b.cgFollowUpSuggestions.visibility = View.VISIBLE
            val fill = ColorStateList.valueOf(ctx.getColor(R.color.studio_surface_elevated))
            val stroke = ColorStateList.valueOf(ColorUtils.setAlphaComponent(accentColor, 0x99))
            if (item.esError && item.ordenOriginalReintento.isNotBlank()) {
                val retryChip = Chip(ctx).apply {
                    text = ctx.getString(R.string.dj_retry)
                    textSize = 12f
                    chipBackgroundColor = fill
                    chipStrokeColor = ColorStateList.valueOf(0xFFF59E0B.toInt())
                    chipStrokeWidth = density
                    setTextColor(0xFFFDE68A.toInt())
                    setOnClickListener { onRetryClick(item.ordenOriginalReintento) }
                }
                b.cgFollowUpSuggestions.addView(retryChip)
            }
            item.sugerencias.forEach { sug ->
                val sugChip = Chip(ctx).apply {
                    text = sug
                    textSize = 12f
                    chipBackgroundColor = fill
                    chipStrokeColor = stroke
                    chipStrokeWidth = density
                    setTextColor(ctx.getColor(R.color.studio_text_primary))
                    setOnClickListener { onSuggestionClick(sug) }
                }
                b.cgFollowUpSuggestions.addView(sugChip)
            }
        } else {
            b.cgFollowUpSuggestions.visibility = View.GONE
        }
    }

    private fun crearFondoBurbujaUsuario(density: Float): GradientDrawable = GradientDrawable().apply {
        val fill = ColorUtils.blendARGB(0xFF1F2744.toInt(), accentColor, 0.24f)
        setColor(fill)
        setStroke((1f * density).toInt().coerceAtLeast(1), ColorUtils.setAlphaComponent(accentColor, 0x88))
        val r = 18f * density
        val rs = 6f * density
        cornerRadii = floatArrayOf(r, r, rs, rs, r, r, r, r)
    }

    private fun crearFondoError(density: Float): GradientDrawable = GradientDrawable().apply {
        setColor(0xFF281D16.toInt())
        setStroke((1f * density).toInt().coerceAtLeast(1), 0x88F59E0B.toInt())
        val r = 16f * density
        cornerRadius = r
    }

    private fun renderizarNegritas(raw: String): CharSequence {
        if (!raw.contains("**")) return raw
        val sb = SpannableStringBuilder()
        var idx = 0
        while (idx < raw.length) {
            val open = raw.indexOf("**", idx)
            if (open == -1) {
                sb.append(raw.substring(idx))
                break
            }
            val close = raw.indexOf("**", open + 2)
            if (close == -1) {
                sb.append(raw.substring(idx))
                break
            }
            sb.append(raw.substring(idx, open))
            val startBold = sb.length
            sb.append(raw.substring(open + 2, close))
            sb.setSpan(StyleSpan(Typeface.BOLD), startBold, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            idx = close + 2
        }
        return sb
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<MensajeChatUi>() {
            override fun areItemsTheSame(oldItem: MensajeChatUi, newItem: MensajeChatUi): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: MensajeChatUi, newItem: MensajeChatUi): Boolean =
                oldItem == newItem
        }
    }
}
