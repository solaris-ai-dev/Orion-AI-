package com.localagent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
    val scope = rememberCoroutineScope()
    val engine = remember { LlamaEngine() }
    var hasModel by remember { mutableStateOf(mm.exists()) }
    var progress by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var projects by remember { mutableStateOf(ws.projects()) }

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
            OutlinedTextField(input, { input = it }, label = { Text("Message") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy && input.isNotBlank(), onClick = { scope.launch {
                    busy = true; output = ""
                    val q = input; input = ""
                    withContext(Dispatchers.IO) { engine.chat(q) { t -> output += t } }
                    busy = false
                } }) { Text("Envoyer") }
                if (busy) OutlinedButton(onClick = { engine.stop() }) { Text("Stop") }
            }
            Text(output)
        }
        HorizontalDivider()
        Text("Projets", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(name, { name = it }, label = { Text("Nom du projet") })
        Button(onClick = { if (name.isNotBlank()) { ws.createProject(name); projects = ws.projects(); name = "" } }) { Text("Créer") }
        projects.forEach { Text("• $it") }
    }
}
