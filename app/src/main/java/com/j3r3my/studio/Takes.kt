package com.j3r3my.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import java.io.File

@Composable
fun TakeRow(take: File, enabled: Boolean, play: () -> Unit, changed: () -> Unit,
            beforeChange: () -> Unit, report: (String) -> Unit) {
    val context = LocalContext.current
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(take.nameWithoutExtension) }

    val export = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/mp4")
    ) { uri ->
        if (uri != null) report(try {
            context.contentResolver.openOutputStream(uri)!!.use { out ->
                take.inputStream().use { it.copyTo(out) }
            }
            "Take saved."
        } catch (e: Exception) { "Couldn't save the take. Try another folder." })
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(enabled = enabled, onClick = play) { Icon(Icons.Default.PlayArrow, "Play") }
        Text(take.nameWithoutExtension, Modifier.weight(1f), color = Color.White, maxLines = 1)
        IconButton(enabled = enabled, onClick = { name = take.nameWithoutExtension; renaming = true }) {
            Icon(Icons.Default.Edit, "Rename")
        }
        IconButton(enabled = enabled, onClick = { export.launch(take.name) }) {
            Icon(Icons.Default.Download, "Export")
        }
        IconButton(enabled = enabled, onClick = { deleting = true }) { Icon(Icons.Default.Delete, "Delete") }
    }

    if (renaming) AlertDialog(
        onDismissRequest = { renaming = false },
        title = { Text("Rename take") },
        text = { OutlinedTextField(name, { name = it.take(40) }, singleLine = true) },
        confirmButton = {
            TextButton(onClick = {
                val clean = name.filter { it.isLetterOrDigit() || it in " -_" }.trim()
                val target = File(take.parentFile, "$clean.m4a")
                beforeChange()
                if (clean.isEmpty() || target.exists() || !take.renameTo(target)) {
                    report("Choose a different name.")
                }
                renaming = false
                changed()
            }) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } }
    )

    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Delete ${take.nameWithoutExtension}?") },
        text = { Text("This can't be undone.") },
        confirmButton = {
            TextButton(onClick = {
                beforeChange()
                if (!take.delete()) report("Couldn't delete the take.")
                deleting = false
                changed()
            }) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } }
    )
}
