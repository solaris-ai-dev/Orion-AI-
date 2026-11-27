package com.localagent
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Espace de travail isolé : tout chemin sortant du dossier racine est refusé. */
class Workspace(private val root: File) {
    init { root.mkdirs() }
    private fun safe(path: String): File {
        val f = File(root, path).canonicalFile
        require(f.path.startsWith(root.canonicalPath)) { "Chemin hors de l'espace de travail" }
        return f
    }
    fun projects() = root.listFiles()?.filter { it.isDirectory }?.map { it.name }?.sorted() ?: emptyList()
    fun createProject(name: String): String {
        val n = name.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "projet" }
        safe(n).mkdirs(); return n
    }
    fun write(path: String, text: String) { safe(path).apply { parentFile?.mkdirs(); writeText(text) } }
    fun writeBytes(path: String, b: ByteArray) { safe(path).apply { parentFile?.mkdirs(); writeBytes(b) } }
    fun append(path: String, text: String) { safe(path).apply { parentFile?.mkdirs(); appendText(text + "\n") } }
    fun read(path: String) = safe(path).readText()
    fun readOrEmpty(path: String) = try { read(path) } catch (e: Exception) { "" }
    fun exists(path: String) = try { safe(path).exists() } catch (e: Exception) { false }
    fun rename(from: String, to: String) = safe(to).let { it.parentFile?.mkdirs(); safe(from).renameTo(it) }
    /** Liste les fichiers (le dossier interne .agent est masqué). */
    fun list(path: String = ""): List<String> = safe(path).walkTopDown()
        .filter { it.isFile }.map { it.relativeTo(root).path }
        .filter { !it.contains("/.agent/") }.sorted().toList()
    fun delete(path: String, confirmed: Boolean): Boolean { require(confirmed) { "Confirmation requise" }; return safe(path).deleteRecursively() }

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
