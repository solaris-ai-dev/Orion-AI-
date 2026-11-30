package com.localagent
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class RunInfo(val id: String, val label: String, val files: Int)

/** Espace de travail isolé : tout chemin sortant du dossier racine est refusé. */
class Workspace(rootDir: File) {
    private val root: File = rootDir.also { it.mkdirs() }.canonicalFile
    private var curRun: Pair<File, String>? = null

    private fun safe(path: String): File {
        val f = File(root, path).canonicalFile
        require(f.path == root.path || f.path.startsWith(root.path + File.separator)) { "Chemin hors de l'espace de travail" }
        return f
    }

    // ───── Historique : sauvegarde des fichiers avant chaque tâche de l'agent ─────

    fun beginRun(project: String, label: String) {
        val undo = File(safe(project), ".agent/undo")
        undo.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.dropLast(9)?.forEach { it.deleteRecursively() }
        curRun = File(undo, System.currentTimeMillis().toString()) to label.take(80).replace("\n", " ")
    }
    fun endRun() { curRun = null }

    private fun backup(f: File) {
        val (d, label) = curRun ?: return
        val rel = f.relativeTo(root).path
        if (rel.contains("/.agent/")) return
        val saved = File(d, "files/$rel"); val fresh = File(d, "new/$rel")
        if (saved.exists() || fresh.exists()) return
        if (f.exists()) { saved.parentFile?.mkdirs(); f.copyTo(saved) }
        else { fresh.parentFile?.mkdirs(); fresh.writeText("") }
        File(d, "label.txt").writeText(label)
    }

    fun lastRun(project: String): RunInfo? {
        val d = File(safe(project), ".agent/undo").listFiles()?.filter { it.isDirectory }?.maxByOrNull { it.name } ?: return null
        val n = listOf("files", "new").sumOf { sub -> File(d, sub).walkTopDown().count { it.isFile } }
        val label = File(d, "label.txt").takeIf { it.exists() }?.readText() ?: ""
        return RunInfo(d.name, label, n)
    }

    /** Remet les fichiers dans l'état d'avant la tâche `id`. */
    fun restoreRun(project: String, id: String): Int {
        require(id.isNotEmpty() && id.all { it.isDigit() })
        val d = File(safe(project), ".agent/undo/$id")
        val filesDir = File(d, "files"); val newDir = File(d, "new")
        var n = 0
        filesDir.walkTopDown().filter { it.isFile }.forEach { s ->
            val dst = File(root, s.relativeTo(filesDir).path)
            dst.parentFile?.mkdirs(); s.copyTo(dst, overwrite = true); n++
        }
        newDir.walkTopDown().filter { it.isFile }.forEach { s ->
            File(root, s.relativeTo(newDir).path).delete(); n++
        }
        d.deleteRecursively()
        return n
    }

    // ───── Fichiers ─────

    fun projects() = root.listFiles()?.filter { it.isDirectory }?.map { it.name }?.sorted() ?: emptyList()
    fun createProject(name: String): String {
        val n = name.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "projet" }
        safe(n).mkdirs(); return n
    }
    fun write(path: String, text: String) { safe(path).apply { backup(this); parentFile?.mkdirs(); writeText(text) } }
    fun writeBytes(path: String, b: ByteArray) { safe(path).apply { backup(this); parentFile?.mkdirs(); writeBytes(b) } }
    fun append(path: String, text: String) { safe(path).apply { parentFile?.mkdirs(); appendText(text + "\n") } }
    fun read(path: String) = safe(path).readText()
    fun readOrEmpty(path: String) = try { read(path) } catch (e: Exception) { "" }
    fun exists(path: String) = try { safe(path).exists() } catch (e: Exception) { false }
    fun rename(from: String, to: String): Boolean {
        val dst = safe(to)
        dst.parentFile?.mkdirs()
        return safe(from).renameTo(dst)
    }
    /** Liste les fichiers (le dossier interne .agent est masqué). */
    fun list(path: String = ""): List<String> = safe(path).walkTopDown()
        .filter { it.isFile }.map { it.relativeTo(root).path }
        .filter { !it.contains("/.agent/") }.sorted().toList()
    fun delete(path: String, confirmed: Boolean): Boolean { require(confirmed) { "Confirmation requise" }; return safe(path).deleteRecursively() }

    /** Supprime un fichier ou un dossier du projet en le sauvegardant pour « Annuler ». Retourne le nombre de fichiers. */
    fun deleteTracked(path: String): Int {
        val t = safe(path)
        val rel = t.relativeTo(root).path
        require(rel.contains("/") && !rel.contains(".agent")) { "Chemin protégé" }
        var n = 0
        t.walkTopDown().filter { it.isFile }.forEach { backup(it); n++ }
        t.deleteRecursively()
        return n
    }

    // ───── Export / import ─────

    /** Écrit le projet (sans .agent) dans un flux ZIP ; `only` limite à certains dossiers (ex. BP, RP). */
    fun zipProject(project: String, out: OutputStream, only: List<String>? = null) {
        val base = safe(project)
        ZipOutputStream(out).use { z ->
            base.walkTopDown()
                .filter { it.isFile && !it.path.contains("/.agent/") }
                .filter { f -> only == null || only.any { f.relativeTo(base).path.startsWith("$it/") } }
                .forEach { f ->
                    z.putNextEntry(ZipEntry(f.relativeTo(base).path))
                    f.inputStream().use { it.copyTo(z) }
                    z.closeEntry()
                }
        }
    }
    /** Copie un fichier de l'espace de travail vers un flux (export). */
    fun copyTo(path: String, out: OutputStream) { safe(path).inputStream().use { it.copyTo(out) } }

    /** Importe un ZIP / .mcaddon / .mcpack dans le projet (les .mcpack imbriqués sont dépaquetés). */
    fun importZip(project: String, input: InputStream): Int = unzip(input, safe(project))

    private fun unzip(input: InputStream, dest: File): Int {
        var n = 0
        ZipInputStream(input).use { z ->
            var e = z.nextEntry
            while (e != null) {
                val name = e.name.replace('\\', '/').trimStart('/')
                if (!e.isDirectory && name.isNotEmpty()) {
                    val bytes = z.readBytes()
                    if (name.lowercase().endsWith(".mcpack")) {
                        val sub = File(dest, name.substringBeforeLast('.')).canonicalFile
                        if (sub.path.startsWith(dest.canonicalPath)) n += unzip(bytes.inputStream(), sub)
                    } else {
                        val f = File(dest, name).canonicalFile
                        if (f.path.startsWith(dest.canonicalPath)) { f.parentFile?.mkdirs(); f.writeBytes(bytes); n++ }
                    }
                }
                e = z.nextEntry
            }
        }
        return n
    }
}
