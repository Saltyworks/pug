/*
 *  Pug app lock settings dialogs.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.applock

import android.content.Context
import android.content.Intent
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R

object PugAppLockSettings {
    fun summary(context: Context): String {
        val type = PugAppLock.type(context) ?: return context.getString(R.string.pug_lock_off)
        val name = context.getString(typeName(type))
        return if (PugAppLock.isBiometricEnabled(context))
            context.getString(R.string.pug_lock_on_biometric, name)
        else context.getString(R.string.pug_lock_on, name)
    }

    private fun typeName(type: PugAppLock.Type) = when (type) {
        PugAppLock.Type.PIN -> R.string.pug_lock_type_pin
        PugAppLock.Type.PASSWORD -> R.string.pug_lock_type_password
        PugAppLock.Type.PATTERN -> R.string.pug_lock_type_pattern
    }

    /** [launch] starts the setup screen, and must report back through [onSetupDone]. */
    fun show(context: Context, launch: (Intent) -> Unit, onChanged: () -> Unit) {
        if (!PugAppLock.isEnabled(context)) {
            chooseType(context, launch)
            return
        }
        val items = mutableListOf(context.getString(R.string.pug_lock_change) to { chooseType(context, launch) })
        if (PugAppLock.canUseBiometric(context)) {
            val on = PugAppLock.isBiometricEnabled(context)
            items += context.getString(if (on) R.string.pug_lock_biometric_turn_off else R.string.pug_lock_biometric_turn_on) to {
                PugAppLock.setBiometricEnabled(context, !on)
                onChanged()
            }
        }
        items += context.getString(R.string.pug_lock_turn_off) to {
            PugAppLock.disable(context)
            onChanged()
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.pug_lock_title)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseType(context: Context, launch: (Intent) -> Unit) {
        val types = PugAppLock.Type.entries
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.pug_lock_choose_type)
            .setItems(types.map { context.getString(typeName(it)) }.toTypedArray()) { _, which ->
                launch(PugLockActivity.setupIntent(context, types[which]))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** After a new lock is set, offer fingerprint or face unlock when the phone has it. */
    fun onSetupDone(context: Context, onChanged: () -> Unit) {
        onChanged()
        if (!PugAppLock.canUseBiometric(context) || PugAppLock.isBiometricEnabled(context)) return
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.pug_lock_biometric_offer_title)
            .setMessage(R.string.pug_lock_biometric_offer)
            .setPositiveButton(R.string.pug_lock_biometric_yes) { _, _ ->
                PugAppLock.setBiometricEnabled(context, true)
                onChanged()
            }
            .setNegativeButton(R.string.pug_lock_biometric_no, null)
            .show()
    }
}
