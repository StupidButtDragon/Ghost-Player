package org.imdtv.iptvtv.ui.search

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.ui.theme.LocalTheme

private fun speech(prompt: String? = null) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    .apply { if (prompt != null) putExtra(RecognizerIntent.EXTRA_PROMPT, prompt) }

/** The device has its own "speak now" screen. Android TV answers for apps that aren't there with a stub that only says so. */
internal fun hasSpeechScreen(context: Context): Boolean = context.packageManager.queryIntentActivities(speech(), PackageManager.MATCH_DEFAULT_ONLY)
    .any { "stub" !in it.activityInfo.packageName }

/** The device turns speech to text for apps, without a screen of its own (many TV boxes). */
internal fun hasSpeechService(context: Context): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

/** What was heard, as a search: no full stop at the end. */
internal fun spokenQuery(heard: List<String>?): String? = heard?.firstOrNull()?.trim()?.trimEnd('.', '?', '!', '。')?.trim()?.ifEmpty { null }

/**
 * Starts listening; [onText] gets what was said. Null where the device can't do it (a Fire TV remote's microphone belongs to
 * Alexa), so no button shows. The sound goes to the device's own speech service, never to this app's makers.
 */
@Composable
fun rememberVoice(onText: (String) -> Unit): (() -> Unit)? {
    val context = LocalContext.current
    val screen = remember(context) { hasSpeechScreen(context) }
    val service = remember(context) { hasSpeechService(context) }
    if (!screen && !service) return null
    val done by rememberUpdatedState(onText)
    val prompt = stringResource(R.string.voice_prompt)
    val failed = stringResource(R.string.voice_failed)
    val refused = stringResource(R.string.voice_refused)
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    var listening by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) spokenQuery(r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS))?.let(done) ?: say(failed)
    }
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) listening = true else say(refused) }
    if (listening) Listening(prompt, onDone = { heard -> listening = false; if (heard == null) say(failed) else done(heard) }, onClose = { listening = false })
    return {
        val opened = screen && runCatching { ask.launch(speech(prompt)) }.isSuccess
        if (!opened) when {
            !service -> say(failed)
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> listening = true
            else -> allow.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

/** Our own "speak now" window over the device's speech service. */
@Composable
private fun Listening(prompt: String, onDone: (String?) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val done by rememberUpdatedState(onDone)
    var soFar by remember { mutableStateOf("") }
    DisposableEffect(Unit) {
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(b: Bundle?) = done(spokenQuery(b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)))
            override fun onPartialResults(b: Bundle?) { b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { soFar = it } }
            override fun onError(error: Int) = done(null)
            override fun onReadyForSpeech(b: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rms: Float) = Unit
            override fun onBufferReceived(b: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(type: Int, b: Bundle?) = Unit
        })
        r.startListening(speech().putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName))
        onDispose { r.destroy() }
    }
    Dialog(onClose) {
        val accent = LocalTheme.current.colors.accent
        Column(Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF101A1D)).border(1.5.dp, accent, RoundedCornerShape(18.dp)).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.ic_mic), null, tint = accent, modifier = Modifier.size(44.dp))
            Text(stringResource(R.string.voice_listening), fontSize = 20.sp, color = Color.White, modifier = Modifier.padding(top = 12.dp))
            Text(soFar.ifEmpty { prompt }, fontSize = 15.sp, color = LocalTheme.current.colors.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        }
    }
}
