package dev.motty.ui.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.motty.voice.Dictation
import dev.motty.voice.DictationState
import dev.motty.voice.DownloadState
import dev.motty.voice.ModelStatus
import dev.motty.voice.VoiceLanguage
import dev.motty.voice.VoiceModels
import dev.motty.voice.megabytes
import dev.motty.ui.design.DialogAction
import dev.motty.ui.design.DialogText
import dev.motty.ui.design.Icon
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyDialog
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.RoundIconButton
import dev.motty.ui.design.Spinner
import dev.motty.ui.design.Text
import dev.motty.ui.design.toast

/**
 * The dictation button's flow for one screen ([owner]): download the speech model if it is missing
 * (asked first), ask for the microphone with a reason, then record. [DictationPrompts] shows the
 * questions and [DictationBar] the recording; [onText] gets the transcript.
 */
class DictationLauncher internal constructor(val owner: String) {
    internal var askDownload by mutableStateOf(false)
    internal var askMicrophone by mutableStateOf(false)

    /** The user agreed to download; dictation starts when the model is ready. */
    internal var waitingForModel by mutableStateOf(false)
    internal var start: () -> Unit = {}
    internal var askMicrophoneNow: () -> Unit = {}

    /** Recording, recognizing, or downloading the model for this screen. */
    val active: Boolean
        get() = Dictation.state.owner == owner || (waitingForModel && VoiceModels.downloading)

    fun start() = start.invoke()
}

@Composable
fun rememberDictation(owner: String, onText: (String) -> Unit): DictationLauncher {
    val context = LocalContext.current
    val launcher = remember(owner) { DictationLauncher(owner) }
    val currentOnText by rememberUpdatedState(onText)
    val record = {
        Dictation.start(context, owner, onText = { currentOnText(it) }, onError = { toast(context, it) })
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) record() else toast(context, "Dictation needs the microphone. Allow it in Android's settings for motty.")
    }
    val afterModel: () -> Unit = {
        if (hasMicrophone(context)) {
            record()
        } else {
            launcher.askMicrophone = true
        }
    }
    launcher.start = start@{
        if (Dictation.busy) return@start
        when (val status = VoiceModels.status(context)) {
            ModelStatus.Ready -> afterModel()
            is ModelStatus.Downloading -> {
                launcher.waitingForModel = true
                toast(context, "The speech model is downloading")
            }
            is ModelStatus.Missing, is ModelStatus.Failed -> launcher.askDownload = true
        }
    }
    launcher.askMicrophoneNow = { permission.launch(Manifest.permission.RECORD_AUDIO) }
    // Starts the recording the user asked for once the model they agreed to download is in.
    val status = VoiceModels.status(context)
    LaunchedEffect(launcher.waitingForModel, status) {
        if (!launcher.waitingForModel) return@LaunchedEffect
        when (status) {
            ModelStatus.Ready -> {
                launcher.waitingForModel = false
                afterModel()
            }
            is ModelStatus.Failed -> {
                launcher.waitingForModel = false
                toast(context, "Download failed: ${status.message}")
            }
            is ModelStatus.Missing -> launcher.waitingForModel = false
            is ModelStatus.Downloading -> Unit
        }
    }
    return launcher
}

/** What the model of [language] recognizes, for a sentence. */
internal fun spokenLanguages(language: VoiceLanguage): String =
    if (language == VoiceLanguage.AUTO) "English and German" else language.label

private fun hasMicrophone(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** The questions before the first dictation: download the model, allow the microphone. */
@Composable
fun DictationPrompts(launcher: DictationLauncher) {
    val context = LocalContext.current
    if (launcher.askDownload) {
        val language = VoiceModels.language
        val bytes = when (val status = VoiceModels.status(context, language)) {
            is ModelStatus.Missing -> status.bytes
            is ModelStatus.Failed -> status.bytes
            else -> 0L
        }
        MottyDialog(
            title = "Download the speech model?",
            onDismissRequest = { launcher.askDownload = false },
            confirm = DialogAction("Download") {
                launcher.askDownload = false
                launcher.waitingForModel = true
                VoiceModels.download(context, language)
            },
            dismiss = DialogAction("Cancel") { launcher.askDownload = false },
        ) {
            DialogText(
                "Dictation recognizes speech on this phone with tinyasr. It needs a one-time download of " +
                    "${megabytes(bytes)} for ${spokenLanguages(language)} " +
                    "from Hugging Face. Your voice never leaves the phone.",
            )
        }
    }
    if (launcher.askMicrophone) {
        MottyDialog(
            title = "Allow the microphone",
            onDismissRequest = { launcher.askMicrophone = false },
            confirm = DialogAction("Continue") {
                launcher.askMicrophone = false
                launcher.askMicrophoneNow()
            },
            dismiss = DialogAction("Not now") { launcher.askMicrophone = false },
        ) {
            DialogText(
                "motty records only while you dictate, and the recording is turned into text on this phone. " +
                    "Nothing is stored or sent anywhere.",
            )
        }
    }
}

/** Shown while [launcher] is [DictationLauncher.active]: the download, the recording or the recognition. */
@Composable
fun DictationBar(launcher: DictationLauncher, modifier: Modifier = Modifier, container: Color = MottyColors.raised) {
    val context = LocalContext.current
    val dictation = Dictation.state
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .background(container, CircleShape)
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("dictation-bar"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            dictation is DictationState.Recording && dictation.owner == launcher.owner -> {
                Icon(Icons.Outlined.Mic, contentDescription = null, tint = MottyColors.destructive)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Listening · ${clock(dictation.seconds)}", color = MottyColors.text, style = MottyType.rowTitle)
                    Meter(dictation.level, MottyColors.destructive)
                }
                Spacer(Modifier.width(12.dp))
                RoundIconButton(Icons.Outlined.Close, "Cancel dictation", onClick = Dictation::cancel)
                Spacer(Modifier.width(8.dp))
                RoundIconButton(Icons.Outlined.Check, "Insert transcript", onClick = Dictation::stop, container = MottyColors.accent, tint = MottyColors.onAccent)
            }
            dictation is DictationState.Transcribing && dictation.owner == launcher.owner -> {
                Spinner(size = 18.dp)
                Spacer(Modifier.width(12.dp))
                Text("Transcribing…", color = MottyColors.text, style = MottyType.rowTitle, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
            }
            else -> {
                val download = VoiceModels.download
                val percent = (download as? DownloadState.Downloading)?.percent ?: 100
                Icon(Icons.Outlined.CloudDownload, contentDescription = null, tint = MottyColors.accent)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (download is DownloadState.Unpacking) "Unpacking the speech model…" else "Downloading the speech model · $percent%",
                        color = MottyColors.text,
                        style = MottyType.rowTitle,
                    )
                    Meter(percent / 100f, MottyColors.accent)
                }
                Spacer(Modifier.width(12.dp))
                RoundIconButton(Icons.Outlined.Close, "Cancel download", onClick = {
                    VoiceModels.cancel()
                    toast(context, "Download cancelled")
                })
            }
        }
    }
}

/** A thin bar filled to [fraction]. */
@Composable
internal fun Meter(fraction: Float, color: Color) {
    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(MottyColors.textTertiary.copy(alpha = 0.3f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(color))
    }
}

private fun clock(seconds: Float): String {
    val whole = seconds.toInt()
    return "%d:%02d".format(whole / 60, whole % 60)
}
