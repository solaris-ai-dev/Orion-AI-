package com.localagent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
fun ModelsScreen(mm: ModelManager, prefs: AppPrefs, totalMb: Int, freeMb: Long, loadedId: String?,
                 loading: Boolean, loadError: String?, busy: Boolean, dlId: String?, dlMsg: String, tick: Int,
                 onDownload: (ModelInfo) -> Unit, onLoad: (ModelInfo) -> Unit, onDelete: (ModelInfo) -> Unit) {
    var confirmDl by remember { mutableStateOf<ModelInfo?>(null) }
    var confirmDel by remember { mutableStateOf<ModelInfo?>(null) }
    var threads by remember { mutableIntStateOf(prefs.threads) }
    var nCtx by remember { mutableIntStateOf(prefs.nCtx) }
    var maxTok by remember { mutableIntStateOf(prefs.maxTokens) }
    var mcVer by remember { mutableStateOf(prefs.mcVersion) }
    var apiVer by remember { mutableStateOf(prefs.apiVersion) }
    var web by remember { mutableStateOf(prefs.web) }
    val auto = remember { Cpu.recommendedThreads() }
    fun preset(t: Int, c: Int, m: Int) {
        threads = t; nCtx = c; maxTok = m
        prefs.threads = t; prefs.nCtx = c; prefs.maxTokens = m
    }

    confirmDl?.let { m ->
        AlertDialog(
            onDismissRequest = { confirmDl = null },
            title = { Text("Télécharger le modèle ?") },
            text = { Text("${m.name}\nTaille : ~${m.sizeMb} Mo\nRAM estimée : ~${m.ramMb} Mo\nEspace requis : ~${m.sizeMb} Mo (libre : $freeMb Mo)\nCompatibilité : ${compat(m.ramMb, totalMb)}\n\nWi-Fi conseillé.") },
            confirmButton = { TextButton(onClick = { onDownload(m); confirmDl = null }) { Text("Télécharger") } },
            dismissButton = { TextButton(onClick = { confirmDl = null }) { Text("Annuler") } }
        )
    }
    confirmDel?.let { m ->
        AlertDialog(
            onDismissRequest = { confirmDel = null },
            title = { Text("Supprimer le modèle ?") },
            text = { Text("${m.name} (~${m.sizeMb} Mo) sera supprimé. Tu pourras le re-télécharger.") },
            confirmButton = { TextButton(onClick = { onDelete(m); confirmDel = null }) { Text("Supprimer") } },
            dismissButton = { TextButton(onClick = { confirmDel = null }) { Text("Annuler") } }
        )
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("RAM de l'appareil : $totalMb Mo · Stockage libre : $freeMb Mo", style = MaterialTheme.typography.bodySmall)
        if (loading) ThinkingBubble("Chargement du modèle…", "Cela peut prendre quelques secondes")
        if (dlId == null && dlMsg.isNotEmpty()) Text(dlMsg, color = MaterialTheme.colorScheme.error)
        if (loadError != null) Text(loadError, color = MaterialTheme.colorScheme.error)
        Models.all.forEach { m ->
            val installed = mm.exists(m)
            val isLoaded = loadedId == m.id
            Section(m.name) {
                Text(m.note, style = MaterialTheme.typography.bodySmall)
                Text("${m.sizeMb} Mo · RAM ~${m.ramMb} Mo · compatibilité : ${compat(m.ramMb, totalMb)}", style = MaterialTheme.typography.bodySmall)
                if (dlId == m.id) { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()); Text(dlMsg, style = MaterialTheme.typography.bodySmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!installed) {
                        Button(enabled = dlId == null, onClick = { confirmDl = m }) { Text("Télécharger") }
                    } else if (isLoaded) {
                        Text("✔ Chargé", color = MaterialTheme.colorScheme.primary)
                        TextButton(enabled = !loading && !busy, onClick = { onLoad(m) }) { Text("Recharger") }
                    } else {
                        Button(enabled = !loading && !busy && dlId == null, onClick = { onLoad(m) }) { Text(if (loading) "Chargement…" else "Charger") }
                        TextButton(onClick = { confirmDel = m }) { Text("Supprimer") }
                    }
                }
            }
        }

        Section("Performances (touche « Recharger » pour appliquer)") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { preset(auto, 2048, 256) }) { Text("⚡ Rapide") }
                OutlinedButton(onClick = { preset(auto, 4096, 384) }) { Text("⚖ Équilibré") }
                OutlinedButton(onClick = { preset(auto, 4096, 768) }) { Text("🎯 Qualité") }
            }
            Text("Threads CPU : $threads (conseillé pour ton téléphone : $auto)")
            Slider(value = threads.toFloat(), onValueChange = { threads = it.roundToInt(); prefs.threads = threads }, valueRange = 1f..6f, steps = 4)
            Text("Taille du contexte : $nCtx")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2048, 4096).forEach { c ->
                    FilterChip(selected = nCtx == c, onClick = { nCtx = c; prefs.nCtx = c }, label = { Text("$c") })
                }
            }
            Text("Longueur max des réponses : $maxTok tokens")
            Slider(value = maxTok.toFloat(), onValueChange = { maxTok = ((it / 128).roundToInt() * 128).coerceIn(128, 1024); prefs.maxTokens = maxTok },
                valueRange = 128f..1024f, steps = 6)
            Text("Plus de threads n'est pas plus rapide : au-delà des cœurs performants, le téléphone chauffe et ralentit.", style = MaterialTheme.typography.bodySmall)
        }

        Section("Internet pour l'agent") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Autoriser la recherche web et la lecture de pages", Modifier.weight(1f))
                Switch(checked = web, onCheckedChange = { web = it; prefs.web = it })
            }
            Text("Désactivé par défaut : l'agent reste 100 % hors ligne. Activé, il peut chercher de la documentation (balises search et fetch).", style = MaterialTheme.typography.bodySmall)
        }

        Section("Addons Minecraft") {
            OutlinedTextField(mcVer, { mcVer = it; prefs.mcVersion = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Version Minecraft cible (ex. 1.21.60)") })
            OutlinedTextField(apiVer, { apiVer = it; prefs.apiVersion = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Version @minecraft/server (ex. 1.16.0)") })
            Text("Utilisées à la création d'un addon et pour les formats JSON générés.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
