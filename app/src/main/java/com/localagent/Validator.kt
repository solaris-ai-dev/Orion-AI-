package com.localagent
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** Vérifie un addon Bedrock : syntaxe JSON/JS/lang, manifests (pack par pack), identifiants, textures. */
object Validator {
    private val UUID_RE = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private val ID_RE = Regex("^[a-z0-9_]+:[a-z0-9_.]+$")
    private fun ver3(a: JSONArray?) = a != null && a.length() == 3 && (0 until 3).all { a.optInt(it, -1) >= 0 }

    fun check(ws: Workspace, project: String): List<String> {
        val out = mutableListOf<String>()
        val files = ws.list(project).map { it.removePrefix("$project/") }
        fun read(f: String) = ws.readOrEmpty("$project/$f")

        // 1. Syntaxe
        for (f in files) {
            when {
                f.endsWith(".json") -> try { JSONTokener(read(f)).nextValue() } catch (e: Exception) {
                    out.add("$f : JSON invalide (${e.message?.take(70)})")
                }
                f.endsWith(".js") -> balanced(read(f))?.let { out.add("$f : $it") }
                f.endsWith(".lang") -> read(f).lines().forEachIndexed { i, l ->
                    val t = l.trim()
                    if (t.isNotEmpty() && !t.startsWith("#") && !t.startsWith("//") && !t.contains("=")) out.add("$f ligne ${i + 1} : format clé=valeur attendu")
                }
            }
        }

        // 2. Manifests (chaque pack est vérifié séparément)
        val manifests = files.filter { it == "manifest.json" || it.endsWith("/manifest.json") }
        if (manifests.isEmpty()) { out.add("aucun manifest.json trouvé"); return out.take(12) }
        val uuids = mutableMapOf<String, String>()
        val rpHeaders = mutableSetOf<String>()
        val bpList = mutableListOf<Pair<String, Set<String>>>()
        for (m in manifests) {
            try {
                val o = JSONObject(read(m))
                val h = o.optJSONObject("header")
                if (o.optInt("format_version") != 2) out.add("$m : format_version doit être 2")
                if (h == null) { out.add("$m : header manquant"); continue }
                for (k in listOf("name", "description", "uuid")) if (h.optString(k).isBlank()) out.add("$m : header.$k manquant")
                if (!UUID_RE.matches(h.optString("uuid"))) out.add("$m : header.uuid invalide")
                if (!ver3(h.optJSONArray("version"))) out.add("$m : header.version doit être [x, y, z]")
                if (!ver3(h.optJSONArray("min_engine_version"))) out.add("$m : min_engine_version manquant ou invalide")
                uuids.put(h.optString("uuid"), "$m header")?.let { out.add("$m : uuid en double avec $it") }
                val dir = m.removeSuffix("manifest.json")
                val mods = o.optJSONArray("modules") ?: JSONArray()
                if (mods.length() == 0) out.add("$m : modules manquants")
                var hasScript = false
                var isBp = false
                for (i in 0 until mods.length()) {
                    val md = mods.optJSONObject(i) ?: continue
                    val u = md.optString("uuid"); val t = md.optString("type")
                    if (t.isBlank()) out.add("$m : module sans type")
                    if (!UUID_RE.matches(u)) out.add("$m : module uuid invalide")
                    uuids.put(u, "$m module $t")?.let { out.add("$m : uuid en double avec $it") }
                    if (!ver3(md.optJSONArray("version"))) out.add("$m : module.version doit être [x, y, z]")
                    if (t == "script") {
                        hasScript = true
                        val entry = md.optString("entry")
                        if (entry.isBlank() || "$dir$entry" !in files) out.add("$m : script entry introuvable ($entry)")
                    }
                    if (t == "data" || t == "script") isBp = true
                    if (t == "resources") rpHeaders.add(h.optString("uuid"))
                }
                val dp = o.optJSONArray("dependencies") ?: JSONArray()
                val moduleDeps = (0 until dp.length()).mapNotNull { dp.optJSONObject(it)?.optString("module_name")?.takeIf { s -> s.isNotEmpty() } }
                val depUuids = mutableSetOf<String>()
                for (i in 0 until dp.length()) {
                    val d = dp.optJSONObject(i) ?: continue
                    if (d.has("uuid")) {
                        if (!UUID_RE.matches(d.optString("uuid"))) out.add("$m : dépendance uuid invalide") else depUuids.add(d.optString("uuid"))
                    }
                }
                if (isBp) bpList.add(m to depUuids)
                if (hasScript) {
                    if ("@minecraft/server" !in moduleDeps) out.add("$m : dépendance @minecraft/server manquante")
                    val re = Regex("""from\s+["'](@minecraft/[a-z-]+)["']""")
                    files.filter { it.endsWith(".js") && it.startsWith(dir) }.forEach { js ->
                        re.findAll(read(js)).forEach { r ->
                            if (r.groupValues[1] !in moduleDeps) out.add("$js : module ${r.groupValues[1]} absent des dépendances de $m")
                        }
                    }
                }
            } catch (_: Exception) {}
        }
        if (rpHeaders.isNotEmpty()) bpList.forEach { (m, deps) ->
            if (deps.none { it in rpHeaders }) out.add("avertissement : $m ne dépend d'aucun resource pack du projet")
        }

        // 3. Identifiants des items / blocs / entités
        val idFile = Regex("(^|/)(items|blocks|entities)/[^/]+\\.json$")
        files.filter { idFile.containsMatchIn(it) }.forEach { f ->
            try {
                val o = JSONObject(read(f))
                val key = listOf("minecraft:item", "minecraft:block", "minecraft:entity").firstOrNull { o.has(it) }
                if (key == null) out.add("$f : clé minecraft:item / block / entity manquante")
                else {
                    val id = o.getJSONObject(key).getJSONObject("description").getString("identifier")
                    if (!ID_RE.matches(id)) out.add("$f : identifiant invalide « $id » (format namespace:nom en minuscules)")
                    else if (id.startsWith("minecraft:")) out.add("$f : le namespace minecraft est réservé")
                }
            } catch (_: Exception) {}
        }

        // 4. Textures référencées
        files.filter { it.endsWith("item_texture.json") || it.endsWith("terrain_texture.json") }.forEach { f ->
            try {
                val td = JSONObject(read(f)).optJSONObject("texture_data")
                if (td != null) {
                    val dir = if (f.contains("textures/")) f.substringBeforeLast("textures/") else ""
                    td.keys().forEach { k ->
                        val v = td.optJSONObject(k)?.opt("textures")
                        val path = if (v is JSONArray) v.optString(0) else v?.toString()
                        if (path != null && "$dir$path.png" !in files && "$dir$path.tga" !in files) out.add("$f : texture introuvable « $path » (clé $k)")
                    }
                }
            } catch (_: Exception) {}
        }
        return out.distinct().take(12)
    }

    /** Détecte les parenthèses / accolades / chaînes non fermées dans du JavaScript. */
    private fun balanced(src: String): String? {
        val st = ArrayDeque<Char>()
        var i = 0; var line = 1
        while (i < src.length) {
            val c = src[i]
            if (c == '\n') line++
            else if (c == '/' && i + 1 < src.length && src[i + 1] == '/') { while (i < src.length && src[i] != '\n') i++; continue }
            else if (c == '/' && i + 1 < src.length && src[i + 1] == '*') {
                val e = src.indexOf("*/", i + 2)
                if (e < 0) return "commentaire non fermé"
                line += src.substring(i, e).count { it == '\n' }; i = e + 2; continue
            } else if (c == '"' || c == '\'' || c == '`') {
                var j = i + 1
                while (j < src.length && src[j] != c) {
                    if (src[j] == '\\') j++
                    else if (src[j] == '\n') { if (c != '`') return "chaîne non fermée ligne $line"; line++ }
                    j++
                }
                if (j >= src.length) return "chaîne non fermée ligne $line"
                i = j + 1; continue
            } else if (c == '(' || c == '[' || c == '{') st.addLast(c)
            else if (c == ')' || c == ']' || c == '}') {
                val o = if (st.isEmpty()) null else st.removeLast()
                if (o == null || "([{".indexOf(o) != ")]}".indexOf(c)) return "'$c' inattendu ligne $line"
            }
            i++
        }
        return if (st.isEmpty()) null else "'${st.last()}' non fermé"
    }
}
