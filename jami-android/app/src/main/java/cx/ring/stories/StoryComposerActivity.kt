/*
 *  Pug stories: posting a photo, video or text story.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.stories

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.media3.transformer.Transformer
import cx.ring.R
import cx.ring.utils.ContentUri
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.schedulers.Schedulers
import net.jami.model.Account
import java.io.File

class StoryComposerActivity : AppCompatActivity() {
    private lateinit var account: Account
    private lateinit var mode: String
    private val disposables = CompositeDisposable()

    private lateinit var root: FrameLayout
    private lateinit var content: FrameLayout
    private lateinit var caption: EditText
    private lateinit var audience: TextView
    private lateinit var share: TextView
    private lateinit var busy: ProgressBar
    private var textField: EditText? = null
    private var paletteButton: ImageButton? = null

    private var kind = StoryKind.TEXT
    private var media: File? = null
    private var background = 0
    private var captureFile: File? = null
    private var transformer: Transformer? = null
    private var posted = false
    private var photoFilters: cx.ring.filters.PugPhotoFilters? = null
    private lateinit var bottomBox: LinearLayout

    private val pickMedia = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) finish() else load(uri, isVideo(uri))
    }
    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = captureFile
        if (ok && f != null) load(Uri.fromFile(f), false) else finish()
    }
    private val takeVideo = registerForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        val f = captureFile
        if (ok && f != null) load(Uri.fromFile(f), true) else finish()
    }

    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else finish()
    }

    /** The camera app needs the camera permission, since Pug declares it for calls. */
    private fun launchCamera() {
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            cameraPermission.launch(android.Manifest.permission.CAMERA)
            return
        }
        try {
            if (mode == MODE_VIDEO)
                captureFile = StoryMedia.tempFile(this, ".mp4").also { takeVideo.launch(contentUri(it)) }
            else
                captureFile = StoryMedia.tempFile(this, ".jpg").also { takePhoto.launch(contentUri(it)) }
        } catch (e: Exception) {
            Log.e(TAG, "No camera app", e)
            Toast.makeText(this, R.string.story_media_error, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val accountId = intent.getStringExtra(EXTRA_ACCOUNT)
        account = StoryPeople.account(accountId ?: "") ?: run { finish(); return }
        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_TEXT
        background = savedInstanceState?.getInt("bg") ?: (System.currentTimeMillis() % StoryMedia.BACKGROUNDS.size).toInt()
        buildUi()
        if (savedInstanceState != null && mode != MODE_TEXT) {
            // The picked media is gone with the old process.
            finish()
            return
        }
        when (mode) {
            MODE_TEXT -> showTextEditor()
            MODE_GALLERY -> pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            MODE_CAMERA, MODE_VIDEO -> launchCamera()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("bg", background)
    }

    override fun onResume() {
        super.onResume()
        updateAudience()
    }

    override fun onDestroy() {
        super.onDestroy()
        disposables.dispose()
        photoFilters?.dispose()
        transformer?.cancel()
        if (!posted) media?.delete()
        captureFile?.delete()
    }

    private fun contentUri(file: File): Uri = FileProvider.getUriForFile(this, ContentUri.AUTHORITY_FILES, file)

    private fun isVideo(uri: Uri) = contentResolver.getType(uri)?.startsWith("video/") == true

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        content = FrameLayout(this)
        root.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        top.addView(roundButton(R.drawable.baseline_close_24, R.string.story_discard) { finish() })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        paletteButton = roundButton(R.drawable.baseline_palette_24, R.string.story_change_background) {
            background = (background + 1) % StoryMedia.BACKGROUNDS.size
            content.setBackgroundColor(StoryMedia.background(background))
        }.also { it.visibility = View.GONE; top.addView(it) }
        root.addView(top, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(12))
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xAA000000.toInt(), 0x00000000))
        }
        caption = EditText(this).apply {
            hint = getString(R.string.story_caption_hint)
            setHintTextColor(0xB3FFFFFF.toInt())
            setTextColor(Color.WHITE)
            textSize = 16f
            maxLines = 4
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters = arrayOf(android.text.InputFilter.LengthFilter(700))
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(0x66000000) }
            visibility = View.GONE
        }
        bottomBox = bottom
        bottom.addView(caption, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        audience = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(44)
            setPadding(dp(14), 0, dp(14), 0)
            compoundDrawablePadding = dp(8)
            ContextCompat.getDrawable(this@StoryComposerActivity, R.drawable.baseline_lock_24)?.mutate()?.let {
                it.setTint(Color.WHITE)
                it.setBounds(0, 0, dp(18), dp(18))
                setCompoundDrawablesRelative(it, null, null, null)
            }
            background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(0x66000000) }
            setOnClickListener {
                startActivity(Intent(this@StoryComposerActivity, StoryPrivacyActivity::class.java)
                    .putExtra(StoryPrivacyActivity.EXTRA_ACCOUNT, account.accountId))
            }
        }
        row.addView(audience, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
        share = TextView(this).apply {
            text = getString(R.string.story_share)
            setTextColor(ContextCompat.getColor(this@StoryComposerActivity, R.color.on_accent))
            textSize = 15f
            gravity = Gravity.CENTER
            minHeight = dp(44)
            setPadding(dp(22), 0, dp(22), 0)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(ContextCompat.getColor(this@StoryComposerActivity, R.color.accent))
            }
            isEnabled = false
            alpha = 0.5f
            setOnClickListener { postStory() }
        }
        row.addView(share)
        bottom.addView(row)
        root.addView(bottom, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        busy = ProgressBar(this).apply { visibility = View.GONE }
        root.addView(busy, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            top.updatePadding(top = bars.top + dp(8))
            bottom.updatePadding(bottom = bars.bottom + dp(12))
            insets
        }
        setContentView(root)
        // Light icons over the dark story, in light mode too.
        androidx.core.view.WindowInsetsControllerCompat(window, root).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
    }

    private fun roundButton(icon: Int, description: Int, onClick: () -> Unit) = ImageButton(this).apply {
        setImageResource(icon)
        setColorFilter(Color.WHITE)
        contentDescription = getString(description)
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x55000000) }
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        setOnClickListener { onClick() }
    }

    private fun updateAudience() {
        if (!::audience.isInitialized) return
        val mode = StoryPrivacy.mode(this, account.accountId)
        val count = StoryPrivacy.list(this, account.accountId, mode).size
        audience.text = when (mode) {
            StoryPrivacy.Mode.ALL -> getString(R.string.story_privacy_all)
            StoryPrivacy.Mode.EXCEPT -> resources.getQuantityString(R.plurals.story_audience_except, count, count)
            StoryPrivacy.Mode.ONLY -> resources.getQuantityString(R.plurals.story_audience_only, count, count)
        }
    }

    private fun setReady(ready: Boolean) {
        share.isEnabled = ready
        share.alpha = if (ready) 1f else 0.5f
    }

    private fun showTextEditor() {
        kind = StoryKind.TEXT
        content.setBackgroundColor(StoryMedia.background(background))
        paletteButton?.visibility = View.VISIBLE
        val field = EditText(this).apply {
            hint = getString(R.string.story_text_hint)
            setHintTextColor(0x99FFFFFF.toInt())
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = null
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters = arrayOf(android.text.InputFilter.LengthFilter(700))
            setPadding(dp(28), dp(96), dp(28), dp(140))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { setReady(!s.isNullOrBlank()) }
            })
        }
        textField = field
        content.addView(field, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        field.requestFocus()
    }

    private fun load(uri: Uri, video: Boolean) {
        busy.visibility = View.VISIBLE
        caption.visibility = View.VISIBLE
        if (video) {
            kind = StoryKind.VIDEO
            transformer = StoryMedia.prepareVideo(this, uri) { file ->
                transformer = null
                if (isDestroyed) { file?.delete(); return@prepareVideo }
                busy.visibility = View.GONE
                if (file == null) {
                    Toast.makeText(this, R.string.story_media_error, Toast.LENGTH_LONG).show()
                    finish()
                    return@prepareVideo
                }
                media = file
                showVideo(file)
                setReady(true)
            }
        } else {
            kind = StoryKind.PHOTO
            disposables.add(Single.fromCallable { StoryMedia.preparePhoto(applicationContext, uri) }
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({ file ->
                    busy.visibility = View.GONE
                    media = file
                    val image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                    content.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    // Pug's filters: looks and face effects, shown on the photo as they are picked.
                    val filters = cx.ring.filters.PugPhotoFilters(this, image, file)
                    photoFilters = filters
                    bottomBox.addView(filters.view, 0, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
                    filters.start()
                    setReady(true)
                }) { e ->
                    Log.e(TAG, "Unable to read photo", e)
                    Toast.makeText(this, R.string.story_media_error, Toast.LENGTH_LONG).show()
                    finish()
                })
        }
    }

    private fun showVideo(file: File) {
        val video = VideoView(this)
        content.addView(video, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        video.setVideoPath(file.absolutePath)
        video.setOnPreparedListener { it.isLooping = true; video.start() }
    }

    private fun postStory() {
        val text = textField?.text?.toString()?.trim().orEmpty()
        if (kind == StoryKind.TEXT && text.isEmpty()) return
        if (kind != StoryKind.TEXT && media == null) return
        val filters = photoFilters
        if (kind == StoryKind.PHOTO && filters != null && filters.changed) {
            setReady(false)
            busy.visibility = View.VISIBLE
            disposables.add(Single.fromCallable { filters.save() }
                .subscribeOn(Schedulers.computation())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({ _ -> photoFilters = null; postStory() }) { e ->
                    Log.e(TAG, "Unable to add the filter", e)
                    photoFilters = null
                    postStory()
                })
            return
        }
        posted = true
        PugStories.post(this, account, kind, if (kind == StoryKind.TEXT) null else media,
            caption.text.toString().trim(), text, background)
        Toast.makeText(this, R.string.story_posted, Toast.LENGTH_SHORT).show()
        finish()
    }

    companion object {
        private const val TAG = "PugStories"
        const val EXTRA_ACCOUNT = "account"
        const val EXTRA_MODE = "mode"
        const val MODE_TEXT = "text"
        const val MODE_GALLERY = "gallery"
        const val MODE_CAMERA = "camera"
        const val MODE_VIDEO = "video"
    }
}
