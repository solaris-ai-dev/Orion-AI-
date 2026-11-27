package com.localagent
import org.json.JSONTokener

class Agent(private val engine: LlamaEngine, private val ws: Workspace) {
    @Volatile private var cancelled = false
    fun stop() { cancelled = true; engine.stop() }

    private val system = """Tu es un agent de programmation. Tu travailles dans un projet.
Pour agir, écris ces balises exactes :
<write path="dossier/fichier.ext">contenu complet du fichier</write> : crée ou remplace un fichier
<read path="fichier.ext"/> : lit un fichier
<list/> : liste les fichiers
<remember>information utile à retenir pour plus tard</remember> : mémorise une information durable sur le projet
Tu reçois ensuite le résultat de chaque action. Quand la tâche est finie, réponds sans balise d'action avec un résumé court."""

    fun run(project: String, task: String, maxTokens: Int,
            onAction: (String) -> Unit, onText: (String) -> Unit, onProgress: (String) -> Unit) {
        cancelled = false
        val mem = ProjectMemory(ws, project)
        val written = mutableListOf<String>()
        val convo = StringBuilder("<|im_start|>system\n$system\nProjet : $project\n${mem.context()}<|im_end|>\n<|im_start|>user\n$task<|im_end|>\n")
        var status = "limite d'étapes atteinte"
        for (step in 1..6) {
            if (cancelled) { status = "arrêté"; break }
            val out = StringBuilder()
            engine.generate(convo.toString() + "<|im_start|>assistant\n", maxTokens) {
                out.append(it); onProgress("Étape $step : ${out.length} caractères générés…")
            }
            if (cancelled) { status = "arrêté"; break }
            if (out.isBlank()) { onAction("Réponse vide ou contexte plein"); status = "contexte plein"; break }
            val text = out.toString()
            convo.append("<|im_start|>assistant\n$text<|im_end|>\n")
            val shown = clean(text)
            if (shown.isNotBlank()) onText(shown)
            val results = execute(project, text, mem, written, onAction)
            if (results.isEmpty()) { status = "terminé"; break }
            convo.append("<|im_start|>user\nRésultats :\n$results<|im_end|>\n")
        }
        onProgress("")
        if (cancelled) onAction("Arrêté par l'utilisateur")
        mem.addHistory(task, status + (if (written.isNotEmpty()) " — fichiers : " + written.distinct().joinToString(", ") else ""))
    }

    private fun clean(t: String) = t
        .replace(Regex("""<write path="[^"]+">.*?(</write>|$)""", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("""<remember>.*?</remember>""", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("""<read path="[^"]+"\s*/>|<list/>"""), "")
        .trim()

    private fun execute(project: String, text: String, mem: ProjectMemory,
                        written: MutableList<String>, onAction: (String) -> Unit): String {
        val sb = StringBuilder()
        Regex("""<write path="([^"]+)">(.*?)</write>""", RegexOption.DOT_MATCHES_ALL).findAll(text).forEach { m ->
            val rel = m.groupValues[1].trimStart('/')
            val r = try { ws.write("$project/$rel", m.groupValues[2].trim('\n')); verify("$project/$rel") }
                    catch (e: Exception) { "ERREUR : ${e.message}" }
            if (r.startsWith("OK")) written.add(rel)
            onAction("📄 $rel : $r"); sb.append("write $rel : $r\n")
        }
        val opened = Regex("<write path=").findAll(text).count()
        val closed = Regex("</write>").findAll(text).count()
        if (opened > closed) {
            onAction("⚠ réponse tronquée : un fichier n'a pas été écrit")
            sb.append("ERREUR : balise <write> non fermée (réponse tronquée). Refais avec un fichier plus court.\n")
        }
        Regex("""<read path="([^"]+)"\s*/>""").findAll(text).forEach { m ->
            val rel = m.groupValues[1].trimStart('/')
            val r = try { ws.read("$project/$rel").take(800) } catch (e: Exception) { "ERREUR : ${e.message}" }
            onAction("👁 lu $rel"); sb.append("read $rel :\n$r\n")
        }
        if (text.contains("<list/>")) {
            val l = ws.list(project).joinToString("\n") { it.removePrefix("$project/") }
            onAction("📂 liste des fichiers"); sb.append("list :\n$l\n")
        }
        Regex("""<remember>(.*?)</remember>""", RegexOption.DOT_MATCHES_ALL).findAll(text).forEach { m ->
            mem.addNote(m.groupValues[1]); onAction("🧠 mémorisé : ${m.groupValues[1].trim().take(80)}")
        }
        return sb.toString()
    }

    /** Vérification simple : le fichier existe ; un .json doit être valide. */
    private fun verify(path: String): String {
        val t = ws.read(path)
        if (t.isBlank()) return "ERREUR : fichier vide"
        if (path.endsWith(".json")) try { JSONTokener(t).nextValue() } catch (e: Exception) { return "ERREUR : JSON invalide (${e.message})" }
        return "OK (${t.length} caractères)"
    }
}
