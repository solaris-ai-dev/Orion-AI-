package com.localagent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

private val INLINE_RE = Regex("""\*\*(.+?)\*\*|`([^`\n]+)`""")

private fun styled(s: String, codeBg: Color): AnnotatedString = buildAnnotatedString {
    var last = 0
    for (m in INLINE_RE.findAll(s)) {
        append(s.substring(last, m.range.first))
        if (m.groupValues[1].isNotEmpty()) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.groupValues[1]) }
        else withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) { append(m.groupValues[2]) }
        last = m.range.last + 1
    }
    append(s.substring(last))
}

private fun prettify(s: String) = s.lines().joinToString("\n") { l ->
    val t = l.trimStart()
    when {
        t.startsWith("### ") -> "**" + t.removePrefix("### ") + "**"
        t.startsWith("## ") -> "**" + t.removePrefix("## ") + "**"
        t.startsWith("# ") -> "**" + t.removePrefix("# ") + "**"
        t.startsWith("- ") || t.startsWith("* ") -> "• " + t.drop(2)
        else -> l
    }
}

/** Découpe un texte en morceaux (estCode, contenu) selon les blocs ```. */
private fun splitFences(t: String): List<Pair<Boolean, String>> {
    val out = mutableListOf<Pair<Boolean, String>>()
    t.split("```").forEachIndexed { i, p ->
        if (i % 2 == 0) { if (p.isNotBlank()) out.add(false to p.trim('\n')) }
        else { val body = p.substringAfter("\n", p).trimEnd(); if (body.isNotBlank()) out.add(true to body) }
    }
    return out
}

/** Texte avec gras, titres, listes et blocs de code (avec bouton Copier). */
@Composable
fun RichText(text: String) {
    val clip = LocalClipboardManager.current
    val cs = MaterialTheme.colorScheme
    val parts = remember(text) { splitFences(text) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        parts.forEach { (isCode, body) ->
            if (isCode) {
                Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFF0E0C14), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("code", style = MaterialTheme.typography.labelSmall, color = cs.onSurface.copy(alpha = 0.5f), modifier = Modifier.weight(1f))
                            Text("Copier", style = MaterialTheme.typography.labelMedium, color = cs.primary,
                                modifier = Modifier.clickable { clip.setText(AnnotatedString(body)) }.padding(4.dp))
                        }
                        Text(body, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.horizontalScroll(rememberScrollState()))
                    }
                }
            } else {
                Text(styled(prettify(body), Color(0x33FFFFFF)), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
