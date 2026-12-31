package me.ash.reader.infrastructure.android

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.Html
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextLanguage
import androidx.annotation.RequiresApi
import androidx.core.content.getSystemService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import me.ash.reader.infrastructure.di.ApplicationScope
import timber.log.Timber
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TextToSpeechManager @Inject constructor(
    @ApplicationContext
    private val context: Context,
    @ApplicationScope
    private val coroutineScope: CoroutineScope
) {


    private val _stateFlow = MutableStateFlow<State>(State.Idle)
    val stateFlow = _stateFlow.asStateFlow()

    var state
        get() = stateFlow.value
        private set(value) {
            _stateFlow.value = value
        }

    private val tts: TextToSpeech = initTts()

    private fun initTts(): TextToSpeech {
        return TextToSpeech(context, TextToSpeech.OnInitListener {
            when (it) {
                TextToSpeech.SUCCESS -> {}
                else -> {
                    state = State.Error
                    Timber.e("TextToSpeech initialization failed $it")
                }
            }
        })
    }

    sealed interface State {
        object Idle : State
        object Preparing : State
        class Reading(val current: Int, val total: Int) : State {
            val progress: Float
                get() = current.toFloat() / total
        }

        object Error : State
    }


    private val preferences = context.getSharedPreferences("narration", Context.MODE_PRIVATE)

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun NarratorSheet(dismiss: () -> Unit) {
        val activity = LocalContext.current
        val voices = remember { availableVoices() }
        val choices = listOf<android.speech.tts.Voice?>(null) + voices
        var index by remember { mutableIntStateOf(voices.indexOfFirst { it.name == preferences.getString("voice",null) } + 1) }
        val labels = remember {
            val counts = mutableMapOf<String,Int>()
            choices.map { voice ->
                if (voice == null) "Automatic" else {
                    val language = voice.locale.getDisplayName(Locale.ENGLISH)
                    val kind = if (voice.isNetworkConnectionRequired) "Online" else "Offline"
                    val key = "$language · $kind"
                    val number = (counts[key] ?: 0)+1
                    counts[key] = number
                    "$key · $number"
                }
            }
        }
        DisposableEffect(Unit) {
            stop()
            onDispose { stop() }
        }
        ModalBottomSheet(onDismissRequest=dismiss,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
            Column(Modifier.fillMaxWidth().padding(horizontal=20.dp)) {
                Text("Narrator",style=MaterialTheme.typography.headlineSmall)
                Text("Online voices send text to your speech provider.",style=MaterialTheme.typography.bodySmall,
                    color=MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.heightIn(max=360.dp).weight(1f,fill=false)) {
                    itemsIndexed(labels) { i,label ->
                        Row(Modifier.fillMaxWidth().selectable(selected=index==i,onClick={index=i;stop()})
                            .heightIn(min=52.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                            RadioButton(selected=index==i,onClick=null)
                            Text(label,modifier=Modifier.padding(start=14.dp),style=MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    TextButton(onClick={installVoices(activity)}) { Text("Add voices") }
                    TextButton(onClick={
                        tts.setOnUtteranceProgressListener(null)
                        val voice=choices[index] ?: tts.defaultVoice
                        if(voice!=null && tts.setVoice(voice)==TextToSpeech.SUCCESS)
                            tts.speak("Good morning. Today we explore India's economy, from Delhi to the coast.",TextToSpeech.QUEUE_FLUSH,null,"preview")
                        else android.widget.Toast.makeText(activity,"Voice unavailable",android.widget.Toast.LENGTH_SHORT).show()
                    }) { Text("Preview") }
                    Button(onClick={preferences.edit().putString("voice",choices[index]?.name).apply();dismiss()}) { Text("Save") }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    private fun availableVoices(): List<android.speech.tts.Voice> {
        val voices = tts.voices.orEmpty().filter {
            it.locale.language == "en" && "notInstalled" !in it.features.orEmpty()
        }.sortedWith(compareByDescending<android.speech.tts.Voice> { it.locale.country == "IN" }
            .thenByDescending { it.quality }.thenBy { it.name })
        return voices
    }

    private fun installVoices(activity: Context) {
                runCatching {
                    activity.startActivity(android.content.Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
                        .setPackage(tts.defaultEngine))
                }.onFailure {
                    runCatching { activity.startActivity(android.content.Intent("com.android.settings.TTS_SETTINGS")) }
                        .onFailure { android.widget.Toast.makeText(activity, "Open Android text-to-speech settings", android.widget.Toast.LENGTH_LONG).show() }
                }

    }

    fun readRendered(text: String) {
        coroutineScope.launch { readText(text.replace('\uFFFC', ' ')) }
    }

    fun readHtml(htmlContent: String) {
        coroutineScope.launch {
            val plainText = Html.fromHtml(htmlContent, Html.FROM_HTML_MODE_LEGACY).toString()
            readText(plainText)
        }
    }

    private fun readText(text: String) {
        stop()

        if (state != State.Idle) return

        state = State.Preparing

        val chosen = preferences.getString("voice", null)
        val selected = tts.voices.orEmpty().firstOrNull { it.name == chosen }
        if (selected != null && tts.setVoice(selected) == TextToSpeech.SUCCESS) {
            // Explicit voice takes precedence over automatic language detection.
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val detected = context.detectLocaleFromText(text.take(500)).firstOrNull()?.locale
            val local = Locale.getDefault()
            val target = detected?.takeIf { it.language != local.language } ?: local
            runCatching {
                if (tts.setLanguage(target) >= TextToSpeech.LANG_AVAILABLE) {
                    val current = tts.voice
                    val best = tts.voices.orEmpty()
                        .filter { it.locale.language == target.language &&
                            !it.isNetworkConnectionRequired && "notInstalled" !in it.features.orEmpty() }
                        .maxWithOrNull(compareBy<android.speech.tts.Voice>(
                            { it.locale.country == target.country }, { it.quality },
                            { it == current }, { -it.latency }
                        ))
                    if (best != null) tts.setVoice(best)
                }
            }
        }

        val textSegments = text.lines().filterNot { it.isBlank() }
            .flatMap { it.chunked(TextToSpeech.getMaxSpeechInputLength().coerceAtMost(3500)) }
        if (textSegments.isEmpty()) { state = State.Idle; return }
        val total = textSegments.size
        state = State.Reading(0, total)

        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                state = State.Reading(utteranceId?.toIntOrNull() ?: 0, total)
            }

            override fun onDone(utteranceId: String?) {
                val index = utteranceId?.toIntOrNull() ?: 0
                val cur = state
                if (cur is State.Reading && index >= cur.total) {
                    state = State.Idle
                }
            }

            override fun onError(utteranceId: String?) {
                state = State.Error
            }
        })

        textSegments.forEachIndexed { index, text ->
            tts.speak(text, TextToSpeech.QUEUE_ADD, null, (index + 1).toString())
        }
    }

    fun stop() {
        tts.stop()
        state = State.Idle
    }
}

@RequiresApi(Build.VERSION_CODES.Q)
private fun Context.detectLocaleFromText(
    text: CharSequence,
    minConfidence: Float = 80.0f,
): Sequence<LocaleWithConfidence> {
    val textClassificationManager =
        getSystemService<TextClassificationManager>() ?: return emptySequence()
    val textClassifier = textClassificationManager.textClassifier

    val textRequest = TextLanguage.Request.Builder(text).build()
    val detectedLanguage = textClassifier.detectLanguage(textRequest)

    return sequence {
        for (i in 0 until detectedLanguage.localeHypothesisCount) {
            val localeDetected = detectedLanguage.getLocale(i)
            val confidence = detectedLanguage.getConfidenceScore(localeDetected) * 100.0f
            if (confidence >= minConfidence) {
                yield(
                    LocaleWithConfidence(
                        locale = localeDetected.toLocale(),
                        confidence = confidence,
                    ),
                )
            }
        }
    }
}

data class LocaleWithConfidence(
    val locale: Locale,
    val confidence: Float,
)