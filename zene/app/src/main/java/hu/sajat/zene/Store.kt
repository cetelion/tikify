package hu.sajat.zene

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Item(val type: String, val uri: String, val title: String) // type: "spotify" | "tiktok"

class PlaylistStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("lists", Context.MODE_PRIVATE)

    fun all(): Map<String, List<Item>> {
        val o = JSONObject(sp.getString("d", "{}")!!)
        return o.keys().asSequence().associateWith { k ->
            val a = o.getJSONArray(k)
            (0 until a.length()).map { i ->
                a.getJSONObject(i).let { Item(it.getString("t"), it.getString("u"), it.getString("n")) }
            }
        }
    }

    private fun save(m: Map<String, List<Item>>) {
        val o = JSONObject()
        m.forEach { (k, v) ->
            o.put(k, JSONArray(v.map { JSONObject().put("t", it.type).put("u", it.uri).put("n", it.title) }))
        }
        sp.edit().putString("d", o.toString()).apply()
    }

    fun create(name: String) { val m = all().toMutableMap(); m.putIfAbsent(name, emptyList()); save(m) }
    fun add(name: String, item: Item) { val m = all().toMutableMap(); m[name] = (m[name] ?: emptyList()) + item; save(m) }
    fun remove(name: String, idx: Int) {
        val m = all().toMutableMap(); m[name] = m[name].orEmpty().filterIndexed { i, _ -> i != idx }; save(m)
    }
    fun delete(name: String) { val m = all().toMutableMap(); m.remove(name); save(m) }
}
