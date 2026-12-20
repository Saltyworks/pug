/*
 *  Pug app lock screen, also used to choose a new PIN, password or pattern.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.applock

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import cx.ring.R

class PugLockActivity : AppCompatActivity() {
    private lateinit var title: TextView
    private lateinit var message: TextView
    private var field: TextInputEditText? = null
    private var fieldLayout: TextInputLayout? = null
    private var pattern: PugPatternView? = null

    private var setupType: PugAppLock.Type? = null
    private var firstEntry: String? = null
    private lateinit var type: PugAppLock.Type

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep what is behind the lock out of the recent apps preview.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

        setupType = intent.getStringExtra(EXTRA_SETUP_TYPE)?.let { PugAppLock.Type.valueOf(it) }
        type = setupType ?: PugAppLock.type(this) ?: run { finishUnlocked(); return }

        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(32), dp(64), dp(32), dp(32))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.updatePadding(top = dp(64) + bars.top, bottom = dp(32) + bars.bottom)
            insets
        }
        root.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_jami_48)
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72)).apply { bottomMargin = dp(24) }
        })
        title = TextView(this).apply {
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall)
            gravity = Gravity.CENTER
        }
        root.addView(title)
        message = TextView(this).apply {
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8); bottomMargin = dp(24) }
        }
        root.addView(message)

        if (type == PugAppLock.Type.PATTERN) {
            pattern = PugPatternView(this).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                onPattern = { submit(it) }
            }
            root.addView(pattern)
        } else {
            val layout = TextInputLayout(this, null, com.google.android.material.R.attr.textInputOutlinedStyle).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
            }
            val edit = TextInputEditText(layout.context).apply {
                inputType = if (type == PugAppLock.Type.PIN)
                    InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                imeOptions = EditorInfo.IME_ACTION_DONE
                isSingleLine = true
                gravity = Gravity.CENTER
                setOnEditorActionListener { _, _, _ -> submit(text?.toString().orEmpty()); true }
            }
            layout.addView(edit)
            root.addView(layout)
            root.addView(MaterialButton(this).apply {
                setText(if (setupType != null) R.string.pug_lock_next else R.string.pug_lock_unlock)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(16) }
                setOnClickListener { submit(edit.text?.toString().orEmpty()) }
            })
            field = edit
            fieldLayout = layout
        }

        if (setupType == null && PugAppLock.isBiometricEnabled(this)) {
            root.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                setText(R.string.pug_lock_use_biometric)
                setIconResource(R.drawable.fingerprint_24)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(12) }
                setOnClickListener { showBiometric() }
            })
        }

        setContentView(root)
        updateTexts()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (setupType != null) {
                    setResult(RESULT_CANCELED)
                    finish()
                } else {
                    // Leaving the lock screen leaves the app, still locked.
                    moveTaskToBack(true)
                }
            }
        })

        if (setupType == null && savedInstanceState == null && PugAppLock.isBiometricEnabled(this))
            root.post { showBiometric() }
        else
            field?.requestFocus()
    }

    private fun updateTexts() {
        val what = getString(when (type) {
            PugAppLock.Type.PIN -> R.string.pug_lock_type_pin
            PugAppLock.Type.PASSWORD -> R.string.pug_lock_type_password
            PugAppLock.Type.PATTERN -> R.string.pug_lock_type_pattern
        }).lowercase()
        if (setupType == null) {
            title.setText(R.string.pug_lock_locked)
            message.text = getString(R.string.pug_lock_enter, what)
        } else if (firstEntry == null) {
            title.text = getString(R.string.pug_lock_choose, what)
            message.text = getString(
                if (type == PugAppLock.Type.PATTERN) R.string.pug_lock_pattern_hint else R.string.pug_lock_length_hint)
        } else {
            title.text = getString(R.string.pug_lock_confirm, what)
            message.text = ""
        }
    }

    private fun showError(text: String) {
        message.text = text
        message.setTextColor(com.google.android.material.color.MaterialColors.getColor(message, androidx.appcompat.R.attr.colorError))
        field?.text = null
        pattern?.showError()
    }

    private fun submit(value: String) {
        message.setTextColor(title.currentTextColor)
        if (setupType == null) {
            if (PugAppLock.check(this, value)) finishUnlocked()
            else showError(getString(R.string.pug_lock_wrong))
            return
        }
        val first = firstEntry
        if (first == null) {
            val tooShort = when (type) {
                PugAppLock.Type.PATTERN -> value.split("-").size < 4
                else -> value.length < 4
            }
            if (tooShort) {
                showError(getString(
                    if (type == PugAppLock.Type.PATTERN) R.string.pug_lock_pattern_hint else R.string.pug_lock_length_hint))
                return
            }
            firstEntry = value
            field?.text = null
            pattern?.clear()
            updateTexts()
        } else if (first == value) {
            PugAppLock.setSecret(this, type, value)
            setResult(RESULT_OK)
            finish()
        } else {
            firstEntry = null
            updateTexts()
            showError(getString(R.string.pug_lock_mismatch))
        }
    }

    private fun showBiometric() {
        if (!PugAppLock.canUseBiometric(this)) return
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    finishUnlocked()
                }
            })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.pug_lock_locked))
            .setSubtitle(getString(R.string.pug_lock_biometric_subtitle))
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .setNegativeButtonText(getString(when (type) {
                PugAppLock.Type.PIN -> R.string.pug_lock_type_pin
                PugAppLock.Type.PASSWORD -> R.string.pug_lock_type_password
                PugAppLock.Type.PATTERN -> R.string.pug_lock_type_pattern
            }))
            .build())
    }

    private fun finishUnlocked() {
        PugAppLock.onUnlocked()
        finish()
        overridePendingTransition(0, 0)
    }

    companion object {
        private const val EXTRA_SETUP_TYPE = "setup_type"

        fun setupIntent(context: Context, type: PugAppLock.Type) =
            Intent(context, PugLockActivity::class.java).putExtra(EXTRA_SETUP_TYPE, type.name)
    }
}
