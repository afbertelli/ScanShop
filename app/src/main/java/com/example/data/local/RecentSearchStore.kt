package com.example.data.local

import android.content.Context
import org.json.JSONArray

/**
 * Lightweight on-device persistence for recent searches (up to 8 unique queries).
 * Stored in SharedPreferences to avoid altering the Room Favorites schema.
 */
class RecentSearchStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): List<String> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun record(query: String): List<String> {
        val cleaned = query.trim().take(80)
        if (cleaned.isEmpty()) return load()
        val updated = buildList {
            add(cleaned)
            load().forEach { existing ->
                if (!existing.equals(cleaned, ignoreCase = true) && size < MAX_ITEMS) {
                    add(existing)
                }
            }
        }
        save(updated)
        return updated
    }

    fun remove(query: String): List<String> {
        val updated = load().filterNot { it.equals(query, ignoreCase = true) }
        save(updated)
        return updated
    }

    fun clear(): List<String> {
        prefs.edit().remove(KEY_HISTORY).apply()
        return emptyList()
    }

    private fun save(items: List<String>) {
        val arr = JSONArray()
        items.take(MAX_ITEMS).forEach { arr.put(it) }
        prefs.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "scanshop_recent_searches"
        private const val KEY_HISTORY = "history_v1"
        private const val MAX_ITEMS = 8
    }
}
