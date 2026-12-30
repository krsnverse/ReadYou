package me.ash.reader.ui.component.gecko

import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.URL

class DefineActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val term = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim().orEmpty()
        if (term.isBlank() || term.length > 100) { finish(); return }
        val prefs = getSharedPreferences("definitions", MODE_PRIVATE)
        val key = term.lowercase()
        setContent {
            val dark = isSystemInDarkTheme()
            val colors = if (Build.VERSION.SDK_INT >= 31) {
                if (dark) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
            } else if (dark) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colors) {
                var result by remember { mutableStateOf(prefs.getString(key, null) ?: when(key) {
                    "subsumption" -> "noun · The inclusion of a particular case or idea within a broader category or principle."
                    "turmoil" -> "noun · A state of confusion, uncertainty or disorder."
                    else -> null
                }) }
                var loading by remember { mutableStateOf(result == null) }
                if (loading) LaunchedEffect(key) {
                    val meaning = withContext(Dispatchers.IO) {
                        runCatching {
                            val url = URL("https://api.dictionaryapi.dev/api/v2/entries/en/" + Uri.encode(key))
                            val conn = url.openConnection().apply { connectTimeout = 5000; readTimeout = 6000 }
                            val entries = JSONArray(conn.getInputStream().bufferedReader().use { it.readText() })
                            val meanings = entries.getJSONObject(0).getJSONArray("meanings")
                            (0 until minOf(3, meanings.length())).joinToString("\n\n") { i ->
                                val m = meanings.getJSONObject(i)
                                m.getString("partOfSpeech") + " · " + m.getJSONArray("definitions").getJSONObject(0).getString("definition")
                            }
                        }.getOrNull()
                    }
                    if (!meaning.isNullOrBlank()) prefs.edit().putString(key, meaning).apply()
                    result = meaning ?: "No definition available. Check the connection or select a shorter phrase."
                    loading = false
                }
                AlertDialog(
                    onDismissRequest = { finish() },
                    title = { Text(term, style = MaterialTheme.typography.titleLarge) },
                    text = { Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                        if (loading) CircularProgressIndicator(Modifier.size(24.dp))
                        else Text(result ?: "Look up this selection in English using dictionaryapi.dev? Only the selected text is sent. Definitions are saved on this device.")
                    } },
                    confirmButton = { TextButton(onClick = { finish() }) { Text("Close") } },
                    dismissButton = { if (!loading && result?.startsWith("No definition") == true) TextButton(onClick = { loading = true }) { Text("Retry") } }
                )
            }
        }
    }
}
