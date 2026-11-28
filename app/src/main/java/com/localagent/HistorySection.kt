package com.localagent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Carte « dernière tâche » avec bouton pour remettre les fichiers dans leur état d'avant. */
@Composable
fun HistorySection(ws: Workspace, project: String?, tick: Int, onChanged: () -> Unit) {
    if (project == null) return
    var v by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    val last = remember(project, tick, v) { ws.lastRun(project) }
    if (last == null) return

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Annuler la dernière tâche ?") },
        text = { Text("« ${last.label} »\n${last.files} fichier(s) seront remis dans leur état d'avant.") },
        confirmButton = { TextButton(onClick = { ws.restoreRun(project, last.id); confirm = false; v++; onChanged() }) { Text("Annuler la tâche") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Garder") } }
    )
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Dernière tâche", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Text(last.label.ifBlank { "(sans titre)" }, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            TextButton(onClick = { confirm = true }) { Text("↩ Annuler") }
        }
    }
}
