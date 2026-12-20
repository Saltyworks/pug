/*
 *  Pug backup screen.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.backup

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R
import cx.ring.application.JamiApplication
import cx.ring.linkdevice.view.LinkDeviceExportSideActivity
import cx.ring.utils.AndroidFileUtils
import cx.ring.utils.BiometricHelper
import cx.ring.utils.ConversationPath
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.schedulers.Schedulers
import java.io.File

class PugBackupActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.pug_backup_title)
        if (savedInstanceState == null)
            supportFragmentManager.beginTransaction().replace(android.R.id.content, PugBackupFragment()).commit()
    }

    companion object {
        const val EXTRA_BACKUP_NOW = "backup_now"
    }
}

class PugBackupFragment : Fragment() {
    private val disposables = CompositeDisposable()
    private lateinit var list: LinearLayout
    private var afterFolderPicked: (() -> Unit)? = null

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            PugBackup.setFolder(requireContext(), uri)
            PugBackup.schedule(requireContext())
            afterFolderPicked?.invoke()
        }
        afterFolderPicked = null
        render()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val pad = (16 * resources.displayMetrics.density).toInt()
        list = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        return ScrollView(requireContext()).apply { addView(list); fitsSystemWindows = true }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        render()
        if (savedInstanceState == null && activity?.intent?.getBooleanExtra(PugBackupActivity.EXTRA_BACKUP_NOW, false) == true)
            backupNow()
    }

    override fun onDestroyView() {
        disposables.clear()
        super.onDestroyView()
    }

    private fun text(resId: Int? = null, str: String? = null, style: Int = com.google.android.material.R.style.TextAppearance_Material3_BodyMedium) =
        TextView(requireContext()).apply {
            setTextAppearance(style)
            if (resId != null) setText(resId) else text = str
            setPadding(0, 12, 0, 12)
        }

    private fun button(resId: Int, outlined: Boolean = false, onClick: () -> Unit) =
        MaterialButton(requireContext(), null,
            if (outlined) com.google.android.material.R.attr.materialButtonOutlinedStyle else com.google.android.material.R.attr.materialButtonStyle
        ).apply {
            setText(resId)
            setOnClickListener { onClick() }
        }

    private fun render() {
        val context = context ?: return
        list.removeAllViews()
        val last = PugBackup.lastBackup(context)
        list.addView(text(str = if (last == 0L) getString(R.string.pug_backup_never)
            else getString(R.string.pug_backup_last, DateUtils.getRelativeTimeSpanString(last)),
            style = com.google.android.material.R.style.TextAppearance_Material3_TitleMedium))
        list.addView(text(str = PugBackup.folderLabel(context)?.let { getString(R.string.pug_backup_folder, it) }
            ?: getString(R.string.pug_backup_no_folder)))
        list.addView(button(R.string.pug_backup_now) { backupNow() })
        list.addView(button(R.string.pug_backup_share, outlined = true) { shareLatest() })
        list.addView(button(R.string.pug_backup_change_folder, outlined = true) { chooseFolder(null) })
        list.addView(button(R.string.pug_backup_auto_button, outlined = true) { chooseAuto() })
        list.addView(text(str = autoLabel()))
        list.addView(button(R.string.pug_link_device, outlined = true) { linkDevice() })

        list.addView(text(R.string.pug_backup_history, style = com.google.android.material.R.style.TextAppearance_Material3_TitleMedium))
        val history = PugBackup.history(context)
        if (history.isEmpty()) list.addView(text(R.string.pug_backup_history_empty))
        for (entry in history) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 8, 0, 8) }
            row.addView(text(str = DateUtils.formatDateTime(context, entry.time,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR) +
                " · " + Formatter.formatShortFileSize(context, entry.size) +
                (if (entry.location.isNotEmpty()) " · " + entry.location else ""),
                style = com.google.android.material.R.style.TextAppearance_Material3_BodyLarge))
            val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(button(R.string.pug_backup_share_one, outlined = true) { share(entry) })
            actions.addView(button(R.string.pug_backup_forget, outlined = true) {
                PugBackup.removeFromHistory(context, entry); render()
            })
            row.addView(actions)
            list.addView(row)
        }
        list.addView(text(R.string.pug_backup_help, style = com.google.android.material.R.style.TextAppearance_Material3_BodySmall))
    }

    private fun autoLabel(): String {
        val days = PugBackup.autoDays(requireContext())
        return getString(when (days) { 1 -> R.string.pug_backup_auto_daily; 7 -> R.string.pug_backup_auto_weekly; else -> R.string.pug_backup_auto_off })
    }

    private fun chooseFolder(then: (() -> Unit)?) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.pug_backup_pick_title)
            .setMessage(R.string.pug_backup_pick_message)
            .setPositiveButton(R.string.pug_backup_pick_ok) { _, _ ->
                afterFolderPicked = then
                try { pickFolder.launch(PugBackup.folder(requireContext())) } catch (e: Exception) {
                    Toast.makeText(requireContext(), R.string.browser_error, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseAuto() {
        val values = intArrayOf(0, 1, 7)
        val labels = arrayOf(getString(R.string.pug_backup_auto_off), getString(R.string.pug_backup_auto_daily), getString(R.string.pug_backup_auto_weekly))
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.pug_backup_auto_button)
            .setSingleChoiceItems(labels, values.indexOf(PugBackup.autoDays(requireContext())).coerceAtLeast(0)) { d, which ->
                d.dismiss()
                val days = values[which]
                val apply = {
                    PugBackup.setAutoDays(requireContext(), days)
                    // Automatic runs need the account secret; a first backup now stores it.
                    if (days > 0 && !PugBackup.hasSecret(requireContext())) backupNow() else render()
                }
                if (days > 0 && PugBackup.folder(requireContext()) == null) chooseFolder(apply) else apply()
            }
            .show()
    }

    private fun backupNow() {
        val context = requireContext()
        if (PugBackup.folder(context) == null) { chooseFolder { backupNow() }; return }
        val service = JamiApplication.instance?.mAccountService ?: return
        val account = service.currentAccount ?: return
        BiometricHelper.startAccountAuthentication(this, account, getString(R.string.pug_backup_title)) { scheme, password ->
            PugBackup.storeSecret(context, account.accountId, scheme, password)
            Toast.makeText(context, R.string.pug_backup_working, Toast.LENGTH_SHORT).show()
            disposables.add(Single.fromCallable { PugBackup.runBackup(context.applicationContext, service, account, scheme, password) }
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({
                    Toast.makeText(context, R.string.pug_backup_done, Toast.LENGTH_LONG).show()
                    render()
                }) { e ->
                    MaterialAlertDialogBuilder(context)
                        .setTitle(R.string.pug_backup_failed)
                        .setMessage(e.message ?: "")
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                })
        }
    }

    private fun shareLatest() {
        val latest = PugBackup.history(requireContext()).firstOrNull()
        if (latest == null) {
            Toast.makeText(requireContext(), R.string.pug_backup_history_empty, Toast.LENGTH_SHORT).show()
            backupNow()
            return
        }
        share(latest)
    }

    /** Opens the share sheet (mail, Drive, messengers) with a copy of the backup attached. */
    private fun share(entry: PugBackup.Entry) {
        val context = requireContext()
        disposables.add(Single.fromCallable {
            val dir = File(AndroidFileUtils.getTempShareDir(context), "pug-share").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
            val out = File(dir, entry.name)
            context.contentResolver.openInputStream(Uri.parse(entry.uri))!!.use { input -> out.outputStream().use { input.copyTo(it) } }
            out
        }.subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ file ->
                val uri = try { cx.ring.utils.ContentUri.getUriForFile(context, file, entry.name) } catch (e: Exception) { null }
                    ?: return@subscribe
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND)
                    .setType("application/gzip")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.pug_backup_mail_subject))
                    .putExtra(Intent.EXTRA_TEXT, getString(R.string.pug_backup_mail_text))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), getString(R.string.pug_backup_share)))
            }) {
                Toast.makeText(context, R.string.pug_backup_missing, Toast.LENGTH_LONG).show()
            })
    }

    private fun linkDevice() {
        val account = JamiApplication.instance?.mAccountService?.currentAccount ?: return
        startActivity(Intent(requireContext(), LinkDeviceExportSideActivity::class.java)
            .putExtra(ConversationPath.KEY_ACCOUNT_ID, account.accountId))
    }
}
