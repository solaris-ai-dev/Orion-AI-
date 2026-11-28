package com.localagent
import org.json.JSONArray
import org.json.JSONObject

/** Sauvegarde la conversation de chaque projet dans <projet>/.agent/chat.json. */
object ChatStore {
    fun save(ws: Workspace, project: String, chat: List<Msg>) {
        val a = JSONArray()
        chat.takeLast(80).forEach { a.put(JSONObject().put("r", it.role).put("t", it.text)) }
        try { ws.write("$project/.agent/chat.json", a.toString()) } catch (_: Exception) {}
    }

    fun load(ws: Workspace, project: String): List<Msg> = try {
        val a = JSONArray(ws.readOrEmpty("$project/.agent/chat.json"))
        (0 until a.length()).map { val o = a.getJSONObject(it); Msg(o.getString("r"), o.getString("t")) }
    } catch (e: Exception) { emptyList() }
}
