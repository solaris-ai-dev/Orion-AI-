package com.localagent
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class ModelManager(filesDir: File) {
    companion object {
        const val NAME = "Qwen2.5 0.5B Instruct (Q4_K_M)"
        const val SIZE_MB = 400
        const val FILE = "qwen2.5-0.5b-instruct-q4_k_m.gguf"
        const val URL_STR = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/$FILE"
    }
    private val dir = File(filesDir, "models").apply { mkdirs() }
    fun file() = File(dir, FILE)
    fun exists() = file().exists()
    fun delete() = file().delete()

    /** Retourne null si OK, sinon un message d'erreur. Reprend un téléchargement partiel. */
    fun download(onProgress: (Int) -> Unit): String? = try {
        val part = File(dir, "$FILE.part")
        val have = if (part.exists()) part.length() else 0L
        val c = URL(URL_STR).openConnection() as HttpURLConnection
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
            if (part.renameTo(file())) null else "Impossible de finaliser le fichier"
        }
    } catch (e: Exception) { "Erreur : ${e.message} (relance pour reprendre)" }
}
