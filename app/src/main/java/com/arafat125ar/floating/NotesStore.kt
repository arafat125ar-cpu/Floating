package com.arafat125ar.floating

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Note(
    val id: Long,
    var title: String,
    var body: String,
    var updatedAt: Long
)

object NotesStore {
    const val MAX_NOTES = 5
    private const val PREFS = "floating_notes"
    private const val KEY_NOTES = "notes_json"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): MutableList<Note> {
        val result = ArrayList<Note>()
        val raw = prefs(context).getString(KEY_NOTES, null) ?: return result
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                if (result.size >= MAX_NOTES) break
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optLong("id", 0L)
                if (id <= 0L) continue
                result.add(
                    Note(
                        id = id,
                        title = obj.optString("title", ""),
                        body = obj.optString("body", ""),
                        updatedAt = obj.optLong("updatedAt", 0L)
                    )
                )
            }
        } catch (_: Throwable) {
            // Corrupt note file: start clean instead of crashing.
        }
        return result
    }

    fun save(context: Context, notes: List<Note>) {
        try {
            val arr = JSONArray()
            for (note in notes.take(MAX_NOTES)) {
                arr.put(
                    JSONObject()
                        .put("id", note.id)
                        .put("title", note.title)
                        .put("body", note.body)
                        .put("updatedAt", note.updatedAt)
                )
            }
            prefs(context).edit().putString(KEY_NOTES, arr.toString()).apply()
        } catch (t: Throwable) {
            CrashLogger.log(context, "NotesStore.save", t)
        }
    }
}
