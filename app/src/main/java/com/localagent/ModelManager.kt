package com.localagent
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ModelInfo(val id: String, val name: String, val file: String, val url: String,
                     val sizeMb: Int, val ramMb: Int, val note: String)

object Models {
    val all = listOf(
        ModelInfo("coder3", "Qwen2.5-Coder 3B (Q4_K_M)", "qwen2.5-coder-3b-instruct-q4_k_m.gguf",
            "https://huggingface.co/Qwen/Qwen2.5-Coder-3B-Instruct-GGUF/resolve/main/qwen2.5-coder-3b-instruct-q4_k_m.gguf",
            2000, 2400, "Le plus puissant pour ~2,5 Go de RAM · contexte limité à 2048 · environ 2× plus lent que le 1.5B"),
        ModelInfo("coder15", "Qwen2.5-Coder 1.5B (Q4_K_M)", "qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
            "https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF/resolve/main/qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
            1120, 1800, "Bon compromis qualité / vitesse"),
        ModelInfo("coder05", "Qwen2.5-Coder 0.5B (Q4_K_M)", "qwen2.5-coder-0.5b-instruct-q4_k_m.gguf",
            "https://huggingface.co/Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF/resolve/main/qwen2.5-coder-0.5b-instruct-q4_k_m.gguf",
            400, 800, "Environ 3 fois plus rapide que le 1.5B, pour les petites tâches"),
        ModelInfo("q05", "Qwen2.5 0.5B (Q4_K_M)", "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
            400, 800, "Généraliste très léger")
    )
    val default = all[0]
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: default
}

class ModelManager(filesDir: File) {
    private val dir = File(filesDir, "models").apply { mkdirs() }
    fun file(m: ModelInfo) = File(dir, m.file)
    fun exists(m: ModelInfo) = file(m).exists()
    fun delete(m: ModelInfo) { file(m).delete(); File(dir, m.file + ".part").delete() }

    /** Retourne null si OK, sinon un message d'erreur. Reprend un téléchargement partiel. */
    fun download(m: ModelInfo, onProgress: (Int) -> Unit): String? = try {
        val part = File(dir, m.file + ".part")
        val have = if (part.exists()) part.length() else 0L
        val c = URL(m.url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 30000
        if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
        c.connect()
        val resumed = c.responseCode == 206
        if (c.responseCode != 200 && !resumed) "Erreur HTTP ${c.responseCode}" else {
            val total = c.contentLengthLong + (if (resumed) have else 0L)
            var done = if (resumed) have else 0L
            c.inputStream.use { inp ->
                java.io.FileOutputStream(part, resumed).use { out ->
                    val buf = ByteArray(64 * 1024); var n: Int; var last = -1
                    while (inp.read(buf).also { n = it } > 0) {
                        out.write(buf, 0, n); done += n
                        val p = if (total > 0) (done * 100 / total).toInt() else 0
                        if (p != last) { last = p; onProgress(p) }
                    }
                }
            }
            if (part.renameTo(file(m))) null else "Impossible de finaliser le fichier"
        }
    } catch (e: Exception) { "Erreur : ${e.message} (relance pour reprendre)" }
}
