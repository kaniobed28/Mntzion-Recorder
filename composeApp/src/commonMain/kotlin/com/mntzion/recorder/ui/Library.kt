package com.mntzion.recorder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mntzion.recorder.core.Recorder
import com.mntzion.recorder.core.RecorderState
import com.mntzion.recorder.core.Recording
import com.mntzion.recorder.core.formatSize

@Composable
internal fun Library(recorder: Recorder, state: RecorderState, modifier: Modifier) {
    var renaming by remember { mutableStateOf<Recording?>(null) }
    var deleting by remember { mutableStateOf<Recording?>(null) }

    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("RECORDINGS", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextDim)
        if (state.recordings.isEmpty()) {
            Text("Your videos will appear here.", fontSize = 13.sp, color = TextDim)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(state.recordings, key = { it.path }) { recording ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(PanelHigh)
                        .clickable { recorder.play(recording) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayGlyph()
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(recording.name.removeSuffix(".mp4"), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(formatSize(recording.sizeBytes), fontSize = 11.sp, color = TextDim)
                    }
                    SmallButton("Edit", color = Panel, onClick = { recorder.editor.open(recording) })
                    RowMenu(
                        listOf(
                            "Show in folder" to { recorder.reveal(recording) },
                            "Rename" to { renaming = recording },
                            "Delete" to { deleting = recording },
                        ),
                    )
                }
            }
        }
    }

    renaming?.let { recording ->
        var name by remember(recording) { mutableStateOf(recording.name.removeSuffix(".mp4")) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename recording", fontSize = 17.sp) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = {
                SmallButton("Rename", name.isNotBlank(), color = Accent) {
                    recorder.rename(recording, name)
                    renaming = null
                }
            },
            dismissButton = { SmallButton("Cancel") { renaming = null } },
        )
    }

    deleting?.let { recording ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this recording?", fontSize = 17.sp) },
            text = { Text("${recording.name} will be moved to the recycle bin.", fontSize = 13.sp) },
            confirmButton = {
                SmallButton("Delete", color = RecordRed) {
                    recorder.delete(recording)
                    deleting = null
                }
            },
            dismissButton = { SmallButton("Cancel") { deleting = null } },
        )
    }
}

@Composable
private fun RowMenu(entries: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(start = 6.dp)) {
        Box(
            Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).background(Panel)
                .clickable(onClickLabel = "More") { open = true },
            contentAlignment = Alignment.Center,
        ) { MoreGlyph() }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((label, action) in entries) {
                DropdownMenuItem(text = { Text(label, fontSize = 13.sp) }, onClick = {
                    open = false
                    action()
                })
            }
        }
    }
}
