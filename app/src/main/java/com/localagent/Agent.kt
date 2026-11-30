package com.localagent
import org.json.JSONTokener

class Agent(private val engine: LlamaEngine, private val ws: Workspace, private val prefs: AppPrefs) {
    @Volatile private var cancelled = false
    private var changed = false
    private var followUp = false
    fun stop() { cancelled = true; engine.stop() }

    private val base = """Tu es LocalAgent, assistant de programmation qui agit sur les fichiers du projet. Français, concis, sans excuses ni refus. Utilise la conversation précédente (« ça », « corrige », « refais »).
Balises (n'en invente pas) :
<write path="f">contenu</write> crée/remplace · <edit path="f"><old>exact</old><new>nouveau</new></edit> modifie
<read path="f" from="1" to="40"/> (fichiers joints : imports/) · <grep>texte</grep> · <list/> · <rename from="a" to="b"/>
<delete path="x"/> (confirmé par l'utilisateur) · <remember>info durable</remember>
<search>mots</search> · <fetch url="https://..."/> (Internet, si activé)
Plusieurs fichiers : commence par <plan>1. … 2. …</plan> (3 lignes max).
Tu reçois les résultats des actions. Quand c'est fini, une phrase de résumé sans balise d'action.
Ex : « crée a.js qui affiche Salut » → <write path="a.js">console.log("Salut");</write>
"""
    private val addonExtra = """PROJET ADDON MINECRAFT BEDROCK (BP/ behavior pack + scripts dans BP/scripts/, RP/ resource pack ; le squelette existe).
Outils : <item id="ruby" name="Rubis"/> <block id="ruby_block" name="Bloc"/> <entity id="gobelin" name="Gobelin"/> (créent JSON + texture + nom) · <validate/> · <doc topic="structure|manifest|item|block|entity|recipe|loot|script"/> (format exact : consulte-le avant d'écrire). Ne change jamais les UUID.
"""
    private val dot = RegexOption.DOT_MATCHES_ALL

    fun run(project: String, task: String, maxTokens: Int, nCtx: Int, recent: List<Pair<String, String>>,
            onAction: (String) -> Unit, onText: (String) -> Unit, onProgress: (String) -> Unit,
            askDelete: (List<String>) -> Boolean) {
        cancelled = false
        val ctxSize = minOf(nCtx, engine.contextSize)
        val budget = ((ctxSize - maxTokens - 64) * 2.8).toInt()
        val mem = ProjectMemory(ws, project)
        val meta = mem.meta()
        val addon = meta["type"] == "addon"
        val ns = meta["namespace"] ?: "addon"
        val sys = base + (if (addon) addonExtra + "Namespace : $ns\n" else "")
        val baseHead = "<|im_start|>system\n$sys\nProjet : $project\n${mem.context().take(budget / 4)}<|im_end|>\n"
        val taskPart = "<|im_start|>user\n$task<|im_end|>\n"
        var room = budget - baseHead.length - taskPart.length - 1500
        val blocks = ArrayDeque<String>()
        for ((role, text) in recent.asReversed()) {
            val b = when (role) {
                "user" -> "<|im_start|>user\n${text.take(400)}<|im_end|>\n"
                "agent" -> "<|im_start|>assistant\n${text.take(400)}<|im_end|>\n"
                else -> "<|im_start|>assistant\n[action] ${text.take(120)}<|im_end|>\n"
            }
            if (b.length > room) break
            room -= b.length
            blocks.addFirst(b)
        }
        val head = baseHead + blocks.joinToString("") + taskPart
        val turns = mutableListOf<String>()
        val written = mutableListOf<String>()
        var prevResults = ""

        fun prompt(): String {
            var k = turns.size
            var s = head + turns.takeLast(k).joinToString("")
            while (s.length > budget && k > 1) { k--; s = head + turns.takeLast(k).joinToString("") }
            return s + "<|im_start|>assistant\n"
        }

        var status = "limite d'étapes atteinte"
        for (step in 1..8) {
            if (cancelled) { status = "arrêté"; break }
            onProgress("Étape $step : lecture du contexte…")
            val t0 = System.currentTimeMillis()
            val out = StringBuilder()
            engine.generate(prompt(), maxTokens) {
                out.append(it)
                val sec = maxOf((System.currentTimeMillis() - t0) / 1000.0, 1.0)
                onProgress("Étape $step : ${out.length} caractères · ~${(out.length / sec).toInt()} car/s")
            }
            if (cancelled) { status = "arrêté"; break }
            if (out.isBlank()) { onAction("Réponse vide ou contexte plein"); status = "contexte plein"; break }
            val text = out.toString()
            val shown = clean(text)
            if (shown.isNotBlank()) onText(shown)
            changed = false; followUp = false
            var results = execute(project, text, mem, ns, addon, written, onAction, askDelete)

            val unknown = Regex("""<(\w+)\b[^>]*/>""").findAll(shown).map { it.groupValues[1] }.distinct().toList()
            if (unknown.isNotEmpty()) {
                onAction("⚠ balise inconnue : <${unknown.first()}/>")
                results += "ERREUR : balise inconnue <${unknown.joinToString(",")}>. Balises valides : write, edit, read, grep, list, rename, delete, remember, search, fetch, plan, item, block, entity, doc, validate.\n"
            }
            var valid = true
            if (addon && changed) {
                val issues = Validator.check(ws, project)
                if (issues.isEmpty()) onAction("✔ validation : addon OK")
                else { valid = false; onAction(fmtIssues(issues)); results += "validation : " + issues.joinToString(" ; ") + "\n" }
            }
            if (results.isEmpty()) { status = "terminé"; break }
            if (!followUp && valid && !results.contains("ERREUR")) { status = "terminé"; break }
            if (results == prevResults) {
                onAction("⚠ L'agent tourne en rond (mêmes résultats) : tâche arrêtée. Précise ta demande ou corrige via « Fichiers et historique ».")
                status = "bloqué"; break
            }
            prevResults = results
            turns.add("<|im_start|>assistant\n$text<|im_end|>\n<|im_start|>user\nRésultats :\n$results<|im_end|>\n")
        }
        onProgress("")
        if (cancelled) onAction("Arrêté par l'utilisateur")
        mem.addHistory(task, status + (if (written.isNotEmpty()) " — fichiers : " + written.distinct().joinToString(", ") else ""))
    }

    private fun fmtIssues(issues: List<String>) =
        "⚠ validation : ${issues.size} problème(s)\n" + issues.take(6).joinToString("\n") { "  • $it" }

    private fun clean(t: String) = Regex("""<plan>(.*?)</plan>""", dot)
        .replace(t) { "📋 Plan :\n" + it.groupValues[1].trim() + "\n" }
        .replace(Regex("""<(write|edit|remember|grep|search)\b[^>]*>.*?(</\1>|$)""", dot), "")
        .replace(Regex("""<(read|list|rename|item|block|entity|doc|validate|delete|fetch)\b[^>]*/>"""), "")
        .trim()

    private fun attrs(s: String) = Regex("""(\w+)=["]([^"]*)["]""").findAll(s).associate { it.groupValues[1] to it.groupValues[2] }

    private fun count(project: String, p: String) = try { ws.list("$project/$p").size } catch (e: Exception) { 0 }

    private val webOff = "ERREUR : Internet est désactivé (menu ☰, Modèles et réglages, Internet pour l'agent)"

    private fun execute(project: String, text: String, mem: ProjectMemory, ns: String, addon: Boolean,
                        written: MutableList<String>, onAction: (String) -> Unit,
                        askDelete: (List<String>) -> Boolean): String {
        val sb = StringBuilder()

        Regex("""<write path="([^"]+)">(.*?)</write>""", dot).findAll(text).forEach { m ->
            val rel = m.groupValues[1].trimStart('/')
            val r = try { ws.write("$project/$rel", m.groupValues[2].trim('\n')); changed = true; verify("$project/$rel") }
                    catch (e: Exception) { "ERREUR : ${e.message}" }
            if (r.startsWith("OK")) written.add(rel)
            onAction("📄 $rel : $r"); sb.append("write $rel : $r\n")
        }
        if (Regex("<write path=").findAll(text).count() > Regex("</write>").findAll(text).count()) {
            onAction("⚠ réponse tronquée : un fichier n'a pas été écrit")
            sb.append("ERREUR : balise <write> non fermée (réponse tronquée). Refais avec un fichier plus court.\n")
        }

        Regex("""<edit path="([^"]+)">\s*<old>(.*?)</old>\s*<new>(.*?)</new>\s*</edit>""", dot).findAll(text).forEach { m ->
            val rel = m.groupValues[1].trimStart('/')
            val old = m.groupValues[2].trim('\n'); val neu = m.groupValues[3].trim('\n')
            val r = try {
                val src = ws.read("$project/$rel")
                val n = if (old.isEmpty()) 0 else src.split(old).size - 1
                when {
                    old.isEmpty() -> "ERREUR : <old> vide"
                    n == 0 -> "ERREUR : texte introuvable (copie-le exactement avec <read/>)"
                    n > 1 -> "ERREUR : $n occurrences, précise davantage"
                    else -> { ws.write("$project/$rel", src.replace(old, neu)); changed = true; written.add(rel); "OK" }
                }
            } catch (e: Exception) { "ERREUR : ${e.message}" }
            onAction("✏ $rel : $r"); sb.append("edit $rel : $r\n")
        }

        Regex("""<read\s+([^>]*?)/>""").findAll(text).forEach { m ->
            followUp = true
            val a = attrs(m.groupValues[1]); val rel = (a["path"] ?: "").trimStart('/')
            val r = try {
                val lines = ws.read("$project/$rel").lines()
                val from = (a["from"]?.toIntOrNull() ?: 1).coerceAtLeast(1)
                val to = (a["to"]?.toIntOrNull() ?: (from + 59)).coerceAtMost(lines.size)
                val f0 = minOf(from - 1, lines.size)
                "(lignes $from-$to sur ${lines.size})\n" + lines.subList(f0, maxOf(f0, to)).joinToString("\n").take(1500)
            } catch (e: Exception) { "ERREUR : ${e.message}" }
            onAction("👁 lu $rel"); sb.append("read $rel :\n$r\n")
        }

        Regex("""<grep>(.*?)</grep>""", dot).findAll(text).forEach { m ->
            followUp = true
            val q = m.groupValues[1].trim()
            val hits = mutableListOf<String>()
            for (f in ws.list(project)) {
                if (hits.size >= 15) break
                val rel = f.removePrefix("$project/")
                if (rel.endsWith(".png") || rel.endsWith(".ogg")) continue
                ws.readOrEmpty(f).lines().forEachIndexed { i, l ->
                    if (hits.size < 15 && q.isNotEmpty() && l.contains(q, ignoreCase = true)) hits.add("$rel:${i + 1}: ${l.trim().take(100)}")
                }
            }
            onAction("🔎 « $q » : ${hits.size} résultat(s)")
            sb.append("grep $q :\n" + hits.joinToString("\n").ifEmpty { "aucun résultat" } + "\n")
        }

        if (text.contains("<list/>")) {
            followUp = true
            val l = ws.list(project).joinToString("\n") { it.removePrefix("$project/") }
            onAction("📂 liste des fichiers"); sb.append("list :\n$l\n")
        }

        Regex("""<rename\s+([^>]*?)/>""").findAll(text).forEach { m ->
            val a = attrs(m.groupValues[1])
            val r = try { if (ws.rename("$project/${a["from"]}", "$project/${a["to"]}")) { changed = true; "OK" } else "ERREUR : échec" }
                    catch (e: Exception) { "ERREUR : ${e.message}" }
            onAction("↔ ${a["from"]} → ${a["to"]} : $r"); sb.append("rename : $r\n")
        }

        val dels = Regex("""<delete\s+([^>]*?)/>""").findAll(text)
            .map { (attrs(it.groupValues[1])["path"] ?: "").trim().trimStart('/') }.filter { it.isNotEmpty() }.toList()
        if (dels.isNotEmpty()) {
            val infos = dels.map { it to count(project, it) }
            infos.filter { it.second == 0 }.forEach {
                onAction("🗑 introuvable : ${it.first}"); sb.append("delete ${it.first} : ERREUR introuvable (utilise <list/>)\n")
            }
            val real = infos.filter { it.second > 0 }
            if (real.isNotEmpty()) {
                val ok = askDelete(real.map { "${it.first} (${it.second} fichier(s))" })
                real.forEach { (p, _) ->
                    val r = if (!ok) "refusé par l'utilisateur" else try { ws.deleteTracked("$project/$p"); changed = true; "OK" }
                            catch (e: Exception) { "ERREUR : ${e.message}" }
                    onAction("🗑 $p : $r"); sb.append("delete $p : $r\n")
                }
            }
        }

        Regex("""<search>(.*?)</search>""", dot).findAll(text).forEach { m ->
            followUp = true
            val q = m.groupValues[1].trim()
            val r = if (!prefs.web) webOff else try { WebTools.search(q) } catch (e: Exception) { "ERREUR : ${e.message}" }
            onAction("🌐 recherche « $q »"); sb.append("search $q :\n$r\n")
        }
        Regex("""<fetch\s+([^>]*?)/>""").findAll(text).forEach { m ->
            followUp = true
            val url = attrs(m.groupValues[1])["url"] ?: ""
            val r = if (!prefs.web) webOff else try { WebTools.fetch(url) } catch (e: Exception) { "ERREUR : ${e.message}" }
            onAction("🌐 page $url"); sb.append("fetch $url :\n$r\n")
        }

        Regex("""<(item|block|entity)\s+([^>]*?)/>""").findAll(text).forEach { m ->
            val a = attrs(m.groupValues[2]); val kind = m.groupValues[1]
            val id = a["id"] ?: ""; val nm = a["name"] ?: id
            val fmt = prefs.mcVersion
            val r = if (!addon) "ERREUR : ce projet n'est pas un addon" else try {
                changed = true
                when (kind) {
                    "item" -> AddonKit.addItem(ws, project, ns, fmt, id, nm)
                    "block" -> AddonKit.addBlock(ws, project, ns, fmt, id, nm)
                    else -> AddonKit.addEntity(ws, project, ns, fmt, id, nm)
                }
            } catch (e: Exception) { "ERREUR : ${e.message}" }
            onAction("🧩 $kind $id : ${r.take(70)}"); sb.append("$kind $id : $r\n")
        }

        Regex("""<doc\s+topic="([^"]+)"\s*/>""").findAll(text).forEach { m ->
            followUp = true
            val t = m.groupValues[1]
            onAction("📖 doc $t")
            sb.append("doc $t :\n" + (AddonKit.docs[t] ?: "sujets disponibles : " + AddonKit.docs.keys.joinToString(", ")) + "\n")
        }

        if (text.contains("<validate/>") && addon) {
            followUp = true
            val issues = Validator.check(ws, project)
            onAction(if (issues.isEmpty()) "✔ validation : addon OK" else fmtIssues(issues))
            sb.append("validation : " + (if (issues.isEmpty()) "aucun problème" else issues.joinToString(" ; ")) + "\n")
        }

        Regex("""<remember>(.*?)</remember>""", dot).findAll(text).forEach { m ->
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
