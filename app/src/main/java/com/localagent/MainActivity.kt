package com.localagent
import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        if (Build.VERSION.SDK_INT >= 33)
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}.launch(Manifest.permission.POST_NOTIFICATIONS)
        val ws = Workspace(filesDir.resolve("workspace"))
        setContent { AppTheme { Root(ws, ModelManager(filesDir), AppPrefs(this)) } }
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF8AB4FF), onPrimary = Color(0xFF002E6B),
            primaryContainer = Color(0xFF1F3A63), onPrimaryContainer = Color(0xFFD6E3FF),
            secondaryContainer = Color(0xFF232A36), onSecondaryContainer = Color(0xFFB8C2D4),
            background = Color(0xFF0D1117), onBackground = Color(0xFFE6EDF3),
            surface = Color(0xFF0D1117), onSurface = Color(0xFFE6EDF3),
            surfaceVariant = Color(0xFF161B22), onSurfaceVariant = Color(0xFFC9D1D9)
        ),
        content = content
    )
}

data class Msg(val role: String, val text: String) // user | agent | action

fun compat(ramMb: Int, totalMb: Int) = when {
    ramMb <= totalMb * 0.5 -> "bonne"
    ramMb <= totalMb * 0.7 -> "limite"
    else -> "déconseillée"
}

@Composable
fun Root(ws: Workspace, mm: ModelManager, prefs: AppPrefs) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine = remember { LlamaEngine() }
    val agent = remember { Agent(engine, ws) }
    var tab by remember { mutableIntStateOf(0) }
    var projects by remember { mutableStateOf(ws.projects()) }
    var project by remember { mutableStateOf(prefs.project?.takeIf { it in ws.projects() }) }
    val chat = remember { mutableStateListOf<Msg>() }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    var loadedId by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var dlId by remember { mutableStateOf<String?>(null) }
    var dlMsg by remember { mutableStateOf("") }
    val totalMb = remember {
        val mi = ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        (mi.totalMem / 1048576).toInt()
    }
    val freeMb = ctx.filesDir.usableSpace / 1048576

    fun download(m: ModelInfo) {
        scope.launch {
            dlId = m.id; dlMsg = "Démarrage…"
            val err = withContext(Dispatchers.IO) { mm.download(m) { p -> dlMsg = "Téléchargement : $p %" } }
            dlId = null; dlMsg = err ?: ""; tick++
        }
    }
    fun loadModel(m: ModelInfo) {
        scope.launch {
            loading = true; loadError = null
            val ok = withContext(Dispatchers.IO) { engine.load(mm.file(m).path, prefs.nCtx, prefs.threads) }
            loadedId = if (ok) m.id else null
            if (ok) prefs.model = m.id else loadError = "Échec du chargement (RAM insuffisante ?)"
            loading = false
        }
    }
    fun send(task: String) {
        val p = project ?: return
        scope.launch {
            busy = true; chat.add(Msg("user", task))
            val svc = Intent(ctx, AgentService::class.java)
            try { ctx.startForegroundService(svc) } catch (_: Exception) {}
            try {
                withContext(Dispatchers.IO) {
                    agent.run(p, task, prefs.maxTokens,
                        { chat.add(Msg("action", it)) }, { chat.add(Msg("agent", it)) }, { progress = it })
                }
            } catch (e: Exception) { chat.add(Msg("action", "Erreur : ${e.message}")) }
            ctx.stopService(svc); busy = false; progress = ""; tick++
        }
    }

    val tabs = listOf("💬" to "Agent", "📁" to "Projets", "🧠" to "Modèles")
    Scaffold(bottomBar = {
        NavigationBar {
            tabs.forEachIndexed { i, (icon, label) ->
                NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Text(icon) }, label = { Text(label) })
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> ChatScreen(loadedId != null, project, chat, busy, progress, ::send, { agent.stop() }, { tab = it })
                1 -> ProjectsScreen(ws, projects, project, tick,
                    onSelect = { project = it; prefs.project = it; chat.clear() },
                    onCreate = { ws.createProject(it); projects = ws.projects() })
                else -> ModelsScreen(mm, prefs, totalMb, freeMb, loadedId, loading, loadError, busy, dlId, dlMsg, tick,
                    ::download, ::loadModel, { mm.delete(it); tick++ })
            }
        }
    }
}

@Composable
fun Bubble(m: Msg) {
    val user = m.role == "user"
    val action = m.role == "action"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (user) Arrangement.End else Arrangement.Start) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = when (m.role) {
                "user" -> MaterialTheme.colorScheme.primaryContainer
                "action" -> MaterialTheme.colorScheme.secondaryContainer
                else -> MaterialTheme.colorScheme.surfaceVariant
            },
            modifier = Modifier.widthIn(max = 330.dp)
        ) {
            Text(
                m.text, Modifier.padding(12.dp),
                style = if (action) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                fontFamily = if (action) FontFamily.Monospace else null
            )
        }
    }
}

@Composable
fun ChatScreen(ready: Boolean, project: String?, chat: List<Msg>, busy: Boolean, progress: String,
               onSend: (String) -> Unit, onStop: () -> Unit, goTab: (Int) -> Unit) {
    var input by remember { mutableStateOf("") }
    val ls = rememberLazyListState()
    LaunchedEffect(chat.size) { if (chat.isNotEmpty()) ls.animateScrollToItem(chat.size - 1) }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp).imePadding()) {
        Text(
            if (project != null) "Projet : $project" else "Aucun projet sélectionné",
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(vertical = 8.dp)
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (chat.isEmpty()) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        !ready -> { Text("Aucun modèle chargé."); Button(onClick = { goTab(2) }) { Text("Aller aux modèles") } }
                        project == null -> { Text("Choisis ou crée un projet."); Button(onClick = { goTab(1) }) { Text("Aller aux projets") } }
                        else -> Text("Décris une tâche : l'agent crée et modifie les fichiers du projet.")
                    }
                }
            } else {
                LazyColumn(state = ls, verticalArrangement = Arrangement.spacedBy(8.dp)) { items(chat) { Bubble(it) } }
            }
        }
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(progress, style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), maxLines = 4,
                placeholder = { Text("Décris la tâche…") }, enabled = ready && project != null)
            if (busy) Button(onClick = onStop) { Text("Stop") }
            else Button(enabled = ready && project != null && input.isNotBlank(),
                onClick = { onSend(input.trim()); input = "" }) { Text("Envoyer") }
        }
    }
}

@Composable
fun ProjectsScreen(ws: Workspace, projects: List<String>, selected: String?, tick: Int,
                   onSelect: (String) -> Unit, onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var v by remember { mutableIntStateOf(0) }
    var viewing by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var instr by remember(selected) { mutableStateOf(selected?.let { ProjectMemory(ws, it).instructions() } ?: "") }
    val files = remember(selected, tick, v) { selected?.let { ws.list(it) } ?: emptyList() }
    val notes = remember(selected, tick, v) { selected?.let { ProjectMemory(ws, it).notes() } ?: "" }

    viewing?.let { f ->
        AlertDialog(
            onDismissRequest = { viewing = null },
            title = { Text(f.substringAfter("/")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(ws.readOrEmpty(f).take(4000), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { viewing = null }) { Text("Fermer") } },
            dismissButton = { TextButton(onClick = { deleting = f; viewing = null }) { Text("Supprimer") } }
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

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Projets", style = MaterialTheme.typography.titleLarge)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, Modifier.weight(1f), singleLine = true, label = { Text("Nouveau projet") })
            Button(onClick = { if (name.isNotBlank()) { onCreate(name); name = "" } }) { Text("Créer") }
        }
        projects.forEach { p ->
            val sel = p == selected
            Card(
                onClick = { onSelect(p) }, modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
            ) { Text((if (sel) "▶ " else "") + p, Modifier.padding(14.dp)) }
        }
        if (selected != null) {
            HorizontalDivider()
            Text("Instructions du projet", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(instr, { instr = it }, Modifier.fillMaxWidth(), minLines = 3, maxLines = 8,
                placeholder = { Text("Ex : code en Kotlin, commentaires en français…") })
            Button(onClick = { ProjectMemory(ws, selected).setInstructions(instr); v++ }) { Text("Enregistrer") }
            Text("Mémoire de l'agent", style = MaterialTheme.typography.titleMedium)
            Text(if (notes.isBlank()) "Vide pour l'instant." else notes, style = MaterialTheme.typography.bodySmall)
            if (notes.isNotBlank()) TextButton(onClick = { ws.write("$selected/.agent/memory.md", ""); v++ }) { Text("Effacer la mémoire") }
            Text("Fichiers", style = MaterialTheme.typography.titleMedium)
            if (files.isEmpty()) Text("Aucun fichier.", style = MaterialTheme.typography.bodySmall)
            files.forEach { f -> TextButton(onClick = { viewing = f }) { Text(f.substringAfter("/"), fontFamily = FontFamily.Monospace) } }
        }
    }
}

@Composable
fun ModelsScreen(mm: ModelManager, prefs: AppPrefs, totalMb: Int, freeMb: Long, loadedId: String?,
                 loading: Boolean, loadError: String?, busy: Boolean, dlId: String?, dlMsg: String, tick: Int,
                 onDownload: (ModelInfo) -> Unit, onLoad: (ModelInfo) -> Unit, onDelete: (ModelInfo) -> Unit) {
    var confirmDl by remember { mutableStateOf<ModelInfo?>(null) }
    var confirmDel by remember { mutableStateOf<ModelInfo?>(null) }
    var threads by remember { mutableIntStateOf(prefs.threads) }
    var nCtx by remember { mutableIntStateOf(prefs.nCtx) }
    var maxTok by remember { mutableIntStateOf(prefs.maxTokens) }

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

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Modèles", style = MaterialTheme.typography.titleLarge)
        Text("RAM de l'appareil : $totalMb Mo · Stockage libre : $freeMb Mo", style = MaterialTheme.typography.bodySmall)
        if (dlId == null && dlMsg.isNotEmpty()) Text(dlMsg, color = MaterialTheme.colorScheme.error)
        if (loadError != null) Text(loadError, color = MaterialTheme.colorScheme.error)
        Models.all.forEach { m ->
            val installed = mm.exists(m)
            val isLoaded = loadedId == m.id
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(m.name, style = MaterialTheme.typography.titleMedium)
                    Text(m.note, style = MaterialTheme.typography.bodySmall)
                    Text("${m.sizeMb} Mo · RAM ~${m.ramMb} Mo · compatibilité : ${compat(m.ramMb, totalMb)}", style = MaterialTheme.typography.bodySmall)
                    if (dlId == m.id) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(dlMsg, style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!installed) {
                            Button(enabled = dlId == null, onClick = { confirmDl = m }) { Text("Télécharger") }
                        } else {
                            if (isLoaded) Text("✔ Chargé", color = MaterialTheme.colorScheme.primary)
                            else Button(enabled = !loading && !busy && dlId == null, onClick = { onLoad(m) }) { Text(if (loading) "Chargement…" else "Charger") }
                            if (!isLoaded) TextButton(onClick = { confirmDel = m }) { Text("Supprimer") }
                        }
                    }
                }
            }
        }
        HorizontalDivider()
        Text("Réglages (appliqués au prochain chargement)", style = MaterialTheme.typography.titleMedium)
        Text("Threads CPU : $threads")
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
        Text("Moins de threads et de contexte = moins de batterie et de RAM, mais des réponses plus lentes.", style = MaterialTheme.typography.bodySmall)
    }
}
