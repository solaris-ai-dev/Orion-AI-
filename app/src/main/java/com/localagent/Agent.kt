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
Tu reçois ensuite le résultat de chaque action. Quand la tâche est finie, réponds sans balise avec un résumé court."""

    fun run(project: String, task: String, log: (String) -> Unit, stream: (String) -> Unit) {
        cancelled = false
        val convo = StringBuilder("<|im_start|>system\n$system\nProjet : $project<|im_end|>\n<|im_start|>user\n$task<|im_end|>\n")
        for (step in 1..5) {
            if (cancelled) { log("Arrêté par l'utilisateur"); return }
            stream("\n— étape $step —\n")
            val out = StringBuilder()
            engine.generate(convo.toString() + "<|im_start|>assistant\n", 512) { out.append(it); stream(it) }
            if (out.isBlank()) { log("Réponse vide ou contexte plein"); return }
            convo.append("<|im_start|>assistant\n$out<|im_end|>\n")
            val results = execute(project, out.toString(), log)
            if (results.isEmpty()) { log("Terminé"); return }
            convo.append("<|im_start|>user\nRésultats :\n$results<|im_end|>\n")
        }
        log("Limite de 5 étapes atteinte")
    }

    private fun execute(project: String, text: String, log: (String) -> Unit): String {
        val sb = StringBuilder()
        Regex("""<write path="([^"]+)">(.*?)</write>""", RegexOption.DOT_MATCHES_ALL).findAll(text).forEach { m ->
            val rel = m.groupValues[1].trimStart('/')
            val r = try { ws.write("$project/$rel", m.groupValues[2].trim('\n')); verify("$project/$rel") }
                    catch (e: Exception) { "ERREUR : ${e.message}" }
            log("écrit $rel : $r"); sb.append("write $rel : $r\n")
        }
        Regex("""<read path="([^"]+)"\s*/>""").findAll(text).forEach { m ->
            val rel = m.groupValues[1].trimStart('/')
            val r = try { ws.read("$project/$rel").take(800) } catch (e: Exception) { "ERREUR : ${e.message}" }
            log("lu $rel"); sb.append("read $rel :\n$r\n")
        }
        if (text.contains("<list/>")) {
            val l = ws.list(project).joinToString("\n") { it.removePrefix("$project/") }
            log("liste des fichiers"); sb.append("list :\n$l\n")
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
