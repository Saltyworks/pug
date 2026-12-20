/*
 *  Pug filters: picking a look and a face effect for a photo.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.filters

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.GradientDrawable
import android.media.ExifInterface
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import cx.ring.R
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.schedulers.Schedulers
import java.io.File
import java.io.FileOutputStream

/**
 * Shows a photo in [image] with the chosen look and face effect, and gives
 * the rows to pick them in [view]. [save] writes the result over the file.
 */
class PugPhotoFilters(private val context: Context, private val image: ImageView, private val file: File) {
    private val disposables = CompositeDisposable()
    private var preview: Bitmap? = null
    private var faces: List<PugFilters.Face> = emptyList()
    private var facesReady = false
    private var renderToken = 0
    var look = PugFilters.Look.NONE
        private set
    var effect = PugFilters.Effect.NONE
        private set
    val changed get() = look != PugFilters.Look.NONE || (effect != PugFilters.Effect.NONE && faces.isNotEmpty())

    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

    private var tabs: LinearLayout? = null
    private var looksRow: PugFilterStrip.Row<PugFilters.Look>? = null
    private var effectsRow: PugFilterStrip.Row<PugFilters.Effect>? = null

    val view: View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val pickers = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val tabRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(6))
        }
        tabs = tabRow
        addView(tabRow)
        addView(pickers)
        val looks = PugFilterStrip.row(context, PugFilters.Look.entries, { context.getString(it.label) }, { null },
            look, true) { setLook(it) }
        val effects = PugFilterStrip.row(context, PugFilters.Effect.entries, { context.getString(it.label) },
            { PugFilterStrip.effectPicture(it) }, effect, true) { setEffect(it) }
        looksRow = looks
        effectsRow = effects
        pickers.addView(looks.view)
        pickers.addView(effects.view)
        effects.view.visibility = View.GONE
        fun tab(text: Int, show: View, hide: View): TextView = TextView(context).apply {
            setText(text)
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            minHeight = dp(36)
            setPadding(dp(18), 0, dp(18), 0)
            setOnClickListener {
                show.visibility = View.VISIBLE
                hide.visibility = View.GONE
                selectTab(this)
            }
        }
        val first = tab(R.string.pug_filters_looks, looks.view, effects.view)
        tabRow.addView(first)
        tabRow.addView(tab(R.string.pug_filters_effects, effects.view, looks.view), LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        selectTab(first)
    }

    private fun selectTab(selected: TextView) {
        val row = tabs ?: return
        for (i in 0 until row.childCount) {
            val t = row.getChildAt(i) as TextView
            val on = t === selected
            t.background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(if (on) ContextCompat.getColor(context, R.color.accent) else 0x55000000)
            }
            t.setTextColor(if (on) ContextCompat.getColor(context, R.color.on_accent) else Color.WHITE)
        }
    }

    /** Loads the photo; call once. */
    fun start() {
        disposables.add(Single.fromCallable {
            val bmp = decode(file, 1280) ?: throw IllegalArgumentException("Unreadable image")
            val found = PugFaceFinder.find(bmp)
            val thumb = Bitmap.createScaledBitmap(bmp, 160, (160f * bmp.height / bmp.width).toInt().coerceAtLeast(1), true)
            val thumbs = PugFilters.Look.entries.associateWith { PugFilters.render(thumb, it, PugFilters.Effect.NONE, emptyList()) }
            thumb.recycle()
            Triple(bmp, found, thumbs)
        }.subscribeOn(Schedulers.computation())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ (bmp, found, thumbs) ->
                preview = bmp
                faces = found
                facesReady = true
                for ((l, b) in thumbs) looksRow?.setPicture(l, b)
                image.setImageBitmap(bmp)
                if (look != PugFilters.Look.NONE || effect != PugFilters.Effect.NONE) refresh()
            }) { e -> Log.w(TAG, "Unable to read photo", e) })
    }

    private fun setLook(l: PugFilters.Look) {
        look = l
        refresh()
    }

    private fun setEffect(e: PugFilters.Effect) {
        effect = e
        if (e != PugFilters.Effect.NONE && facesReady && faces.isEmpty())
            Toast.makeText(context, R.string.pug_filters_no_face, Toast.LENGTH_SHORT).show()
        refresh()
    }

    private fun refresh() {
        val src = preview ?: return
        val token = ++renderToken
        val l = look
        val e = effect
        val f = faces
        disposables.add(Single.fromCallable { PugFilters.render(src, l, e, f) }
            .subscribeOn(Schedulers.computation())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ out -> if (token == renderToken) image.setImageBitmap(out) else out.recycle() })
            { err -> Log.w(TAG, "Unable to draw the filter", err) })
    }

    /** Draws the chosen filter on the full photo, over [target]. Call off the main thread. */
    fun save(target: File = file): Boolean {
        if (!changed) return false
        val full = decode(file, 2560) ?: return false
        val scale = full.width.toFloat() / (preview?.width ?: full.width)
        val scaled = faces.map { PugFilters.Face(it.x * scale, it.y * scale, it.eyes * scale) }
        val out = PugFilters.render(full, look, effect, scaled)
        full.recycle()
        FileOutputStream(target).use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        out.recycle()
        return true
    }

    fun dispose() = disposables.dispose()

    companion object {
        private const val TAG = "PugPhotoFilters"

        /** Reads a photo upright, at most [maxSide] pixels on its longest side. */
        fun decode(file: File, maxSide: Int): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) sample *= 2
            var bmp = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            val longest = maxOf(bmp.width, bmp.height)
            if (longest > maxSide) {
                val s = maxSide.toFloat() / longest
                val resized = Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt().coerceAtLeast(1), (bmp.height * s).toInt().coerceAtLeast(1), true)
                if (resized !== bmp) bmp.recycle()
                bmp = resized
            }
            val degrees = when (runCatching {
                ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (degrees != 0f) {
                val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees) }, true)
                if (rotated !== bmp) bmp.recycle()
                bmp = rotated
            }
            return bmp
        }
    }
}
