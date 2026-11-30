package com.localagent
import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.CompletableFuture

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
            primary = Color(0xFFB08CFF), onPrimary = Color(0xFF1E0A4A),
            primaryContainer = Color(0xFF3A2670), onPrimaryContainer = Color(0xFFEADDFF),
            secondaryContainer = Color(0xFF2A2140), onSecondaryContainer = Color(0xFFD0C8E0),
            background = Color(0xFF000000), onBackground = Color(0xFFEDEAF5),
            surface = Color(0xFF000000), onSurface = Color(0xFFEDEAF5),
            surfaceVariant = Color(0xFF17151F), onSurfaceVariant = Color(0xFFD0C8E0)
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

enum class Screen { CHAT, PROJECT, MODELS }

@Composable
fun Root(ws: Workspace, mm: ModelManager, prefs: AppPrefs) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine = remember { LlamaEngine() }
    val agent = remember { Agent(engine, ws, prefs) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    var screen by remember { mutableStateOf(Screen.CHAT) }
    var showCreate by remember { mutableStateOf(false) }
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
    var serverOn by remember { mutableStateOf(LocalServer.isRunning()) }
    var delAsk by remember { mutableStateOf<List<String>?>(null) }
    var delFuture by remember { mutableStateOf<CompletableFuture<Boolean>?>(null) }
    val totalMb = remember {
        val mi = ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        (mi.totalMem / 1048576).toInt()
    }
    val freeMb = ctx.filesDir.usableSpace / 1048576
    val types = remember(projects, tick) { projects.associateWith { ProjectMemory(ws, it).meta()["type"] ?: "general" } }
    val addon = project?.let { types[it] == "addon" } == true

    LaunchedEffect(Unit) { project?.let { chat.addAll(ChatStore.load(ws, it)) } }
    BackHandler(enabled = screen != Screen.CHAT) { screen = Screen.CHAT }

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
    fun createProject(name: String, isAddon: Boolean) {
        val real = ws.createProject(name)
        val mem = ProjectMemory(ws, real)
        if (isAddon) {
            val ns = real.lowercase().filter { it.isLetterOrDigit() }.take(10).ifEmpty { "addon" }
            AddonKit.scaffold(ws, real, name.trim().ifEmpty { real }, ns, prefs.mcVersion, prefs.apiVersion)
            mem.setMeta("type", "addon"); mem.setMeta("namespace", ns)
        }
        projects = ws.projects(); project = real; prefs.project = real
        chat.clear(); screen = Screen.CHAT; tick++
    }
    /** Copie un fichier choisi dans imports/ du projet ; retourne son chemin relatif. */
    fun attach(uri: Uri): String? {
        val p = project ?: return null
        return try {
            var name = "fichier"
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (i >= 0) name = c.getString(i) ?: name
                }
            }
            name = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            if (bytes.size > 2_000_000) return null
            ws.writeBytes("$p/imports/$name", bytes)
            tick++
            "imports/$name"
        } catch (e: Exception) { null }
    }
    fun send(task: String) {
        val p = project ?: return
        val recent = chat.takeLast(8).map { it.role to it.text }
        scope.launch {
            busy = true; chat.add(Msg("user", task))
            ws.beginRun(p, task)
            val svc = Intent(ctx, AgentService::class.java)
            try { ctx.startForegroundService(svc) } catch (_: Exception) {}
            try {
                withContext(Dispatchers.IO) {
                    agent.run(p, task, prefs.maxTokens, prefs.nCtx, recent,
                        { chat.add(Msg("action", it)) }, { chat.add(Msg("agent", it)) }, { progress = it },
                        { items ->
                            val f = CompletableFuture<Boolean>()
                            delFuture = f; delAsk = items
                            try { f.get() } catch (e: Exception) { false }
                        })
                }
            } catch (e: Exception) { chat.add(Msg("action", "Erreur : ${e.message}")) }
            ws.endRun(); ChatStore.save(ws, p, chat)
            ctx.stopService(svc); busy = false; progress = ""; tick++
        }
    }

    if (showCreate) CreateProjectDialog(onDismiss = { showCreate = false }, onCreate = { n, a -> showCreate = false; createProject(n, a) })

    delAsk?.let { items ->
        AlertDialog(
            onDismissRequest = { delFuture?.complete(false); delAsk = null },
            title = { Text("Supprimer ?") },
            text = { Text("L'agent veut supprimer :\n" + items.joinToString("\n") { "• $it" } + "\n\nTu pourras annuler avec « ↩ Annuler » après la tâche.") },
            confirmButton = { TextButton(onClick = { delFuture?.complete(true); delAsk = null }) { Text("Supprimer") } },
            dismissButton = { TextButton(onClick = { delFuture?.complete(false); delAsk = null }) { Text("Refuser") } }
        )
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceVariant) {
                DrawerContent(projects, types, project, serverOn,
                    onSelect = { p ->
                        project = p; prefs.project = p
                        chat.clear(); chat.addAll(ChatStore.load(ws, p))
                        screen = Screen.CHAT; scope.launch { drawer.close() }
                    },
                    onNew = { scope.launch { drawer.close() }; showCreate = true },
                    onNewChat = {
                        chat.clear(); project?.let { ChatStore.save(ws, it, chat) }
                        screen = Screen.CHAT; scope.launch { drawer.close() }
                    },
                    onFiles = { screen = Screen.PROJECT; scope.launch { drawer.close() } },
                    onModels = { screen = Screen.MODELS; scope.launch { drawer.close() } },
                    onServer = {
                        serverOn = LocalServer.toggle(ws)
                        Toast.makeText(ctx, if (serverOn) "Serveur actif : http://127.0.0.1:${LocalServer.PORT}" else "Serveur arrêté", Toast.LENGTH_LONG).show()
                    })
            }
        }
    ) {
        Scaffold(topBar = {
            when (screen) {
                Screen.CHAT -> TopBar(project ?: "LocalAgent", if (addon) "Addon Minecraft" else null, false,
                    { scope.launch { drawer.open() } }, if (loadedId != null) "● modèle prêt" else "○ aucun modèle")
                Screen.PROJECT -> TopBar("Fichiers et historique", project, true, { screen = Screen.CHAT })
                Screen.MODELS -> TopBar("Modèles et réglages", null, true, { screen = Screen.CHAT })
            }
        }) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                when (screen) {
                    Screen.CHAT -> Column(Modifier.fillMaxSize()) {
                        if (!busy && chat.isNotEmpty()) HistorySection(ws, project, tick) { tick++ }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            ChatScreen(loadedId != null, project, addon, chat, busy, progress,
                                onSend = ::send, onStop = { agent.stop() },
                                goModels = { screen = Screen.MODELS }, onAttach = ::attach)
                        }
                    }
                    Screen.PROJECT -> Column(Modifier.fillMaxSize()) {
                        HistorySection(ws, project, tick) { tick++ }
                        Box(Modifier.weight(1f).fillMaxWidth()) { ProjectScreen(ws, project, tick) { tick++ } }
                    }
                    Screen.MODELS -> ModelsScreen(mm, prefs, totalMb, freeMb, loadedId, loading, loadError, busy, dlId, dlMsg, tick,
                        ::download, ::loadModel, { mm.delete(it); tick++ })
                }
            }
        }
    }
}
