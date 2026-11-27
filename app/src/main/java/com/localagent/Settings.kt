package com.localagent
import android.content.Context

class AppPrefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var model: String
        get() = p.getString("model", Models.default.id) ?: Models.default.id
        set(v) { p.edit().putString("model", v).apply() }
    var project: String?
        get() = p.getString("project", null)
        set(v) { p.edit().putString("project", v).apply() }
    var threads: Int
        get() = p.getInt("threads", 3)
        set(v) { p.edit().putInt("threads", v).apply() }
    var nCtx: Int
        get() = p.getInt("nctx", 4096)
        set(v) { p.edit().putInt("nctx", v).apply() }
    var maxTokens: Int
        get() = p.getInt("maxtok", 512)
        set(v) { p.edit().putInt("maxtok", v).apply() }
}
