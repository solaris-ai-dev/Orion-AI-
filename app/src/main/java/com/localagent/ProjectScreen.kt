package com.localagent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream

@Composable
fun ProjectScreen(ws: Workspace, project: String?, tick: Int, onChanged: () -> Unit) {
    if (project == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Aucun projet sélectionné.\nOuvre le menu ☰ pour en choisir un.", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val mem = remember(project) { ProjectMemory(ws, project) }
    var v by remember { mutableIntStateOf(0) }
    var viewing by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var deletingDir by remember { mutableStateOf<String?>(null) }
    var exportFile by remember { mutableStateOf<String?>(null) }
    var report by remember { mutableStateOf<List<String>?>(null) }
    var instr by remember(project) { mutableStateOf(mem.instructions()) }
    var ns by remember(project) { mutableStateOf(mem.meta()["namespace"] ?: "") }
    val meta = remember(project, tick, v) { mem.meta() }
    val files = remember(project, tick, v) { ws.list(project) }
    val notes = remember(project, tick, v) { mem.notes() }
    val addon = meta["type"] == "addon"
    val dirs = remember(files) {
        val m = sortedMapOf<String, Int>()
        files.forEach { f ->
            val parts = f.substringAfter("/").split("/")
            if (parts.size > 1) m[parts[0]] = (m[parts[0]] ?: 0) + 1
            if (parts.size > 2) { val k = parts[0] + "/" + parts[1]; m[k] = (m[k] ?: 0) + 1 }
        }
        m.toList()
    }

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
    fun save(uri: Uri?, ok: String, block: (OutputStream) -> Unit) {
        if (uri == null) return
        try { ctx.contentResolver.openOutputStream(uri)?.use(block); toast(ok) } catch (e: Exception) { toast("Erreur : ${e.message}") }
    }
    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        save(uri, "ZIP enregistré") { ws.zipProject(project, it) }
    }
    val addonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val (bp, rp) = AddonKit.packs(ws, project)
        val packDirs = listOf(bp, rp)
        save(uri, ".mcaddon enregistré") { ws.zipProject(project, it, if (packDirs.any { d -> d.isEmpty() }) null else packDirs.distinct()) }
    }
    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val f = exportFile
        if (f != null) save(uri, "Fichier enregistré") { ws.copyTo(f, it) }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val n = withContext(Dispatchers.IO) {
                try { ctx.contentResolver.openInputStream(uri)?.use { ws.importZip(project, it) } ?: 0 } catch (e: Exception) { -1 }
            }
            if (n > 0) {
                if (ws.list(project).any { it.endsWith("manifest.json") }) {
                    mem.setMeta("type", "addon")
                    if (mem.meta()["namespace"].isNullOrBlank()) mem.setMeta("namespace", AddonKit.detectNamespace(ws, project) ?: "addon")
                    ns = mem.meta()["namespace"] ?: ns
                }
                toast("$n fichiers importés")
            } else toast("Rien importé (un ZIP, .mcaddon ou .mcpack est attendu)")
            v++; onChanged()
        }
    }

    report?.let { r ->
        AlertDialog(
            onDismissRequest = { report = null },
            title = { Text("Validation de l'addon") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (r.isEmpty()) Text("✔ Aucun problème détecté.") else r.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton(onClick = { report = null }) { Text("Fermer") } }
        )
    }
    viewing?.let { f ->
        val bin = f.endsWith(".png") || f.endsWith(".ogg")
        AlertDialog(
            onDismissRequest = { viewing = null },
            title = { Text(f.substringAfter("/"), style = MaterialTheme.typography.titleSmall) },
            text = {
                Column {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        Text(if (bin) "(fichier binaire)" else ws.readOrEmpty(f).take(4000),
                            fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { exportFile = f; fileLauncher.launch(f.substringAfterLast("/")) }) { Text("Enregistrer") }
                        TextButton(onClick = { deleting = f; viewing = null }) { Text("Supprimer") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { viewing = null }) { Text("Fermer") } }
        )
    }
    deleting?.let { f ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Supprimer ce fichier ?") },
            text = { Text(f.substringAfter("/")) },
            confirmButton = { TextButton(onClick = { ws.delete(f, true); deleting = null; v++ }) { Text("Supprimer") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Annuler") } }
        )
    }
    deletingDir?.let { d ->
        val n = dirs.firstOrNull { it.first == d }?.second ?: 0
        AlertDialog(
            onDismissRequest = { deletingDir = null },
            title = { Text("Supprimer ce dossier ?") },
            text = { Text("« $d » et ses $n fichier(s).\nTu pourras annuler avec « ↩ Annuler » juste après.") },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        ws.beginRun(project, "Suppression du dossier $d")
                        ws.deleteTracked("$project/$d")
                    } catch (e: Exception) { toast("Erreur : ${e.message}") }
                    ws.endRun(); deletingDir = null; v++; onChanged()
                }) { Text("Supprimer") }
            },
            dismissButton = { TextButton(onClick = { deletingDir = null }) { Text("Annuler") } }
        )
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(project, style = MaterialTheme.typography.headlineSmall)

        Section("Type de projet") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🧩 Addon Minecraft Bedrock", Modifier.weight(1f))
                Switch(checked = addon, onCheckedChange = { mem.setMeta("type", if (it) "addon" else "general"); v++; onChanged() })
            }
            if (addon) OutlinedTextField(ns, {
                ns = it.lowercase().filter { c -> c.isLetterOrDigit() || c == '_' }; mem.setMeta("namespace", ns)
            }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Namespace des identifiants") })
        }

        Section("Instructions pour l'agent") {
            OutlinedTextField(instr, { instr = it }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 6,
                placeholder = { Text("Ex : code en Kotlin, commentaires en français…") })
            Button(onClick = { mem.setInstructions(instr); v++ }) { Text("Enregistrer") }
        }

        Section("Mémoire de l'agent") {
            Text(if (notes.isBlank()) "Vide pour l'instant." else notes, style = MaterialTheme.typography.bodySmall)
            if (notes.isNotBlank()) TextButton(onClick = { ws.write("$project/.agent/memory.md", ""); v++ }) { Text("Effacer la mémoire") }
        }

        Section("Importer / exporter") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) { Text("📥 Importer") }
                OutlinedButton(enabled = files.isNotEmpty(), onClick = { zipLauncher.launch("$project.zip") }, modifier = Modifier.weight(1f)) { Text("📦 ZIP") }
            }
            if (addon) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = files.isNotEmpty(), onClick = { addonLauncher.launch("$project.mcaddon") }, modifier = Modifier.weight(1f)) { Text("🎮 .mcaddon") }
                    OutlinedButton(enabled = files.isNotEmpty(), onClick = { report = Validator.check(ws, project) }, modifier = Modifier.weight(1f)) { Text("✔ Valider") }
                }
            }
        }

        if (dirs.isNotEmpty()) Section("Dossiers (${dirs.size})") {
            Text("Touche 🗑 pour supprimer un dossier entier (annulable).", style = MaterialTheme.typography.bodySmall)
            dirs.take(60).forEach { (d, n) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("📁 $d · $n", Modifier.weight(1f), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { deletingDir = d }) { Text("🗑") }
                }
            }
        }

        Section("Fichiers (${files.size})") {
            if (files.isEmpty()) Text("Aucun fichier.", style = MaterialTheme.typography.bodySmall)
            files.take(200).forEach { f ->
                Text(f.substringAfter("/"), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth().clickable { viewing = f }.padding(vertical = 6.dp))
            }
        }
    }
}
