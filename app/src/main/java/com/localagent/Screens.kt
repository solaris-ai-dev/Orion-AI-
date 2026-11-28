package com.localagent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// ───────────── Éléments communs ─────────────

@Composable
fun LogoImage(size: Dp, modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.logo), null, modifier.size(size).clip(CircleShape))
}

@Composable
fun ThinkingBubble(title: String, detail: String) {
    val t = rememberInfiniteTransition(label = "think")
    val rot by t.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(animation = tween(8000, easing = LinearEasing)), label = "rot")
    val pulse by t.animateFloat(
        initialValue = 0.88f, targetValue = 1.08f,
        animationSpec = infiniteRepeatable(animation = tween(1200, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse), label = "pulse")
    val glow by t.animateFloat(
        initialValue = 0.4f, targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(1200, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse), label = "glow")
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.logo), null, Modifier.fillMaxSize().scale(pulse).rotate(rot).clip(CircleShape))
        }
        Column {
            Text(title, color = MaterialTheme.colorScheme.primary.copy(alpha = glow), style = MaterialTheme.typography.titleSmall)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun TopBar(title: String, subtitle: String?, back: Boolean, onNav: () -> Unit, trailing: String? = null) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onNav) { Text(if (back) "←" else "☰", fontSize = 22.sp) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        if (trailing != null) Text(trailing, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(end = 12.dp))
    }
}

@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
fun DrawerContent(projects: List<String>, types: Map<String, String>, selected: String?,
                  onSelect: (String) -> Unit, onNew: () -> Unit, onFiles: () -> Unit, onModels: () -> Unit) {
    Column(Modifier.fillMaxHeight().padding(12.dp)) {
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LogoImage(36.dp)
            Text("LocalAgent", style = MaterialTheme.typography.titleLarge)
        }
        OutlinedButton(onClick = onNew, modifier = Modifier.fillMaxWidth()) { Text("＋  Nouveau projet") }
        Spacer(Modifier.height(12.dp))
        Text("Projets", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (projects.isEmpty()) Text("Aucun projet", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
            projects.forEach { p ->
                NavigationDrawerItem(
                    label = { Text((if (types[p] == "addon") "🧩  " else "📄  ") + p, maxLines = 1) },
                    selected = p == selected, onClick = { onSelect(p) })
            }
        }
        HorizontalDivider()
        NavigationDrawerItem(label = { Text("📂  Fichiers du projet") }, selected = false, onClick = onFiles)
        NavigationDrawerItem(label = { Text("🧠  Modèles et réglages") }, selected = false, onClick = onModels)
    }
}

@Composable
fun CreateProjectDialog(onDismiss: () -> Unit, onCreate: (String, Boolean) -> Unit) {
    var name by remember { mutableStateOf("") }
    var addon by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nouveau projet") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Nom") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = addon, onClick = { addon = true }, label = { Text("🧩 Addon Minecraft") })
                    FilterChip(selected = !addon, onClick = { addon = false }, label = { Text("Général") })
                }
                if (addon) Text("Le squelette BP/RP (manifests, script, icônes) est créé automatiquement.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onCreate(name, addon) }) { Text("Créer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}

// ───────────── Conversation ─────────────

@Composable
fun MessageItem(m: Msg) {
    val cs = MaterialTheme.colorScheme
    when (m.role) {
        "user" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(shape = RoundedCornerShape(20.dp), color = cs.surfaceVariant, modifier = Modifier.widthIn(max = 300.dp)) {
                Text(m.text, Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }
        "agent" -> SelectionContainer {
            Text(m.text, Modifier.fillMaxWidth().padding(vertical = 4.dp), style = MaterialTheme.typography.bodyLarge)
        }
        else -> Text("▸ " + m.text, Modifier.fillMaxWidth().padding(start = 4.dp),
            style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
            color = cs.onSurface.copy(alpha = 0.6f))
    }
}

@Composable
fun Composer(input: String, onChange: (String) -> Unit, enabled: Boolean, busy: Boolean, onSend: () -> Unit, onStop: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    TextField(
        value = input, onValueChange = onChange, enabled = enabled,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(28.dp), maxLines = 5,
        placeholder = { Text(if (enabled) "Écris à l'agent…" else "Charge un modèle et choisis un projet") },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = cs.surfaceVariant, unfocusedContainerColor = cs.surfaceVariant, disabledContainerColor = cs.surfaceVariant,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent),
        trailingIcon = {
            val active = busy || (enabled && input.isNotBlank())
            Box(
                Modifier.padding(end = 6.dp).size(36.dp).clip(CircleShape)
                    .background(if (active) cs.primary else cs.onSurface.copy(alpha = 0.12f))
                    .clickable(enabled = active) { if (busy) onStop() else onSend() },
                contentAlignment = Alignment.Center
            ) {
                Text(if (busy) "■" else "↑", fontWeight = FontWeight.Bold,
                    color = if (active) cs.onPrimary else cs.onSurface.copy(alpha = 0.4f))
            }
        }
    )
}

@Composable
fun ChatScreen(ready: Boolean, project: String?, addon: Boolean, chat: List<Msg>, busy: Boolean, progress: String,
               onSend: (String) -> Unit, onStop: () -> Unit, goModels: () -> Unit) {
    var input by remember { mutableStateOf("") }
    val ls = rememberLazyListState()
    LaunchedEffect(chat.size, busy) {
        val count = chat.size + (if (busy) 1 else 0)
        if (count > 0) ls.animateScrollToItem(count - 1)
    }
    val canWrite = ready && project != null
    val suggestions = if (addon) listOf(
        "Crée un item « épée de rubis » avec sa recette",
        "Ajoute un mob gobelin qui lâche des os",
        "Ajoute un système de niveaux en script",
        "Valide l'addon et corrige les erreurs"
    ) else listOf("Crée une page HTML avec un compteur", "Écris un script Python qui trie un fichier CSV")

    Column(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (chat.isEmpty()) {
                Column(Modifier.align(Alignment.Center).padding(24.dp).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LogoImage(88.dp)
                    Text("Que veux-tu créer ?", style = MaterialTheme.typography.headlineSmall)
                    when {
                        !ready -> { Text("Aucun modèle chargé.", style = MaterialTheme.typography.bodyMedium); Button(onClick = goModels) { Text("Charger un modèle") } }
                        project == null -> Text("Ouvre le menu ☰ pour créer un projet.", style = MaterialTheme.typography.bodyMedium)
                        else -> suggestions.forEach { s ->
                            Box(Modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { input = s }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                Text(s, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            } else {
                LazyColumn(state = ls, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(chat) { MessageItem(it) }
                    if (busy) item { ThinkingBubble("L'agent réfléchit…", progress) }
                }
            }
        }
        Composer(input, { input = it }, canWrite, busy,
            onSend = { onSend(input.trim()); input = "" }, onStop = onStop)
    }
}

// ───────────── Projet (fichiers, mémoire, import / export) ─────────────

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
    var exportFile by remember { mutableStateOf<String?>(null) }
    var report by remember { mutableStateOf<List<String>?>(null) }
    var instr by remember(project) { mutableStateOf(mem.instructions()) }
    var ns by remember(project) { mutableStateOf(mem.meta()["namespace"] ?: "") }
    val meta = remember(project, tick, v) { mem.meta() }
    val files = remember(project, tick, v) { ws.list(project) }
    val notes = remember(project, tick, v) { mem.notes() }
    val addon = meta["type"] == "addon"

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
    fun save(uri: android.net.Uri?, ok: String, block: (java.io.OutputStream) -> Unit) {
        if (uri == null) return
        try { ctx.contentResolver.openOutputStream(uri)?.use(block); toast(ok) } catch (e: Exception) { toast("Erreur : ${e.message}") }
    }
    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        save(uri, "ZIP enregistré") { ws.zipProject(project, it) }
    }
    val addonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val (bp, rp) = AddonKit.packs(ws, project)
        val dirs = listOf(bp, rp)
        save(uri, ".mcaddon enregistré") { ws.zipProject(project, it, if (dirs.any { d -> d.isEmpty() }) null else dirs.distinct()) }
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
            if (addon) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = files.isNotEmpty(), onClick = { addonLauncher.launch("$project.mcaddon") }, modifier = Modifier.we
