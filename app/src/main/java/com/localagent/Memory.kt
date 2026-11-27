package com.localagent

/** Mémoire d'un projet, stockée dans <projet>/.agent/ (instructions, notes, historique, type). */
class ProjectMemory(private val ws: Workspace, project: String) {
    private val dir = "$project/.agent"
    fun instructions() = ws.readOrEmpty("$dir/instructions.md")
    fun setInstructions(t: String) = ws.write("$dir/instructions.md", t)
    fun notes() = ws.readOrEmpty("$dir/memory.md")
    fun addNote(n: String) = ws.append("$dir/memory.md", "- " + n.trim().replace("\n", " "))
    fun history() = ws.readOrEmpty("$dir/history.md")
    fun addHistory(task: String, result: String) =
        ws.append("$dir/history.md", "- " + task.take(120).replace("\n", " ") + " → " + result)

    /** Métadonnées du projet (type=addon|general, namespace=...). */
    fun meta(): Map<String, String> = ws.readOrEmpty("$dir/project.txt").lines().mapNotNull { l ->
        l.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() }
    }.toMap()
    fun setMeta(k: String, v: String) {
        val m = meta().toMutableMap(); m[k] = v
        ws.write("$dir/project.txt", m.entries.joinToString("\n") { "${it.key}=${it.value}" })
    }

    /** Texte injecté dans le prompt de l'agent (borné pour économiser le contexte). */
    fun context(): String {
        val sb = StringBuilder()
        val i = instructions().trim()
        if (i.isNotEmpty()) sb.append("Instructions du projet :\n").append(i.take(1200)).append("\n")
        val n = notes().trim()
        if (n.isNotEmpty()) sb.append("Mémoire du projet :\n").append(n.takeLast(1000)).append("\n")
        val h = history().lines().filter { it.isNotBlank() }.takeLast(3)
        if (h.isNotEmpty()) sb.append("Dernières tâches :\n").append(h.joinToString("\n")).append("\n")
        return sb.toString()
    }
}
