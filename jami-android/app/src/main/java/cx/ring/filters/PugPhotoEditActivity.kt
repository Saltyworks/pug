/*
 *  Pug filters: the screen to add a filter to a photo before sending it.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.filters

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import cx.ring.R
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.schedulers.Schedulers
import java.io.File

/**
 * Opens with a photo (EXTRA_FILE, or a content Uri as data). Returns
 * RESULT_OK with EXTRA_FILE set to the photo to send: a new file when a
 * filter was added, or the same one when not.
 */
class PugPhotoEditActivity : AppCompatActivity() {
    private val disposables = CompositeDisposable()
    private var filters: PugPhotoFilters? = null
    private var source: File? = null
    private var copied = false
    private lateinit var busy: ProgressBar

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        root.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        top.addView(ImageButton(this).apply {
            setImageResource(R.drawable.baseline_close_24)
            setColorFilter(Color.WHITE)
            contentDescription = getString(android.R.string.cancel)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x55000000) }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setOnClickListener { finish() }
        })
        top.addView(TextView(this).apply {
            setText(R.string.pug_filters_title)
            setTextColor(Color.WHITE)
            textSize = 18f
            setPadding(dp(14), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(top, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, dp(12))
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xCC000000.toInt(), 0x00000000))
        }
        val send = TextView(this).apply {
            text = getString(intent.getIntExtra(EXTRA_ACTION_LABEL, R.string.pug_filters_send))
            setTextColor(ContextCompat.getColor(this@PugPhotoEditActivity, R.color.on_accent))
            textSize = 15f
            gravity = Gravity.CENTER
            minHeight = dp(44)
            setPadding(dp(26), 0, dp(26), 0)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(ContextCompat.getColor(this@PugPhotoEditActivity, R.color.accent))
            }
            setOnClickListener { done() }
        }
        root.addView(bottom, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        busy = ProgressBar(this).apply { visibility = View.VISIBLE }
        root.addView(busy, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            top.updatePadding(top = bars.top + dp(8))
            bottom.updatePadding(bottom = bars.bottom + dp(12))
            insets
        }
        setContentView(root)
        androidx.core.view.WindowInsetsControllerCompat(window, root).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        val path = intent.getStringExtra(EXTRA_FILE)
        val data = intent.data
        disposables.add(Single.fromCallable {
            if (path != null) File(path) else {
                // A picked photo: work on a private copy.
                val ext = android.webkit.MimeTypeMap.getSingleton()
                    .getExtensionFromMimeType(contentResolver.getType(data!!)) ?: "jpg"
                val f = File.createTempFile("pug_photo_", ".$ext", cacheDir)
                contentResolver.openInputStream(data!!).use { input -> f.outputStream().use { input!!.copyTo(it) } }
                copied = true
                f
            }
        }.subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ file ->
                busy.visibility = View.GONE
                source = file
                val f = PugPhotoFilters(this, image, file)
                filters = f
                bottom.addView(f.view)
                bottom.addView(LinearLayout(this).apply {
                    gravity = Gravity.END
                    setPadding(dp(16), dp(10), dp(16), 0)
                    addView(send)
                })
                f.start()
            }) { e ->
                Log.w(TAG, "Unable to open photo", e)
                Toast.makeText(this, R.string.story_media_error, Toast.LENGTH_LONG).show()
                finish()
            })
    }

    private fun done() {
        val f = filters ?: return
        val src = source ?: return
        busy.visibility = View.VISIBLE
        disposables.add(Single.fromCallable {
            if (!f.changed) src else {
                val out = File.createTempFile("pug_filtered_", ".jpg", cacheDir)
                if (f.save(out)) out else { out.delete(); src }
            }
        }.subscribeOn(Schedulers.computation())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ out ->
                if (out != src && copied) src.delete()
                copied = false
                setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_FILE, out.absolutePath))
                finish()
            }) { e ->
                busy.visibility = View.GONE
                Log.w(TAG, "Unable to save photo", e)
                Toast.makeText(this, R.string.story_media_error, Toast.LENGTH_LONG).show()
            })
    }

    override fun onDestroy() {
        super.onDestroy()
        disposables.dispose()
        filters?.dispose()
        if (copied && isFinishing) source?.delete()
    }

    companion object {
        private const val TAG = "PugPhotoEdit"
        const val EXTRA_FILE = "file"
        const val EXTRA_ACTION_LABEL = "action_label"

        fun forFile(context: Context, file: File) = Intent(context, PugPhotoEditActivity::class.java).putExtra(EXTRA_FILE, file.absolutePath)
        fun forUri(context: Context, uri: Uri) = Intent(context, PugPhotoEditActivity::class.java).setData(uri)
    }
}
