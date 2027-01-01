package dev.motty.ui.voice

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.motty.ui.design.DialogAction
import dev.motty.ui.design.DialogText
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyDialog
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.Text
import dev.motty.ui.design.TextAction
import dev.motty.voice.DownloadState
import dev.motty.voice.ModelStatus
import dev.motty.voice.VoiceModels
import dev.motty.voice.megabytes

/** Settings › Voice: the speech model for the chosen language, with download, progress and delete. */
@Composable
fun SpeechModelRow() {
    val context = LocalContext.current
    val language = VoiceModels.language
    val status = VoiceModels.status(context, language)
    val stored = VoiceModels.storedBytes(context)
    var confirmDelete by remember { mutableStateOf(false) }
    val languages = spokenLanguages(language)
    Column(Modifier.testTag("speech-model")) {
        when (status) {
            ModelStatus.Ready -> ListRow(
                "Speech model",
                icon = Icons.Filled.GraphicEq,
                subtitle = "Ready for $languages · ${megabytes(stored)} on this phone",
                trailing = { TextAction("Delete", { confirmDelete = true }, color = MottyColors.destructive) },
            )
            is ModelStatus.Missing -> ListRow(
                "Speech model",
                icon = Icons.Filled.GraphicEq,
                subtitle = "${megabytes(status.bytes)} download for $languages" +
                    if (stored > 0) " · ${megabytes(stored)} already on this phone" else "",
                trailing = {
                    Row {
                        if (stored > 0) TextAction("Delete", { confirmDelete = true }, color = MottyColors.destructive)
                        TextAction("Download", { VoiceModels.download(context, language) })
                    }
                },
            )
            is ModelStatus.Failed -> ListRow(
                "Speech model",
                icon = Icons.Filled.GraphicEq,
                subtitle = "Download failed: ${status.message}",
                trailing = { TextAction("Retry", { VoiceModels.download(context, language) }) },
            )
            is ModelStatus.Downloading -> {
                val state = status.state
                ListRow(
                    "Speech model",
                    icon = Icons.Filled.GraphicEq,
                    subtitle = when (state) {
                        is DownloadState.Downloading -> "Downloading · ${state.percent}% of ${megabytes(state.total)}"
                        is DownloadState.Unpacking -> "Unpacking ${state.file.name}…"
                        else -> "Downloading…"
                    },
                    trailing = { TextAction("Cancel", VoiceModels::cancel) },
                )
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                    Meter((state as? DownloadState.Downloading)?.percent?.div(100f) ?: 1f, MottyColors.accent)
                }
            }
        }
    }
    if (confirmDelete) {
        MottyDialog(
            title = "Delete the speech models?",
            onDismissRequest = { confirmDelete = false },
            confirm = DialogAction("Delete", destructive = true) {
                confirmDelete = false
                VoiceModels.deleteAll(context)
            },
            dismiss = DialogAction("Cancel") { confirmDelete = false },
        ) {
            DialogText("Frees ${megabytes(stored)}. Dictation downloads them again when you use it next.")
        }
    }
}

/** Settings › Voice › Test transcription: dictates into this row instead of a terminal. */
@Composable
fun TestTranscriptionRow() {
    var heard by remember { mutableStateOf<String?>(null) }
    val dictation = rememberDictation("settings") { heard = it }
    DictationPrompts(dictation)
    Column(Modifier.testTag("test-transcription")) {
        ListRow(
            "Test transcription",
            icon = Icons.Filled.Mic,
            iconTint = MottyColors.accent,
            titleColor = MottyColors.accent,
            subtitle = if (heard == null) "Say something and tap ✓" else null,
            onClick = { dictation.start() },
            trailing = {},
        )
        if (dictation.active) DictationBar(dictation)
        heard?.let { text ->
            Text(text, style = MottyType.rowSubtitle, color = MottyColors.text, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp))
        }
    }
}
