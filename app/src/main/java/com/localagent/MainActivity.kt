package com.localagent
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val ws = Workspace(filesDir.resolve("workspace"))
        val mm = ModelManager(filesDir)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { App(ws, mm) } } }
    }
}

@Composable
fun App(ws: Workspace, mm: ModelManager) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine = remember { LlamaEngine() }
    val agent = remember { Agent(engine, ws) }
    var hasModel by remember { mutableStateOf(mm.exists()) }
    var progress by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var projects by remember { mutableStateOf(ws.projects()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var files by remember { mutableStateOf(listOf<String>()) }
    var task by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    val log = remember { mutableStateListOf<String>() }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Télécharger le modèle ?") },
        text = { Text("${ModelManager.NAME}\nTaille : ~${ModelManager.SIZE_MB} Mo\nRAM estimée : ~1 Go\nEspace requis : ~${ModelManager.SIZE_MB} Mo\nCompatibilité : bonne pour 4 Go de RAM\n\nUn accès Internet est nécessaire (Wi-Fi conseillé).") },
        confirmButton = { TextButton(onClick = {
            confirm = false
            scope.launch {
                progress = "Démarrage..."
                val err = withContext(Dispatchers.IO) { mm.download { p -> progress = "Téléchargement : $p %" } }
                progress = err; hasModel = mm.exists()
            }
        }) { Text("Télécharger") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Annuler") } }
    )

    Column(Modifier.padding(16.dp).statusBarsPadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("LocalAgent", style = MaterialTheme.typography.headlineMedium)
        if (!hasModel) {
            Text("Aucun modèle installé.")
            Button(onClick = { confirm = true }) { Text("Télécharger le modèle") }
            progress?.let { Text(it) }
        } else if (!loaded) {
            Button(enabled = !busy, onClick = { scope.launch {
                busy = true; status = "Chargement..."
                val ok = withContext(Dispatchers.IO) { engine.load(mm.file().path) }
                loaded = ok; status = if (ok) "Modèle prêt" else "Échec du chargement"; busy = false
            } }) { Text("Charger le modèle") }
            if (status.isNotEmpty()) Text(status)
        } else {
            Text(status)
            Text("Projet : ${selected ?: "aucun (touche un projet plus bas)"}")
            OutlinedTextField(task, { task = it }, label = { Text("Tâche") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy && selected != null && task.isNotBlank(), onClick = {
                    val p = selected!!; val t = task
                    scope.launch {
                        busy = true; log.clear(); output = ""
                        val svc = Intent(ctx, AgentService::class.java)
                        try { ctx.startForegroundService(svc) } catch (_: Exception) {}
                        try {
                            withContext(Dispatchers.IO) {
                                agent.run(p, t, { log.add(it) }, { output += it })
                            }
                        } catch (e: Exception) { log.add("Erreur : ${e.message}") }
                        ctx.stopService(svc)
                        files = ws.list(p); busy = false
                    }
                }) { Text("Lancer l'agent") }
                if (busy) OutlinedButton(onClick = { agent.stop() }) { Text("Stop") }
            }
            if (log.isNotEmpty()) Text("Actions", style = MaterialTheme.typography.titleMedium)
            log.forEach { Text("• $it") }
            if (output.isNotEmpty()) Text(output, style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider()
        Text("Projets", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(name, { name = it }, label = { Text("Nom du projet") })
        Button(onClick = { if (name.isNotBlank()) { ws.createProject(name); projects = ws.projects(); name = "" } }) { Text("Créer") }
        projects.forEach { p ->
            TextButton(onClick = { selected = p; files = ws.list(p) }) { Text(if (p == selected) "▶ $p" else p) }
        }
        if (files.isNotEmpty()) { Text("Fichiers", style = MaterialTheme.typography.titleMedium); files.forEach { Text(it, style = MaterialTheme.typography.bodySmall) } }
    }
}
