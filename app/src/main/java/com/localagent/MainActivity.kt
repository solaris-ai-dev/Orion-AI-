package com.localagent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val ws = Workspace(filesDir.resolve("workspace"))
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { Home(ws) } } }
    }
}

@Composable
fun Home(ws: Workspace) {
    var name by remember { mutableStateOf("") }
    var projects by remember { mutableStateOf(ws.projects()) }
    Column(Modifier.padding(16.dp).statusBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Projets", style = MaterialTheme.typography.headlineMedium)
        Text("Moteur IA : non intégré (étape suivante : llama.cpp)", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(name, { name = it }, label = { Text("Nom du projet") })
        Button(onClick = { if (name.isNotBlank()) { ws.createProject(name); projects = ws.projects(); name = "" } }) { Text("Créer") }
        projects.forEach { Text("• $it") }
    }
}
