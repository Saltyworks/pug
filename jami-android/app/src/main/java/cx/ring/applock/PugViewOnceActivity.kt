/*
 *  Pug view-once viewer.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.applock

import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaPlayer
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import cx.ring.R
import cx.ring.utils.PugViewOnce
import java.io.File

/** Shows a view-once photo or plays a view-once voice note, with screenshots blocked. */
class PugViewOnceActivity : AppCompatActivity() {
    private var player: MediaPlayer? = null
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val path = intent.getStringExtra(EXTRA_PATH)
        val file = path?.let { File(it) }
        if (file == null || !file.exists()) { finish(); return }
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val close = MaterialButton(this).apply {
            setText(R.string.pug_once_close)
            setOnClickListener { finish() }
        }
        if (intent.getBooleanExtra(EXTRA_AUDIO, false)) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
            }
            box.addView(TextView(this).apply {
                setText(R.string.pug_once_playing)
                setTextColor(Color.WHITE)
                textSize = 20f
                gravity = Gravity.CENTER
                setPadding(48, 48, 48, 48)
            })
            box.addView(close)
            root.addView(box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            try {
                player = MediaPlayer().apply {
                    setDataSource(file.absolutePath)
                    setOnCompletionListener { finish() }
                    prepare()
                    start()
                }
            } catch (e: Exception) {
                finish()
            }
        } else {
            val bitmap = try { BitmapFactory.decodeFile(file.absolutePath) } catch (e: Exception) { null }
            if (bitmap == null) { finish(); return }
            root.addView(ImageView(this).apply {
                setImageBitmap(bitmap)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setOnClickListener { finish() }
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            root.addView(close, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = 96 })
        }
        setContentView(root)
    }

    override fun onStop() {
        super.onStop()
        // Leaving the screen counts as viewed.
        if (!isChangingConfigurations) finish()
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
        if (!done && !isChangingConfigurations) {
            done = true
            PugViewOnce.finished(intent.getLongExtra(EXTRA_ID, 0))
        }
    }

    companion object {
        const val EXTRA_PATH = "path"
        const val EXTRA_AUDIO = "audio"
        const val EXTRA_ID = "id"
    }
}
