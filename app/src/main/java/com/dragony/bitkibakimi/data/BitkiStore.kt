package com.dragony.bitkibakimi.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.UUID

/**
 * All plants, kept as one JSON file in the app's private storage (filesDir/bitki_plants.json),
 * on the phone only. Photos live in [BitkiPhotos]. Listeners are told on the main thread.
 * Every change also re-plans the daily reminder alarm (through [onChanged], set by App).
 */
object BitkiStore {

    fun interface Listener {
        fun onPlantsChanged()
    }

    private const val FILE = "bitki_plants.json"
    const val BACKUP_FORMAT = "bitki-bakimi"
    private const val BACKUP_VERSION = 1
    private const val MAX_HISTORY = 400

    @Volatile
    private var cache: List<BitkiPlant>? = null
    private val listeners = mutableSetOf<Listener>()
    private val main = Handler(Looper.getMainLooper())

    /** Called (on the writing thread) after every change. App sets it to re-plan reminders. */
    @Volatile
    var onChanged: ((Context) -> Unit)? = null

    fun addListener(l: Listener) { synchronized(listeners) { listeners += l } }
    fun removeListener(l: Listener) { synchronized(listeners) { listeners -= l } }

    private fun notifyChanged(ctx: Context) {
        val copy = synchronized(listeners) { listeners.toList() }
        main.post { copy.forEach { it.onPlantsChanged() } }
        try { onChanged?.invoke(ctx.applicationContext) } catch (e: Exception) { }
    }

    private fun file(ctx: Context) = File(ctx.filesDir, FILE)

    /** Every plant, sorted by name. */
    @Synchronized
    fun all(ctx: Context): List<BitkiPlant> {
        cache?.let { return it }
        val f = file(ctx)
        val list = if (!f.isFile) emptyList() else try {
            fromJsonArray(JSONArray(f.readText(Charsets.UTF_8)))
        } catch (e: Exception) {
            emptyList()
        }
        cache = sorted(list)
        return cache!!
    }

    fun get(ctx: Context, id: String): BitkiPlant? = all(ctx).firstOrNull { it.id == id }

    fun newId(): String = "p_" + UUID.randomUUID().toString().replace("-", "").take(12)

    private fun newCareId(): String = "c_" + UUID.randomUUID().toString().replace("-", "").take(10)

    /** Room names in use, most used first (for suggestions and the room filter). */
    fun rooms(ctx: Context): List<String> =
        all(ctx).map { it.room.trim() }.filter { it.isNotBlank() }
            .groupingBy { it }.eachCount().entries
            .sortedWith(compareBy<Map.Entry<String, Int>>({ -it.value }, { it.key.lowercase() }))
            .map { it.key }

    /** Adds or replaces (same id). Sets updatedAt, keeps createdAt and history. Deletes the old photo if it changed. */
    @Synchronized
    fun save(ctx: Context, p: BitkiPlant) {
        val old = get(ctx, p.id)
        if (old != null && old.photo.isNotBlank() && old.photo != p.photo) BitkiPhotos.delete(ctx, old.photo)
        val saved = p.copy(
            name = p.name.trim().take(80),
            species = p.species.trim().take(80),
            room = p.room.trim().take(40),
            waterEvery = p.waterEvery.coerceIn(0, 365),
            feedEvery = p.feedEvery.coerceIn(0, 365),
            updatedAt = System.currentTimeMillis(),
            createdAt = old?.createdAt ?: p.createdAt,
            history = old?.history ?: p.history,
        )
        write(ctx, all(ctx).filter { it.id != p.id } + saved)
    }

    @Synchronized
    fun delete(ctx: Context, id: String) {
        get(ctx, id)?.let { if (it.photo.isNotBlank()) BitkiPhotos.delete(ctx, it.photo) }
        write(ctx, all(ctx).filter { it.id != id })
    }

    /**
     * Logs a care for a plant ("Watered" in one tap). For WATER / FEED it also moves the plant's
     * last date to [at]. Returns the new entry (keep it for Undo), or null when the plant is gone.
     */
    @Synchronized
    fun logCare(ctx: Context, plantId: String, type: BitkiCareType, note: String = "", at: Long = System.currentTimeMillis()): BitkiCare? {
        val p = get(ctx, plantId) ?: return null
        val prev = when (type) {
            BitkiCareType.WATER -> p.lastWatered
            BitkiCareType.FEED -> p.lastFed
            else -> 0L
        }
        val care = BitkiCare(newCareId(), type, at, note.trim().take(500), prev)
        val history = (listOf(care) + p.history).sortedByDescending { it.at }.take(MAX_HISTORY)
        val updated = when (type) {
            BitkiCareType.WATER -> p.copy(lastWatered = maxOf(at, p.lastWatered), history = history)
            BitkiCareType.FEED -> p.copy(lastFed = maxOf(at, p.lastFed), history = history)
            else -> p.copy(history = history)
        }
        write(ctx, all(ctx).map { if (it.id == plantId) updated else it })
        return care
    }

    /** Logs the same care for several plants at once ("Water all"). Returns plantId -> entry. */
    @Synchronized
    fun logCareMany(ctx: Context, plantIds: Collection<String>, type: BitkiCareType): Map<String, BitkiCare> {
        val out = LinkedHashMap<String, BitkiCare>()
        for (id in plantIds) logCare(ctx, id, type)?.let { out[id] = it }
        return out
    }

    /**
     * Removes a history entry (Undo, or deleting a wrong entry). For WATER / FEED the last date
     * becomes the newest remaining entry of that type, or the value from before this entry.
     */
    @Synchronized
    fun removeCare(ctx: Context, plantId: String, careId: String) {
        val p = get(ctx, plantId) ?: return
        val entry = p.history.firstOrNull { it.id == careId } ?: return
        val history = p.history.filter { it.id != careId }
        fun lastOf(t: BitkiCareType, current: Long): Long {
            // Only recompute when this entry is what set the current date.
            if (entry.type != t || current != entry.at) return current
            val newest = history.filter { it.type == t }.maxOfOrNull { it.at } ?: 0L
            val before = if (entry.prev < entry.at) entry.prev else 0L
            return maxOf(newest, before)
        }
        val updated = p.copy(
            history = history,
            lastWatered = lastOf(BitkiCareType.WATER, p.lastWatered),
            lastFed = lastOf(BitkiCareType.FEED, p.lastFed),
        )
        write(ctx, all(ctx).map { if (it.id == plantId) updated else it })
    }

    @Synchronized
    fun clearAll(ctx: Context) {
        BitkiPhotos.deleteAll(ctx)
        write(ctx, emptyList())
    }

    /** Lower-case, Turkish dotted/dotless i folded, accents removed: for search. */
    fun fold(s: String): String {
        val lower = s.replace('İ', 'i').replace('I', 'ı').lowercase()
            .replace('ı', 'i').replace('ğ', 'g').replace('ü', 'u').replace('ş', 's').replace('ö', 'o').replace('ç', 'c')
        return Normalizer.normalize(lower, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
    }

    /** Plants whose name, species, room or note contain every word of [query]. [extra] adds e.g. the preset's name. */
    fun search(list: List<BitkiPlant>, query: String, extra: (BitkiPlant) -> String = { "" }): List<BitkiPlant> {
        val words = fold(query).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return list
        return list.filter { p ->
            val hay = fold(p.name + " " + p.species + " " + p.room + " " + p.note + " " + extra(p))
            words.all { hay.contains(it) }
        }
    }

    fun sorted(list: List<BitkiPlant>): List<BitkiPlant> = list.sortedBy { fold(it.name) }

    @Synchronized
    private fun write(ctx: Context, list: List<BitkiPlant>) {
        cache = sorted(list)
        writeFile(ctx, list)
        notifyChanged(ctx)
    }

    private fun writeFile(ctx: Context, list: List<BitkiPlant>) {
        val f = file(ctx)
        val tmp = File(f.parentFile, "$FILE.tmp")
        tmp.writeText(toJsonArray(list).toString(), Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmp.delete()
        }
    }

    /* ---------------- Backup ---------------- */

    /** A backup with every plant, its history and its photo (base64). Call off the main thread. */
    fun exportJson(ctx: Context, withPhotos: Boolean = true): String {
        val arr = JSONArray()
        all(ctx).forEach { p ->
            val o = toJson(p)
            if (withPhotos && p.photo.isNotBlank()) BitkiPhotos.toBase64(ctx, p.photo)?.let { o.put("photoData", it) }
            o.remove("photo")
            arr.put(o)
        }
        return JSONObject()
            .put("format", BACKUP_FORMAT)
            .put("version", BACKUP_VERSION)
            .put("exportedAt", System.currentTimeMillis())
            .put("plants", arr)
            .toString()
    }

    /**
     * Restores a backup made by [exportJson]: plants with the same id are replaced, the rest are
     * added. Returns how many plants were read, or -1 when the text is not a backup.
     */
    @Synchronized
    fun importJson(ctx: Context, text: String): Int {
        val root = try { JSONObject(text) } catch (e: Exception) { return -1 }
        if (root.optString("format") != BACKUP_FORMAT) return -1
        val arr = root.optJSONArray("plants") ?: return -1
        val read = mutableListOf<BitkiPlant>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            var p = fromJson(o) ?: continue
            val data = o.optString("photoData", "")
            p = p.copy(photo = if (data.isNotBlank()) BitkiPhotos.fromBase64(ctx, data, p.id) ?: "" else "")
            read += p
        }
        val ids = read.map { it.id }.toSet()
        all(ctx).filter { it.id in ids && it.photo.isNotBlank() }.forEach { BitkiPhotos.delete(ctx, it.photo) }
        write(ctx, all(ctx).filter { it.id !in ids } + read)
        return read.size
    }

    /* ---------------- JSON ---------------- */

    private fun toJsonArray(list: List<BitkiPlant>): JSONArray = JSONArray().apply { list.forEach { put(toJson(it)) } }

    private fun fromJsonArray(a: JSONArray): List<BitkiPlant> =
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { fromJson(it) } }

    private fun careToJson(c: BitkiCare): JSONObject = JSONObject()
        .put("id", c.id).put("type", c.type.key).put("at", c.at).put("note", c.note).put("prev", c.prev)

    private fun careFromJson(o: JSONObject): BitkiCare? {
        val id = o.optString("id", "").ifBlank { return null }
        val at = o.optLong("at", 0L).takeIf { it > 0L } ?: return null
        return BitkiCare(id.take(40), BitkiCareType.of(o.optString("type")), at, o.optString("note", "").take(500), o.optLong("prev", 0L))
    }

    private fun toJson(p: BitkiPlant): JSONObject = JSONObject()
        .put("id", p.id)
        .put("name", p.name)
        .put("species", p.species)
        .put("preset", p.presetKey)
        .put("room", p.room)
        .put("photo", p.photo)
        .put("emoji", p.emoji)
        .put("waterEvery", p.waterEvery)
        .put("feedEvery", p.feedEvery)
        .put("lastWatered", p.lastWatered)
        .put("lastFed", p.lastFed)
        .put("light", p.light.key)
        .put("remind", p.remind)
        .put("note", p.note)
        .put("createdAt", p.createdAt)
        .put("updatedAt", p.updatedAt)
        .put("history", JSONArray().apply { p.history.forEach { put(careToJson(it)) } })

    private fun fromJson(o: JSONObject): BitkiPlant? {
        val id = o.optString("id", "").ifBlank { return null }
        val name = o.optString("name", "").trim().ifBlank { return null }
        val h = o.optJSONArray("history")
        val history = if (h == null) emptyList() else
            (0 until h.length()).mapNotNull { i -> h.optJSONObject(i)?.let { careFromJson(it) } }
                .sortedByDescending { it.at }.take(MAX_HISTORY)
        return BitkiPlant(
            id = id.take(64),
            name = name.take(80),
            species = o.optString("species", "").take(80),
            presetKey = o.optString("preset", "").takeIf { BitkiPresets.of(it) != null } ?: "",
            room = o.optString("room", "").take(40),
            photo = o.optString("photo", ""),
            emoji = o.optString("emoji", "🪴").ifBlank { "🪴" }.take(8),
            waterEvery = o.optInt("waterEvery", 7).coerceIn(0, 365),
            feedEvery = o.optInt("feedEvery", 0).coerceIn(0, 365),
            lastWatered = o.optLong("lastWatered", 0L).coerceAtLeast(0L),
            lastFed = o.optLong("lastFed", 0L).coerceAtLeast(0L),
            light = BitkiLight.of(o.optString("light")),
            remind = o.optBoolean("remind", true),
            note = o.optString("note", "").take(5000),
            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
            updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
            history = history,
        )
    }
}
