/*
 *  Pug stories: local store.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.stories

import android.content.Context
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.subjects.BehaviorSubject
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class StoryKind { PHOTO, VIDEO, TEXT }

/** One viewer of one of your own stories. */
data class StoryViewer(val uri: String, val time: Long)

/**
 * A story, yours ([owner] is empty) or a contact's ([owner] is their ID).
 * The media file is only there once every part has arrived.
 */
class Story(
    val id: String,
    val owner: String,
    val kind: StoryKind,
    val created: Long,
    val expires: Long,
    val caption: String,
    val text: String,
    val background: Int,
    val parts: Int,
    val size: Long,
    var complete: Boolean,
    var seen: Boolean,
    val viewers: MutableList<StoryViewer> = mutableListOf(),
    /** Contacts your own story went to, so that a delete reaches them too. */
    val sentTo: MutableSet<String> = mutableSetOf(),
) {
    val isMine: Boolean get() = owner.isEmpty()

    fun isExpired(now: Long = System.currentTimeMillis()) = now >= expires

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("owner", owner)
        .put("kind", kind.name)
        .put("created", created)
        .put("expires", expires)
        .put("caption", caption)
        .put("text", text)
        .put("bg", background)
        .put("parts", parts)
        .put("size", size)
        .put("complete", complete)
        .put("seen", seen)
        .put("viewers", JSONArray().apply {
            viewers.forEach { put(JSONObject().put("uri", it.uri).put("time", it.time)) }
        })
        .put("sentTo", JSONArray(sentTo.toList()))

    companion object {
        fun fromJson(o: JSONObject): Story = Story(
            id = o.getString("id"),
            owner = o.optString("owner"),
            kind = StoryKind.valueOf(o.getString("kind")),
            created = o.getLong("created"),
            expires = o.getLong("expires"),
            caption = o.optString("caption"),
            text = o.optString("text"),
            background = o.optInt("bg"),
            parts = o.optInt("parts"),
            size = o.optLong("size"),
            complete = o.optBoolean("complete"),
            seen = o.optBoolean("seen"),
            viewers = o.optJSONArray("viewers")?.let { a ->
                (0 until a.length()).map { a.getJSONObject(it) }
                    .map { StoryViewer(it.getString("uri"), it.getLong("time")) }
                    .toMutableList()
            } ?: mutableListOf(),
            sentTo = o.optJSONArray("sentTo")?.let { a ->
                (0 until a.length()).map { a.getString(it) }.toMutableSet()
            } ?: mutableSetOf(),
        )
    }
}

/**
 * Keeps the stories of one account in the app's private files, and deletes
 * each one, with its media, once its 24 hours are up.
 */
class StoryStore private constructor(private val dir: File) {
    private val index = File(dir, "index.json")
    private val stories = mutableListOf<Story>()
    private val changes = BehaviorSubject.createDefault(Unit)

    init {
        dir.mkdirs()
        try {
            if (index.exists()) {
                val a = JSONArray(index.readText())
                for (i in 0 until a.length()) stories.add(Story.fromJson(a.getJSONObject(i)))
            }
        } catch (e: Exception) {
            stories.clear()
        }
        purgeExpired()
    }

    val updates: Observable<Unit> get() = changes

    fun mediaFile(story: Story): File = File(dir, fileName(story))

    fun partsDir(story: Story): File = partsDir(story.owner, story.id)

    /** Where parts wait, also when they arrive before the story itself. */
    fun partsDir(owner: String, id: String): File = File(dir, fileName(owner, id) + ".parts")

    private fun fileName(story: Story) = fileName(story.owner, story.id)

    private fun fileName(owner: String, id: String) =
        (if (owner.isEmpty()) "me" else owner.filter { it.isLetterOrDigit() }.take(40)) + "_" +
            id.filter { it.isLetterOrDigit() }.take(32)

    @Synchronized
    fun all(): List<Story> {
        purgeExpired(notify = false)
        return stories.toList()
    }

    @Synchronized
    fun mine(): List<Story> = all().filter { it.isMine }.sortedBy { it.created }

    /** Contacts' finished stories, oldest first, grouped by contact. */
    @Synchronized
    fun byOwner(): Map<String, List<Story>> = all()
        .filter { !it.isMine && it.complete }
        .sortedBy { it.created }
        .groupBy { it.owner }

    @Synchronized
    fun get(owner: String, id: String): Story? = stories.firstOrNull { it.owner == owner && it.id == id }

    @Synchronized
    fun put(story: Story) {
        stories.removeAll { it.owner == story.owner && it.id == story.id }
        stories.add(story)
        save()
    }

    @Synchronized
    fun update(story: Story) {
        if (stories.none { it === story }) return
        save()
    }

    @Synchronized
    fun remove(owner: String, id: String): Story? {
        val story = get(owner, id) ?: return null
        stories.remove(story)
        deleteFiles(story)
        save()
        return story
    }

    /** Deletes every story of [owner], for example when they are blocked. */
    @Synchronized
    fun removeOwner(owner: String) {
        val gone = stories.filter { it.owner == owner }
        if (gone.isEmpty()) return
        gone.forEach { stories.remove(it); deleteFiles(it) }
        save()
    }

    @Synchronized
    fun purgeExpired(notify: Boolean = true) {
        val now = System.currentTimeMillis()
        // Parts of a story that never arrived.
        dir.listFiles()?.filter { it.isDirectory && it.name.endsWith(".parts") && now - it.lastModified() > PugStories.LIFETIME }
            ?.forEach { it.deleteRecursively() }
        val gone = stories.filter { it.isExpired(now) }
        if (gone.isEmpty()) return
        gone.forEach { stories.remove(it); deleteFiles(it) }
        saveFile()
        if (notify) changes.onNext(Unit)
    }

    private fun deleteFiles(story: Story) {
        mediaFile(story).delete()
        partsDir(story).deleteRecursively()
    }

    private fun save() {
        saveFile()
        changes.onNext(Unit)
    }

    private fun saveFile() {
        try {
            val a = JSONArray()
            stories.forEach { a.put(it.toJson()) }
            val tmp = File(dir, "index.json.tmp")
            tmp.writeText(a.toString())
            tmp.renameTo(index)
        } catch (e: Exception) {
            android.util.Log.w("PugStories", "Unable to save stories", e)
        }
    }

    companion object {
        private val stores = HashMap<String, StoryStore>()

        fun root(context: Context) = File(context.filesDir, "pug_stories")

        @Synchronized
        fun of(context: Context, accountId: String): StoryStore =
            stores.getOrPut(accountId) {
                StoryStore(File(root(context), accountId.filter { it.isLetterOrDigit() }))
            }

        /** Deletes expired stories of every account. */
        @Synchronized
        fun purgeAll(context: Context) {
            root(context).listFiles()?.filter { it.isDirectory }?.forEach { of(context, it.name).purgeExpired() }
        }
    }
}
