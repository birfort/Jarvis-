package com.jarvis.app.data

import org.json.JSONArray
import org.json.JSONObject

class VaultEntry(val id: String, val name: String, val pkg: String, val secret: String)

object Vault {
    fun list(store: SecureStore): List<VaultEntry> {
        return try {
            val arr = JSONArray(store.vaultJson())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                VaultEntry(o.optString("id"), o.optString("name"), o.optString("pkg"), o.optString("secret"))
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun save(store: SecureStore, items: List<VaultEntry>): Boolean {
        val arr = JSONArray()
        for (e in items) {
            arr.put(JSONObject().put("id", e.id).put("name", e.name).put("pkg", e.pkg).put("secret", e.secret))
        }
        return store.setVaultJson(arr.toString())
    }

    fun add(store: SecureStore, name: String, pkg: String, secret: String): Boolean {
        if (name.isBlank() || secret.isEmpty()) return false
        val items = list(store).filter { !it.name.equals(name.trim(), ignoreCase = true) }.toMutableList()
        items.add(VaultEntry(System.currentTimeMillis().toString(), name.trim(), pkg.trim(), secret))
        return save(store, items)
    }

    fun remove(store: SecureStore, id: String): Boolean = save(store, list(store).filter { it.id != id })

    fun find(store: SecureStore, query: String): VaultEntry? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        val items = list(store)
        return items.firstOrNull { it.name.lowercase() == q }
            ?: items.firstOrNull { it.name.lowercase().contains(q) || q.contains(it.name.lowercase()) }
    }
}
