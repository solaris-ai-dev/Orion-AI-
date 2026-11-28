package com.localagent
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/** Serveur HTTP local en lecture seule (127.0.0.1 uniquement), désactivé par défaut. */
object LocalServer {
    const val PORT = 8765
    @Volatile private var server: ServerSocket? = null
    fun isRunning() = server != null

    /** Démarre ou arrête le serveur ; retourne true s'il est actif ensuite. */
    fun toggle(ws: Workspace): Boolean {
        val s = server
        if (s != null) { try { s.close() } catch (_: Exception) {}; server = null; return false }
        return try {
            val ns = ServerSocket(PORT, 5, InetAddress.getByName("127.0.0.1"))
            server = ns
            thread(isDaemon = true) {
                while (!ns.isClosed) { try { serve(ns.accept(), ws) } catch (_: Exception) {} }
            }
            true
        } catch (e: Exception) { false }
    }

    private fun serve(c: Socket, ws: Workspace) {
        c.use { sock ->
            sock.soTimeout = 5000
            val reader = sock.getInputStream().bufferedReader()
            val first = reader.readLine() ?: return
            while (true) { val l = reader.readLine() ?: break; if (l.isEmpty()) break }
            val parts = first.split(" ")
            val raw = if (parts.size >= 2 && parts[0] == "GET") parts[1].substringBefore("?") else ""
            val (code, type, body) = route(URLDecoder.decode(raw, "UTF-8"), ws)
            val bytes = body.toByteArray(Charsets.UTF_8)
            val status = if (code == 200) "200 OK" else "404 Not Found"
            val head = "HTTP/1.1 $status\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\nX-Content-Type-Options: nosniff\r\n\r\n"
            sock.getOutputStream().apply { write(head.toByteArray()); write(bytes); flush() }
        }
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun html(body: String) =
        "<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'><body style='font-family:sans-serif;background:#000;color:#eee;padding:16px'>" + body

    private fun route(path: String, ws: Workspace): Triple<Int, String, String> {
        val projects = ws.projects()
        val link = "style='color:#b08cff'"
        return when {
            path.isEmpty() || path == "/" -> Triple(200, "text/html",
                html("<h2>LocalAgent</h2>" + projects.joinToString("") { "<p><a $link href='/p/${esc(it)}'>${esc(it)}</a></p>" }))
            path == "/api/projects" -> Triple(200, "application/json", projects.joinToString(",", "[", "]") { "\"$it\"" })
            path.startsWith("/p/") -> {
                val p = path.removePrefix("/p/")
                if (p !in projects) Triple(404, "text/plain", "introuvable")
                else Triple(200, "text/html", html("<h3>${esc(p)}</h3>" +
                    ws.list(p).joinToString("") { f -> "<div><a $link href='/f/${esc(f)}'>${esc(f.substringAfter("/"))}</a></div>" }))
            }
            path.startsWith("/f/") -> {
                val f = path.removePrefix("/f/")
                val p = f.substringBefore("/")
                if (p !in projects || f.contains("/.agent")) Triple(404, "text/plain", "introuvable")
                else if (f.endsWith(".png") || f.endsWith(".ogg")) Triple(200, "text/plain", "(fichier binaire)")
                else Triple(200, "text/plain", ws.readOrEmpty(f))
            }
            else -> Triple(404, "text/plain", "introuvable")
        }
    }
}
