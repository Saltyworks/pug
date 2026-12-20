/*
 *  Pug stories: sending and receiving.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.stories

import android.content.Context
import android.util.Base64
import android.util.Log
import cx.ring.application.JamiApplication
import io.reactivex.rxjava3.disposables.Disposable
import net.jami.daemon.JamiService
import net.jami.daemon.StringMap
import net.jami.model.Account
import net.jami.model.Contact
import net.jami.services.AccountService
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Stories travel straight from phone to phone over the same end-to-end
 * encrypted channel that Pug uses for live location: no server keeps them.
 * Each phone deletes a story by itself when its 24 hours are up.
 *
 * Wire format: one JSON payload per message, with MIME type [MIME]:
 *  - {"t":"post", "id", "kind", "created", "expires", "caption", "text", "bg", "parts", "size"}
 *  - {"t":"part", "id", "i", "d"}: part i of the media, in base64
 *  - {"t":"del", "id"}: the poster deleted the story, or no longer shares it with you
 *  - {"t":"seen", "id"}: a viewer saw one of your stories
 */
object PugStories {
    private const val TAG = "PugStories"
    const val MIME = "application/x-pug-story+json"
    const val LIFETIME = 24L * 60 * 60 * 1000
    private const val PART_SIZE = 32 * 1024
    private const val MAX_SIZE = 24L * 1024 * 1024
    private const val MAX_PARTS = ((MAX_SIZE + PART_SIZE - 1) / PART_SIZE).toInt()

    private val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "PugStories") }
    private val random = SecureRandom()
    private var disposable: Disposable? = null
    private lateinit var appContext: Context

    fun install(app: JamiApplication) {
        appContext = app.applicationContext
        val accountService = try { app.mAccountService } catch (e: UninitializedPropertyAccessException) { return }
        disposable?.dispose()
        disposable = accountService.incomingAccountMessages
            .filter { it.messages.containsKey(MIME) }
            .subscribe({ msg ->
                val payload = msg.messages[MIME] ?: return@subscribe
                worker.execute { receive(accountService, msg.accountId, msg.author, payload) }
            }) { e -> Log.e(TAG, "Story receiver stopped", e) }
        worker.scheduleWithFixedDelay({
            try { StoryStore.purgeAll(appContext) } catch (e: Exception) { Log.w(TAG, "Purge failed", e) }
        }, 0, 5, TimeUnit.MINUTES)
    }

    fun store(context: Context, accountId: String) = StoryStore.of(context.applicationContext, accountId)

    private fun newId(): String = ByteArray(12).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }

    /**
     * Posts a story. For photos and videos, [media] is a prepared file that
     * this takes over. Runs in the background.
     */
    fun post(context: Context, account: Account, kind: StoryKind, media: File?, caption: String, text: String, background: Int) {
        val app = context.applicationContext
        worker.execute {
            try {
                val now = System.currentTimeMillis()
                val size = media?.length() ?: 0L
                val story = Story(
                    id = newId(), owner = "", kind = kind, created = now, expires = now + LIFETIME,
                    caption = caption.take(700), text = text.take(700), background = background,
                    parts = ((size + PART_SIZE - 1) / PART_SIZE).toInt(), size = size,
                    complete = true, seen = true,
                )
                val store = store(app, account.accountId)
                if (media != null) {
                    val target = store.mediaFile(story)
                    if (!media.renameTo(target)) {
                        media.copyTo(target, overwrite = true)
                        media.delete()
                    }
                }
                val audience = StoryPrivacy.audience(app, account)
                story.sentTo.addAll(audience)
                store.put(story)
                audience.forEach { send(account.accountId, it, story, store) }
            } catch (e: Exception) {
                Log.e(TAG, "Unable to post story", e)
            }
        }
    }

    fun delete(context: Context, accountId: String, story: Story) {
        val app = context.applicationContext
        worker.execute {
            val removed = store(app, accountId).remove(story.owner, story.id) ?: return@execute
            if (removed.isMine) removed.sentTo.forEach { sendDelete(accountId, it, removed.id) }
        }
    }

    fun markSeen(context: Context, accountId: String, story: Story) {
        if (story.isMine || story.seen) return
        val app = context.applicationContext
        story.seen = true
        worker.execute {
            store(app, accountId).update(story)
            if (StoryPrivacy.viewReceipts(app))
                sendJson(accountId, story.owner, JSONObject().put("t", "seen").put("id", story.id))
        }
    }

    /** Sends your live stories to contacts who may now see them, and takes them back from the others. */
    fun applyPrivacy(context: Context, account: Account) {
        val app = context.applicationContext
        worker.execute {
            val store = store(app, account.accountId)
            val audience = StoryPrivacy.audience(app, account)
            for (story in store.mine()) {
                val removed = story.sentTo - audience
                val added = audience - story.sentTo
                if (removed.isEmpty() && added.isEmpty()) continue
                removed.forEach { sendDelete(account.accountId, it, story.id) }
                story.sentTo.removeAll(removed)
                story.viewers.removeAll { it.uri in removed }
                story.sentTo.addAll(added)
                store.update(story)
                added.forEach { send(account.accountId, it, story, store) }
            }
        }
    }

    private fun send(accountId: String, to: String, story: Story, store: StoryStore) {
        sendJson(accountId, to, JSONObject()
            .put("t", "post").put("id", story.id).put("kind", story.kind.name)
            .put("created", story.created).put("expires", story.expires)
            .put("caption", story.caption).put("text", story.text).put("bg", story.background)
            .put("parts", story.parts).put("size", story.size))
        if (story.parts == 0) return
        val file = store.mediaFile(story)
        try {
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(PART_SIZE)
                var i = 0
                while (true) {
                    var read = 0
                    while (read < PART_SIZE) {
                        val n = input.read(buffer, read, PART_SIZE - read)
                        if (n < 0) break
                        read += n
                    }
                    if (read == 0) break
                    sendJson(accountId, to, JSONObject().put("t", "part").put("id", story.id).put("i", i)
                        .put("d", Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP)))
                    i++
                    if (read < PART_SIZE) break
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Unable to send story media", e)
        }
    }

    private fun sendDelete(accountId: String, to: String, id: String) =
        sendJson(accountId, to, JSONObject().put("t", "del").put("id", id))

    private fun sendJson(accountId: String, to: String, json: JSONObject) {
        try {
            val msg = StringMap()
            msg.setUnicode(MIME, json.toString())
            // 0: the engine keeps the message and sends it again once the contact is online.
            JamiService.sendAccountTextMessage(accountId, to, msg, 0)
        } catch (e: Throwable) {
            Log.e(TAG, "Unable to send a story message", e)
        }
    }

    private fun receive(accountService: AccountService, accountId: String, author: String, payload: String) {
        try {
            val account = accountService.getAccount(accountId) ?: return
            val from = author.removePrefix("jami:").removePrefix("ring:")
            val contact = account.getContact(from)
            val json = JSONObject(payload)
            val id = json.getString("id").filter { it.isLetterOrDigit() }.take(32)
            if (id.isEmpty()) return
            val store = store(appContext, accountId)
            when (json.optString("t")) {
                "post" -> {
                    if (!isFriend(contact)) return
                    if (store.get(from, id) != null) return
                    val kind = StoryKind.valueOf(json.getString("kind"))
                    val now = System.currentTimeMillis()
                    val created = json.getLong("created").coerceAtMost(now + 60_000)
                    val expires = json.getLong("expires").coerceAtMost(created + LIFETIME)
                    if (expires <= now) return
                    val parts = json.optInt("parts")
                    val size = json.optLong("size")
                    if (parts < 0 || parts > MAX_PARTS || size < 0 || size > MAX_SIZE) return
                    if (kind != StoryKind.TEXT && parts == 0) return
                    val story = Story(
                        id = id, owner = from, kind = kind, created = created, expires = expires,
                        caption = json.optString("caption").take(700), text = json.optString("text").take(700),
                        background = json.optInt("bg"), parts = parts, size = size,
                        complete = parts == 0, seen = false,
                    )
                    store.put(story)
                    if (!story.complete) tryAssemble(store, story)
                }
                "part" -> {
                    if (!isFriend(contact)) return
                    val i = json.getInt("i")
                    if (i < 0 || i >= MAX_PARTS) return
                    val story = store.get(from, id)
                    if (story != null && story.complete) return
                    val dir = story?.let { store.partsDir(it) } ?: store.partsDir(from, id)
                    dir.mkdirs()
                    File(dir, i.toString()).writeBytes(Base64.decode(json.getString("d"), Base64.NO_WRAP))
                    if (story != null) tryAssemble(store, story)
                }
                "del" -> store.remove(from, id)
                "seen" -> {
                    val story = store.get("", id) ?: return
                    if (from !in story.sentTo || !StoryPrivacy.viewReceipts(appContext)) return
                    if (story.viewers.none { it.uri == from }) {
                        story.viewers.add(StoryViewer(from, System.currentTimeMillis()))
                        store.update(story)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Dropping a story message", e)
        }
    }

    private fun isFriend(contact: Contact?) =
        contact != null && !contact.isBlocked && contact.status == Contact.Status.CONFIRMED

    private fun tryAssemble(store: StoryStore, story: Story) {
        val dir = store.partsDir(story)
        val files = (0 until story.parts).map { File(dir, it.toString()) }
        if (files.any { !it.exists() }) return
        val total = files.sumOf { it.length() }
        if (total != story.size) {
            Log.w(TAG, "Story ${story.id} has ${total} bytes instead of ${story.size}")
            if (total > story.size) store.remove(story.owner, story.id)
            return
        }
        val target = store.mediaFile(story)
        target.outputStream().buffered().use { out -> files.forEach { f -> f.inputStream().use { it.copyTo(out) } } }
        dir.deleteRecursively()
        story.complete = true
        store.update(story)
    }
}
