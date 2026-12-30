package com.j3r3my.studio

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// A project is a folder holding a copy of the take, tuned vocal, beat and settings
private fun saveProject(context: Context, name: String, take: File) {
    val root = File(context.filesDir, "projects")
    val temp = File(root, ".saving")
    temp.deleteRecursively()
    check(temp.mkdirs())
    take.copyTo(File(temp, "take.m4a"))
    val wav = File(take.parentFile, "${take.nameWithoutExtension}.wav")
    if (wav.exists()) wav.copyTo(File(temp, "take.wav"))
    val beat = File(context.filesDir, "beat.track")
    if (beat.exists()) beat.copyTo(File(temp, "beat.track"))
    val sound = context.getSharedPreferences("takes", Context.MODE_PRIVATE)
    val mix = context.getSharedPreferences("tracks", Context.MODE_PRIVATE)
    File(temp, "settings.txt").writeText(listOf(
        sound.getString(take.name, ""),
        mix.getInt("offset_${take.nameWithoutExtension}", 0),
        mix.getFloat("v0", 1f), mix.getFloat("v1", 0.6f),
        mix.getBoolean("m0", false), mix.getBoolean("m1", false), mix.getInt("solo", -1)
    ).joinToString(";"))
    val folder = File(root, name)
    folder.deleteRecursively()
    check(temp.renameTo(folder))
}

// Brings a project back as a take with the project's name
private fun openProject(context: Context, name: String) {
    val folder = File(context.filesDir, "projects/$name")
    val parts = File(folder, "settings.txt").readText().split(";")
    val take = File(context.filesDir, "$name.m4a")
    File(folder, "take.m4a").copyTo(take, overwrite = true)
    take.setLastModified(System.currentTimeMillis())
    fun restore(saved: String, target: File) {
        val source = File(folder, saved)
        if (source.exists()) source.copyTo(target, overwrite = true) else target.delete()
    }
    val wav = File(context.filesDir, "$name.wav")
    restore("take.wav", wav)
    restore("beat.track", File(context.filesDir, "beat.track"))
    File(wav.path + ".undo").delete()
    File(wav.path + ".redo").delete()
    val sound = context.getSharedPreferences("takes", Context.MODE_PRIVATE).edit()
    if (parts[0].isEmpty()) sound.remove(take.name) else sound.putString(take.name, parts[0])
    sound.apply()
    context.getSharedPreferences("tracks", Context.MODE_PRIVATE).edit()
        .putInt("offset_$name", parts[1].toInt())
        .putFloat("v0", parts[2].toFloat()).putFloat("v1", parts[3].toFloat())
        .putBoolean("m0", parts[4].toBoolean()).putBoolean("m1", parts[5].toBoolean())
        .putInt("solo", parts[6].toInt()).apply()
}

@Composable
fun Projects(take: File?, enabled: Boolean, opened: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun list() = File(context.filesDir, "projects").listFiles { f -> f.isDirectory && !f.name.startsWith(".") }
        ?.map { it.name }?.sorted() ?: emptyList()
    var names by remember { mutableStateOf(list()) }
    var naming by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    val clean = name.filter { it.isLetterOrDigit() || it in " -_" }.trim()

    fun run(failure: String, job: () -> Unit, done: () -> Unit) {
        working = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { job() }
                done()
            } catch (e: Exception) {
                message = failure
            }
            working = false
        }
    }

    Text("Projects", color = Color.White)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (take != null) Button(enabled = enabled && !working, onClick = {
            name = if (take.name.startsWith("take_")) "" else take.nameWithoutExtension
            naming = true
        }) { Text("Save project") }
        names.forEach { saved ->
            OutlinedButton(enabled = enabled && !working, onClick = { chosen = saved }) { Text(saved) }
        }
    }
    if (message.isNotEmpty()) Text(message, color = Soft)
    Compress()

    if (naming && take != null) AlertDialog(
        onDismissRequest = { naming = false },
        title = { Text("Name your project") },
        text = {
            Column {
                OutlinedTextField(name, { name = it.take(30) }, singleLine = true)
                if (clean in names) Text("This replaces the saved project with that name.")
            }
        },
        confirmButton = {
            TextButton(enabled = clean.isNotEmpty(), onClick = {
                naming = false
                val project = clean
                run("Couldn't save. Check your free space.", { saveProject(context, project, take) }) {
                    names = list()
                    message = "Saved $project."
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } }
    )

    chosen?.let { project ->
        AlertDialog(
            onDismissRequest = { chosen = null },
            title = { Text(project) },
            text = { Text("Opening replaces the current beat, and any take named $project.") },
            confirmButton = {
                TextButton(onClick = {
                    chosen = null
                    run("Couldn't open that project.", { openProject(context, project) }, opened)
                }) { Text("Open") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        chosen = null
                        run("Couldn't delete it.", {
                            check(File(context.filesDir, "projects/$project").deleteRecursively())
                        }) { names = list() }
                    }) { Text("Delete project") }
                    TextButton(onClick = { chosen = null }) { Text("Cancel") }
                }
            }
        )
    }
}
