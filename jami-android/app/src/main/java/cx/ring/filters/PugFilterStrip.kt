/*
 *  Pug filters: the rows of looks and face effects to pick from.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.filters

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import cx.ring.R

object PugFilterStrip {
    private fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    /** A sample picture for the look buttons when there is no photo: sky, sun and ground. */
    fun samplePicture(size: Int = 160): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val s = size.toFloat()
        c.drawRect(0f, 0f, s, s * 0.62f, Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, s * 0.62f, 0xFF4F8FD6.toInt(), 0xFFF2C27A.toInt(), Shader.TileMode.CLAMP)
        })
        c.drawCircle(s * 0.68f, s * 0.42f, s * 0.13f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFE6A0.toInt() })
        c.drawRect(0f, s * 0.6f, s, s, Paint().apply {
            shader = LinearGradient(0f, s * 0.6f, 0f, s, 0xFF5E9F4A.toInt(), 0xFF2F5A2A.toInt(), Shader.TileMode.CLAMP)
        })
        c.drawCircle(s * 0.3f, s * 0.72f, s * 0.16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE07B1F.toInt() })
        return b
    }

    /** The effect on a plain face shape, for its button. */
    fun effectPicture(effect: PugFilters.Effect, size: Int = 160): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(0xFF2E2B28.toInt())
        // Fit a 4.6 eye-distance square around the face, the point between the eyes a bit above the middle.
        val eyes = size / 4.6f
        val face = PugFilters.Face(size / 2f, size * 0.5f, eyes)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = 0xFF8C7A6B.toInt()
        c.drawOval(RectF(face.x - 1.15f * eyes, face.y - 1.6f * eyes, face.x + 1.15f * eyes, face.y + 2.0f * eyes), paint)
        if (effect != PugFilters.Effect.NONE) {
            paint.color = 0xFF2A2420.toInt()
            for (side in listOf(-1, 1)) c.drawCircle(face.x + side * 0.5f * eyes, face.y, 0.12f * eyes, paint)
            val art = PugStickers.draw(effect, 0.6f)
            c.drawBitmap(art, null, PugFilters.stickerRect(face), Paint(Paint.FILTER_BITMAP_FLAG))
            art.recycle()
        } else {
            paint.color = 0xFF2A2420.toInt()
            for (side in listOf(-1, 1)) c.drawCircle(face.x + side * 0.5f * eyes, face.y, 0.12f * eyes, paint)
        }
        return b
    }

    class Row<T>(val view: View, private val items: List<Pair<T, ViewGroup>>, private val ringColor: Int) {
        fun select(value: T) {
            for ((v, item) in items) {
                val ring = item.getChildAt(0)
                (ring.background as? GradientDrawable)?.setStroke(
                    (3 * item.resources.displayMetrics.density).toInt(), if (v == value) ringColor else Color.TRANSPARENT)
            }
        }
        fun setPicture(value: T, bitmap: Bitmap) {
            items.firstOrNull { it.first == value }?.let { ((it.second.getChildAt(0) as FrameLayout).getChildAt(0) as ImageView).setImageBitmap(bitmap) }
        }
    }

    /** A sideways scrolling row of round pictures with names under them. */
    fun <T> row(
        c: Context, values: List<T>, label: (T) -> String, picture: (T) -> Bitmap?, selected: T,
        lightText: Boolean, onPick: (T) -> Unit,
    ): Row<T> {
        val accent = ContextCompat.getColor(c, R.color.accent)
        val textColor = if (lightText) Color.WHITE else ContextCompat.getColor(c, R.color.text_primary)
        val box = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(c, 12), 0, dp(c, 12), 0) }
        val items = ArrayList<Pair<T, ViewGroup>>()
        lateinit var result: Row<T>
        for (v in values) {
            val item = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(c, 5), dp(c, 4), dp(c, 5), dp(c, 4))
            }
            val ring = FrameLayout(c).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.TRANSPARENT) }
                setPadding(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4))
            }
            val image = ImageView(c).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) { outline.setOval(0, 0, view.width, view.height) }
                }
                clipToOutline = true
                picture(v)?.let { setImageBitmap(it) }
                setBackgroundColor(0xFF2E2B28.toInt())
            }
            ring.addView(image, FrameLayout.LayoutParams(dp(c, 60), dp(c, 60)))
            item.addView(ring)
            item.addView(TextView(c).apply {
                text = label(v)
                textSize = 12f
                setTextColor(textColor)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                width = dp(c, 72)
            })
            item.contentDescription = label(v)
            item.setOnClickListener { result.select(v); onPick(v) }
            box.addView(item)
            items += v to item
        }
        val scroll = HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false
            addView(box)
        }
        result = Row(scroll, items, accent)
        result.select(selected)
        return result
    }

    /** The filters sheet in a video call. Changes show at once, for you and the people in the call. */
    fun showCallSheet(c: Context) {
        val sheet = BottomSheetDialog(c)
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(c, 12), 0, dp(c, 20))
        }
        fun heading(text: Int, top: Int) = TextView(c).apply {
            setText(text)
            textSize = if (top == 0) 18f else 14f
            setTextColor(ContextCompat.getColor(c, if (top == 0) R.color.text_primary else R.color.text_secondary))
            setPadding(dp(c, 24), dp(c, top + 6), dp(c, 24), dp(c, 8))
        }
        box.addView(heading(R.string.pug_filters_title, 0))
        box.addView(heading(R.string.pug_filters_looks, 4))
        val sample = samplePicture()
        val looks = row(c, PugFilters.Look.entries, { c.getString(it.label) },
            { PugFilters.render(sample, it, PugFilters.Effect.NONE, emptyList()) },
            PugFilters.callLook, false) { PugFilters.setCallLook(c, it) }
        box.addView(looks.view)
        box.addView(heading(R.string.pug_filters_effects, 12))
        val effects = row(c, PugFilters.Effect.entries, { c.getString(it.label) }, { effectPicture(it) },
            PugFilters.callEffect, false) { PugFilters.setCallEffect(c, it) }
        box.addView(effects.view)
        box.addView(TextView(c).apply {
            setText(R.string.pug_filters_call_hint)
            textSize = 13f
            setTextColor(ContextCompat.getColor(c, R.color.text_secondary))
            setPadding(dp(c, 24), dp(c, 14), dp(c, 24), 0)
        })
        sheet.setContentView(box)
        sheet.show()
    }
}
