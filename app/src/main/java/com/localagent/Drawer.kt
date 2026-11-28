package com.localagent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun DrawerContent(projects: List<String>, types: Map<String, String>, selected: String?, serverOn: Boolean,
                  onSelect: (String) -> Unit, onNew: () -> Unit, onNewChat: () -> Unit,
                  onFiles: () -> Unit, onModels: () -> Unit, onServer: () -> Unit) {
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
        NavigationDrawerItem(label = { Text("💬  Nouvelle conversation") }, selected = false, onClick = onNewChat)
        NavigationDrawerItem(label = { Text("📂  Fichiers et historique") }, selected = false, onClick = onFiles)
        NavigationDrawerItem(label = { Text("🧠  Modèles et réglages") }, selected = false, onClick = onModels)
        NavigationDrawerItem(
            label = { Text(if (serverOn) "🌐  Serveur actif : http://127.0.0.1:${LocalServer.PORT}" else "🌐  Serveur local (désactivé)") },
            selected = serverOn, onClick = onServer)
    }
}
