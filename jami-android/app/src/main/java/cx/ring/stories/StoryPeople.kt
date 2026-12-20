/*
 *  Pug stories: names and pictures of the people behind stories.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.stories

import android.content.Context
import android.graphics.drawable.Drawable
import android.text.format.DateUtils
import cx.ring.R
import cx.ring.application.JamiApplication
import cx.ring.services.VCardServiceImpl
import cx.ring.views.AvatarDrawable
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.schedulers.Schedulers
import net.jami.model.Account
import net.jami.model.Uri

class StoryPerson(val uri: String, val name: String, val avatar: Drawable)

object StoryPeople {
    fun account(accountId: String): Account? =
        try { JamiApplication.instance?.mAccountService?.getAccount(accountId) } catch (e: UninitializedPropertyAccessException) { null }

    fun currentAccount(): Account? =
        try { JamiApplication.instance?.mAccountService?.currentAccountSubject?.blockingFirst() } catch (e: Exception) { null }

    /** You, or with a non-empty [uri], one of your contacts. */
    fun load(context: Context, account: Account, uri: String): Single<StoryPerson> {
        val app = context.applicationContext
        val single: Single<StoryPerson> = if (uri.isEmpty()) {
            VCardServiceImpl.loadProfile(app, account).firstOrError().map { profile ->
                StoryPerson("", app.getString(R.string.story_you), AvatarDrawable.build(app, account, profile, true))
            }
        } else {
            val contacts = JamiApplication.instance!!.mContactService
            contacts.getLoadedContact(account.accountId, uri).map { vm ->
                StoryPerson(uri, vm.displayName, AvatarDrawable.Builder().withContact(vm).withCircleCrop(true).build(app))
            }
        }
        return single
            .onErrorReturn {
                StoryPerson(uri, if (uri.isEmpty()) app.getString(R.string.story_you) else uri.take(8),
                    AvatarDrawable.Builder().withUri(Uri.fromId(uri.ifEmpty { "0" })).withCircleCrop(true).build(app))
            }
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
    }

    fun timeAgo(context: Context, time: Long): CharSequence {
        val diff = System.currentTimeMillis() - time
        return when {
            diff < DateUtils.MINUTE_IN_MILLIS -> context.getString(R.string.story_just_now)
            diff < DateUtils.HOUR_IN_MILLIS -> context.getString(R.string.story_minutes_ago, (diff / DateUtils.MINUTE_IN_MILLIS).toInt())
            else -> context.getString(R.string.story_hours_ago, (diff / DateUtils.HOUR_IN_MILLIS).toInt())
        }
    }
}
