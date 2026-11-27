package com.localagent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID

/** Générateurs de fichiers pour addons Minecraft Bedrock (squelette, item, bloc, entité) + fiches de référence. */
object AddonKit {
    private fun p(vararg parts: String) = parts.filter { it.isNotEmpty() }.joinToString("/")
    private fun ver(s: String): List<Int> = s.trim().split(".").mapNotNull { it.toIntOrNull() }.let { if (it.size == 3) it else listOf(1, 21, 60) }
    private fun fmtOf(s: String) = ver(s).joinToString(".")
    private fun cid(s: String) = s.lowercase().replace(Regex("[^a-z0-9_]"), "_").trim('_').ifEmpty { "x" }
    private fun txt(s: String, fallback: String) = s.replace("\"", "'").replace("\n", " ").trim().ifEmpty { fallback }
    private fun colorFor(s: String): Int =
        Color.HSVToColor(floatArrayOf(((s.hashCode() and 0x7fffffff) % 360).toFloat(), 0.55f, 0.85f))

    /** PNG de substitution : carré de couleur avec bordure sombre. */
    fun png(size: Int, color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(color)
        val paint = Paint().apply {
            this.color = Color.argb(255, 20, 20, 30); style = Paint.Style.STROKE; strokeWidth = maxOf(1f, size / 16f)
        }
        val h = paint.strokeWidth / 2
        c.drawRect(h, h, size - h, size - h, paint)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    /** Dossiers (relatifs au projet) du behavior pack et du resource pack, détectés via les manifests. */
    fun packs(ws: Workspace, project: String): Pair<String, String> {
        var bp = "BP"; var rp = "RP"
        ws.list(project).filter { it.endsWith("/manifest.json") }.forEach { f ->
            val dir = f.removePrefix("$project/").removeSuffix("/manifest.json").let { if (it == "manifest.json") "" else it }
            try {
                val mods = JSONObject(ws.read(f)).optJSONArray("modules")
                for (i in 0 until (mods?.length() ?: 0)) {
                    when (mods?.getJSONObject(i)?.optString("type")) {
                        "data", "script" -> bp = dir
                        "resources" -> rp = dir
                    }
                }
            } catch (_: Exception) {}
        }
        return bp to rp
    }

    /** Cherche le namespace des identifiants déjà présents (addon importé). */
    fun detectNamespace(ws: Workspace, project: String): String? {
        val re = Regex("\"identifier\"\\s*:\\s*\"([a-z0-9_]+):")
        return ws.list(project)
            .filter { f -> f.endsWith(".json") && listOf("/items/", "/blocks/", "/entities/").any { f.contains(it) } }
            .firstNotNullOfOrNull { f -> re.find(ws.readOrEmpty(f))?.groupValues?.get(1)?.takeIf { it != "minecraft" } }
    }

    private fun mergeJson(ws: Workspace, path: String, base: () -> JSONObject, edit: (JSONObject) -> Unit) {
        val o = try { JSONObject(ws.read(path)) } catch (e: Exception) { base() }
        edit(o)
        ws.write(path, o.toString(2).replace("\\/", "/"))
    }
    private fun textureData(o: JSONObject): JSONObject = o.optJSONObject("texture_data") ?: JSONObject().also { o.put("texture_data", it) }

    private fun lang(ws: Workspace, project: String, rp: String, line: String) {
        val path = p(project, rp, "texts/en_US.lang")
        val old = ws.readOrEmpty(path)
        val key = line.substringBefore("=")
        if (old.lines().none { it.substringBefore("=").trim() == key }) ws.write(path, (old.trimEnd() + "\n" + line).trimStart() + "\n")
        if (!ws.exists(p(project, rp, "texts/languages.json"))) ws.write(p(project, rp, "texts/languages.json"), "[\"en_US\"]")
    }

    fun scaffold(ws: Workspace, project: String, display: String, ns: String, mcVersion: String, api: String) {
        val v = ver(mcVersion)
        val engine = "[${v[0]}, ${v[1]}, ${v[2]}]"
        val d = display.replace("\"", "").ifBlank { project }
        val bpH = UUID.randomUUID(); val bpD = UUID.randomUUID(); val bpS = UUID.randomUUID()
        val rpH = UUID.randomUUID(); val rpR = UUID.randomUUID()
        ws.write("$project/BP/manifest.json", """{
  "format_version": 2,
  "header": {
    "name": "$d BP",
    "description": "$d - behavior pack",
    "uuid": "$bpH",
    "version": [1, 0, 0],
    "min_engine_version": $engine
  },
  "modules": [
    { "type": "data", "uuid": "$bpD", "version": [1, 0, 0] },
    { "type": "script", "language": "javascript", "uuid": "$bpS", "version": [1, 0, 0], "entry": "scripts/main.js" }
  ],
  "dependencies": [
    { "uuid": "$rpH", "version": [1, 0, 0] },
    { "module_name": "@minecraft/server", "version": "$api" }
  ]
}
""")
        ws.write("$project/RP/manifest.json", """{
  "format_version": 2,
  "header": {
    "name": "$d RP",
    "description": "$d - resource pack",
    "uuid": "$rpH",
    "version": [1, 0, 0],
    "min_engine_version": $engine
  },
  "modules": [
    { "type": "resources", "uuid": "$rpR", "version": [1, 0, 0] }
  ]
}
""")
        ws.write("$project/BP/scripts/main.js", """import { world, system } from "@minecraft/server";

world.afterEvents.playerSpawn.subscribe((e) => {
  if (e.initialSpawn) e.player.sendMessage("§a$d chargé !");
});
""")
        ws.writeBytes("$project/BP/pack_icon.png", png(64, colorFor(ns)))
        ws.writeBytes("$project/RP/pack_icon.png", png(64, colorFor(ns + "rp")))
        ws.write("$project/RP/texts/languages.json", "[\"en_US\"]")
        ws.write("$project/RP/texts/en_US.lang", "")
    }

    fun addItem(ws: Workspace, project: String, ns: String, fmt: String, idRaw: String, nameRaw: String): String {
        val (bp, rp) = packs(ws, project)
        val id = cid(idRaw); val name = txt(nameRaw, id)
        ws.write(p(project, bp, "items/$id.json"), """{
  "format_version": "${fmtOf(fmt)}",
  "minecraft:item": {
    "description": { "identifier": "$ns:$id", "menu_category": { "category": "items" } },
    "components": {
      "minecraft:icon": { "textures": { "default": "$id" } },
      "minecraft:display_name": { "value": "$name" },
      "minecraft:max_stack_size": 64
    }
  }
}
""")
        ws.writeBytes(p(project, rp, "textures/items/$id.png"), png(16, colorFor(id)))
        mergeJson(ws, p(project, rp, "textures/item_texture.json"),
            { JSONObject("{\"resource_pack_name\":\"$ns\",\"texture_name\":\"atlas.items\",\"texture_data\":{}}") }) { o ->
            textureData(o).put(id, JSONObject().put("textures", "textures/items/$id"))
        }
        return "OK $ns:$id (items/$id.json + texture)"
    }

    fun addBlock(ws: Workspace, project: String, ns: String, fmt: String, idRaw: String, nameRaw: String): String {
        val (bp, rp) = packs(ws, project)
        val id = cid(idRaw); val name = txt(nameRaw, id)
        ws.write(p(project, bp, "blocks/$id.json"), """{
  "format_version": "${fmtOf(fmt)}",
  "minecraft:block": {
    "description": { "identifier": "$ns:$id", "menu_category": { "category": "construction" } },
    "components": {
      "minecraft:destructible_by_mining": { "seconds_to_destroy": 2 },
      "minecraft:material_instances": { "*": { "texture": "$ns" + "_$id", "render_method": "opaque" } }
    }
  }
}
""".replace("\"$ns\" + \"_$id\"", "\"${ns}_$id\""))
        ws.writeBytes(p(project, rp, "textures/blocks/$id.png"), png(16, colorFor(id)))
        mergeJson(ws, p(project, rp, "textures/terrain_texture.json"),
            { JSONObject("{\"resource_pack_name\":\"$ns\",\"texture_name\":\"atlas.terrain\",\"padding\":8,\"num_mip_levels\":4,\"texture_data\":{}}") }) { o ->
            textureData(o).put("${ns}_$id", JSONObject().put("textures", "textures/blocks/$id"))
        }
        lang(ws, project, rp, "tile.$ns:$id.name=$name")
        return "OK $ns:$id (blocks/$id.json + texture + nom)"
    }

    fun addEntity(ws: Workspace, project: String, ns: String, fmt: String, idRaw: String, nameRaw: String): String {
        val (bp, rp) = packs(ws, project)
        val id = cid(idRaw); val name = txt(nameRaw, id)
        val col = colorFor(id)
        val egg = "#%06X".format(col and 0xFFFFFF)
        ws.write(p(project, bp, "entities/$id.json"), """{
  "format_version": "${fmtOf(fmt)}",
  "minecraft:entity": {
    "description": { "identifier": "$ns:$id", "is_spawnable": true, "is_summonable": true },
    "components": {
      "minecraft:type_family": { "family": ["monster"] },
      "minecraft:health": { "value": 20, "max": 20 },
      "minecraft:collision_box": { "width": 0.6, "height": 1.9 },
      "minecraft:movement": { "value": 0.25 },
      "minecraft:navigation.walk": { "can_path_over_water": true },
      "minecraft:movement.basic": {},
      "minecraft:jump.static": {},
      "minecraft:physics": {},
      "minecraft:behavior.random_stroll": { "priority": 6 },
      "minecraft:behavior.look_at_player": { "priority": 7, "look_distance": 6 }
    }
  }
}
""")
        ws.write(p(project, rp, "entity/$id.entity.json"), """{
  "format_version": "1.10.0",
  "minecraft:client_entity": {
    "description": {
      "identifier": "$ns:$id",
      "materials": { "default": "entity_alphatest" },
      "textures": { "default": "textures/entity/$id" },
      "geometry": { "default": "geometry.humanoid.custom" },
      "render_controllers": ["controller.render.default"],
      "spawn_egg": { "base_color": "$egg", "overlay_color": "#202020" }
    }
  }
}
""")
        ws.writeBytes(p(project, rp, "textures/entity/$id.png"), png(64, col))
        lang(ws, project, rp, "entity.$ns:$id.name=$name")
        lang(ws, project, rp, "item.spawn_egg.entity.$ns:$id.name=$name")
        return "OK $ns:$id (entities/$id.json + entity/$id.entity.json + texture)"
    }

    val docs: Map<String, String> = mapOf(
        "structure" to """BP/ : manifest.json, pack_icon.png, scripts/main.js, items/, blocks/, entities/, recipes/, loot_tables/, functions/ (.mcfunction), spawn_rules/.
RP/ : manifest.json, pack_icon.png, textures/items|blocks|entity/, textures/item_texture.json, textures/terrain_texture.json, entity/ (*.entity.json), models/entity/ (géométries), animations/, render_controllers/, sounds/, texts/en_US.lang + languages.json, blocks.json (optionnel).""",
        "manifest" to """manifest.json (format_version 2) : header{name,description,uuid,version[1,0,0],min_engine_version[1,21,60]}, modules[{type:"data"|"resources"|"script",uuid,version, + pour script : language:"javascript", entry:"scripts/main.js"}], dependencies[{uuid,version} vers l'autre pack | {module_name:"@minecraft/server",version:"1.16.0"}]. Tous les uuid sont uniques. Le BP dépend de l'uuid du header du RP. Pour @minecraft/server-ui, ajouter aussi sa dépendance.""",
        "item" to """Item BP/items/id.json : {"format_version":"1.21.60","minecraft:item":{"description":{"identifier":"ns:id","menu_category":{"category":"equipment"}},"components":{"minecraft:icon":{"textures":{"default":"id"}},"minecraft:display_name":{"value":"Nom"},"minecraft:max_stack_size":1,"minecraft:durability":{"max_durability":500},"minecraft:hand_equipped":true,"minecraft:food":{"nutrition":4,"saturation_modifier":"low","can_always_eat":false},"minecraft:wearable":{"slot":"slot.armor.head","protection":2}}}}. Texture : RP/textures/item_texture.json. Utilise l'outil <item/> puis <edit> pour ajouter des composants.""",
        "block" to """Bloc BP/blocks/id.json : {"format_version":"1.21.60","minecraft:block":{"description":{"identifier":"ns:id","menu_category":{"category":"construction"}},"components":{"minecraft:destructible_by_mining":{"seconds_to_destroy":3},"minecraft:destructible_by_explosion":{"explosion_resistance":6},"minecraft:light_emission":8,"minecraft:friction":0.4,"minecraft:material_instances":{"*":{"texture":"ns_id","render_method":"opaque"}}}}}. Texture : RP/textures/terrain_texture.json (clé ns_id). Nom : RP/texts/en_US.lang ligne tile.ns:id.name=Nom. Utilise l'outil <block/>.""",
        "recipe" to """Recette BP/recipes/id.json. Avec forme : {"format_version":"1.20.10","minecraft:recipe_shaped":{"description":{"identifier":"ns:id_recipe"},"tags":["crafting_table"],"pattern":["###"," / "," / "],"key":{"#":{"item":"ns:ruby"},"/":{"item":"minecraft:stick"}},"result":{"item":"ns:ruby_sword","count":1}}}. Sans forme : "minecraft:recipe_shapeless" avec "ingredients":[{"item":"minecraft:iron_ingot"}]. Four : "minecraft:recipe_furnace":{"description":{"identifier":"ns:id"},"tags":["furnace"],"input":"minecraft:raw_iron","output":"ns:ruby"}.""",
        "entity" to """Entité : BP/entities/id.json (minecraft:entity, description{identifier,is_spawnable,is_summonable}, components : minecraft:health, minecraft:movement, minecraft:behavior.* avec priority, minecraft:attack, minecraft:behavior.melee_attack, minecraft:loot...) + RP/entity/id.entity.json (minecraft:client_entity : materials, textures, geometry, render_controllers, spawn_egg). Utilise l'outil <entity/> puis <edit> pour changer le comportement.""",
        "loot" to """Loot table BP/loot_tables/entities/id.json : {"pools":[{"rolls":1,"entries":[{"type":"item","name":"minecraft:bone","weight":1,"functions":[{"function":"set_count","count":{"min":0,"max":2}}]}]}]}. Dans l'entité : "minecraft:loot":{"table":"loot_tables/entities/id.json"}.""",
        "script" to """Script API (BP/scripts/main.js, imports ES uniquement, pas de require) :
import { world, system, ItemStack } from "@minecraft/server";
world.afterEvents.playerSpawn.subscribe(e => { if (e.initialSpawn) e.player.sendMessage("Salut"); });
world.afterEvents.itemUse.subscribe(e => { if (e.itemStack.typeId === "ns:ruby") e.source.addEffect("speed", 200, { amplifier: 1 }); });
world.afterEvents.entityDie.subscribe(e => {}); world.afterEvents.playerBreakBlock.subscribe(e => {});
system.runInterval(() => { for (const p of world.getAllPlayers()) {} }, 20); // 20 ticks = 1 s ; system.runTimeout(fn, ticks)
Données : player.setDynamicProperty("niveau", 3) / getDynamicProperty("niveau") ; tags : addTag/hasTag ; commande : player.runCommand("give @s diamond").
Inventaire : player.getComponent("minecraft:inventory").container.addItem(new ItemStack("ns:ruby", 1)). Vie : player.getComponent("minecraft:health").
Chat : world.beforeEvents.chatSend (peut varier selon la version de l'API)."""
    )
}
