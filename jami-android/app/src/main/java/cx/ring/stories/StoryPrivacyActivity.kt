/*
 *  Pug stories: choosing who can see your stories.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.stories

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import cx.ring.R
import cx.ring.application.JamiApplication
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable
import net.jami.model.Account

class StoryPrivacyActivity : AppCompatActivity() {
    private lateinit var account: Account
    private val disposables = CompositeDisposable()
    private var mode = StoryPrivacy.Mode.ALL
    private val lists = HashMap<StoryPrivacy.Mode, Set<String>>()
    private lateinit var group: RadioGroup
    private lateinit var choose: TextView
    private val buttons = HashMap<StoryPrivacy.Mode, RadioButton>()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        account = StoryPeople.account(intent.getStringExtra(EXTRA_ACCOUNT) ?: "") ?: run { finish(); return }
        mode = StoryPrivacy.mode(this, account.accountId)
        for (m in StoryPrivacy.Mode.entries) lists[m] = StoryPrivacy.list(this, account.accountId, m)
        buildUi()
    }

    override fun onDestroy() {
        super.onDestroy()
        disposables.dispose()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun color(id: Int) = ContextCompat.getColor(this, id)

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(R.color.background))
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(16), dp(4))
        }
        bar.addView(ImageButton(this).apply {
            setImageResource(R.drawable.baseline_arrow_back_24)
            setColorFilter(color(R.color.text_primary))
            contentDescription = getString(R.string.story_back)
            val attrs = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
            background = attrs.getDrawable(0)
            attrs.recycle()
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        bar.addView(TextView(this).apply {
            text = getString(R.string.story_privacy_title)
            textSize = 20f
            setTextColor(color(R.color.text_primary))
            setPadding(dp(8), 0, 0, 0)
        })
        root.addView(bar)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(24))
        }
        body.addView(TextView(this).apply {
            text = getString(R.string.story_privacy_heading)
            textSize = 14f
            setTextColor(color(R.color.accent))
            setPadding(0, dp(8), 0, dp(4))
        })
        body.addView(TextView(this).apply {
            text = getString(R.string.story_privacy_summary)
            textSize = 14f
            setTextColor(color(R.color.text_secondary))
            setPadding(0, 0, 0, dp(8))
        })
        group = RadioGroup(this)
        fun option(m: StoryPrivacy.Mode, label: Int) {
            val b = RadioButton(this).apply {
                id = View.generateViewId()
                text = getString(label)
                textSize = 16f
                setTextColor(color(R.color.text_primary))
                minHeight = dp(52)
                setPadding(dp(12), 0, 0, 0)
            }
            buttons[m] = b
            group.addView(b, RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        option(StoryPrivacy.Mode.ALL, R.string.story_privacy_all)
        option(StoryPrivacy.Mode.EXCEPT, R.string.story_privacy_except)
        option(StoryPrivacy.Mode.ONLY, R.string.story_privacy_only)
        buttons[mode]?.isChecked = true
        group.setOnCheckedChangeListener { _, checked ->
            val m = buttons.entries.firstOrNull { it.value.id == checked }?.key ?: return@setOnCheckedChangeListener
            mode = m
            save()
            updateChoose()
            if (m != StoryPrivacy.Mode.ALL && lists[m].isNullOrEmpty()) chooseContacts()
        }
        body.addView(group)

        choose = TextView(this).apply {
            textSize = 15f
            setTextColor(color(R.color.accent))
            minHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(44), 0, 0, 0)
            setOnClickListener { chooseContacts() }
        }
        body.addView(choose)
        updateChoose()

        body.addView(View(this).apply { setBackgroundColor(color(R.color.outline_variant)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply { topMargin = dp(16); bottomMargin = dp(8) })

        val receipts = MaterialSwitch(this).apply {
            text = getString(R.string.story_view_receipts)
            textSize = 16f
            setTextColor(color(R.color.text_primary))
            minHeight = dp(52)
            isChecked = StoryPrivacy.viewReceipts(this@StoryPrivacyActivity)
            setOnCheckedChangeListener { _, on -> StoryPrivacy.setViewReceipts(this@StoryPrivacyActivity, on) }
        }
        body.addView(receipts, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        body.addView(TextView(this).apply {
            text = getString(R.string.story_view_receipts_summary)
            textSize = 14f
            setTextColor(color(R.color.text_secondary))
        })
        body.addView(TextView(this).apply {
            text = getString(R.string.story_privacy_footer)
            textSize = 13f
            setTextColor(color(R.color.text_secondary))
            setPadding(0, dp(24), 0, 0)
        })

        root.addView(ScrollView(this).apply { addView(body) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            root.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }
        setContentView(root)
    }

    private fun updateChoose() {
        val count = lists[mode]?.size ?: 0
        choose.visibility = if (mode == StoryPrivacy.Mode.ALL) View.GONE else View.VISIBLE
        choose.text = when (mode) {
            StoryPrivacy.Mode.EXCEPT -> resources.getQuantityString(R.plurals.story_privacy_hidden_from, count, count)
            else -> resources.getQuantityString(R.plurals.story_privacy_shared_with, count, count)
        }
    }

    private fun save() {
        StoryPrivacy.set(this, account.accountId, mode, lists[mode] ?: emptySet())
        PugStories.applyPrivacy(this, account)
    }

    private fun chooseContacts() {
        val contacts = StoryPrivacy.contacts(account)
        if (contacts.isEmpty()) {
            MaterialAlertDialogBuilder(this).setMessage(R.string.story_no_contacts).setPositiveButton(android.R.string.ok, null).show()
            return
        }
        val service = JamiApplication.instance?.mContactService ?: return
        disposables.add(service.getLoadedContact(account.accountId, contacts)
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ vms ->
                val sorted = vms.sortedBy { it.displayName.lowercase() }
                val ids = sorted.map { it.contact.uri.rawRingId }
                val current = lists[mode] ?: emptySet()
                val checked = BooleanArray(ids.size) { ids[it] in current }
                MaterialAlertDialogBuilder(this)
                    .setTitle(if (mode == StoryPrivacy.Mode.EXCEPT) R.string.story_privacy_except else R.string.story_privacy_only)
                    .setMultiChoiceItems(sorted.map { it.displayName }.toTypedArray(), checked) { _, which, on -> checked[which] = on }
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        lists[mode] = ids.filterIndexed { i, _ -> checked[i] }.toSet()
                        save()
                        updateChoose()
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }) {})
    }

    companion object {
        const val EXTRA_ACCOUNT = "account"
    }
}
