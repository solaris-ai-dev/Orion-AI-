package com.localagent
import java.io.File

/** Espace de travail isolé : tout chemin sortant du dossier racine est refusé. */
class Workspace(private val root: File) {
    init { root.mkdirs() }
    private fun safe(path: String): File {
        val f = File(root, path).canonicalFile
        require(f.path.startsWith(root.canonicalPath)) { "Chemin hors de l'espace de travail" }
        return f
    }
    fun projects() = root.listFiles()?.filter { it.isDirectory }?.map { it.name }?.sorted() ?: emptyList()
    fun createProject(name: String) { safe(name.replace(Regex("[^A-Za-z0-9_-]"), "_")).mkdirs() }
    fun write(path: String, text: String) { safe(path).apply { parentFile?.mkdirs(); writeText(text) } }
    fun append(path: String, text: String) { safe(path).apply { parentFile?.mkdirs(); appendText(text + "\n") } }
    fun read(path: String) = safe(path).readText()
    fun readOrEmpty(path: String) = try { read(path) } catch (e: Exception) { "" }
    fun rename(from: String, to: String) = safe(from).renameTo(safe(to))
    /** Liste les fichiers (le dossier interne .agent est masqué). */
    fun list(path: String = ""): List<String> = safe(path).walkTopDown()
        .filter { it.isFile }.map { it.relativeTo(root).path }
        .filter { !it.contains("/.agent/") }.sorted().toList()
    fun delete(path: String, confirmed: Boolean): Boolean { require(confirmed) { "Confirmation requise" }; return safe(path).deleteRecursively() }
}
