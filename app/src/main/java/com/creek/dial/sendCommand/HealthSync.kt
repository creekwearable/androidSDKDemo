package com.creek.dial.sendCommand

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.mylibrary.CreekManager
import com.example.mylibrary.EffortClosure
import com.example.mylibrary.SyncServerType
import com.example.proto.Enums
import com.google.gson.GsonBuilder
import java.time.LocalDate
import java.time.ZoneId

@Composable
internal fun HealthSync(modifier: Modifier) {
    val sdk = CreekManager.sInstance
    var effort by remember { mutableStateOf(true) }
    var syncing by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var start by remember { mutableStateOf(LocalDate.now()) }
    var end by remember { mutableStateOf(start) }
    var output by remember { mutableStateOf("") }
    var recovery by remember { mutableStateOf("Recovery · Waiting for raw data") }
    val showEffort: EffortClosure = { result ->
        val rows = result.data
        output = if (result.code == 0 && rows != null) {
            "Effort records · ${rows.size}\n" + GsonBuilder().setPrettyPrinting().create().toJson(rows)
        } else result.msg ?: "Query failed"
    }

    DisposableEffect(sdk) {
        sdk.recoveryRawdataListen { frames ->
            recovery = "Recovery · ${frames.size} frames · ${frames.sumOf { it.size }} bytes"
        }
        onDispose { sdk.recoveryRawdataListen(null) }
    }

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilterChip(effort, { effort = true }, { Text("Effort") }, enabled = !syncing)
            FilterChip(!effort, { effort = false }, { Text("Recovery") }, enabled = !syncing)
        }
        Button(enabled = !syncing, onClick = {
            syncing = true
            output = "Syncing…"
            sdk.syncHealthType(
                type = if (effort) Enums.sync_type.SYNC_EFFORT else Enums.sync_type.SYNC_RECOVER_RAWDATA,
                syncTriggerType = Enums.health_sync_trigger_type.HEALTH_SYNC_TRIGGER_APP_MANUAL,
                syncProgress = { output = "Syncing · $it%" },
                syncSuccess = { syncing = false; output = "Sync completed" },
                syncFailure = { syncing = false; output = "Sync failed" }
            )
        }) { Text("Sync Selected Data") }
        Text(recovery)
        DateRow("Start Date", start) {
            start = it
            if (end < start) end = start
        }
        DateRow("End Date", end, start) { end = it }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { sdk.getEffortTimeData(start.toString(), end.toString(), showEffort) }) {
                Text("Query")
            }
            TextButton(onClick = { sdk.getEffortUploadStatus(showEffort) }) { Text("Pending") }
            TextButton(onClick = { confirm = true }) { Text("Mark Uploaded") }
        }
        Text(output)
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Mark all effort records as uploaded?") },
            text = { Text("This only updates the current user’s local records. No data will be uploaded.") },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    sdk.updateDBUploadStatus(SyncServerType.effort)
                    output = "Update requested. Tap Pending to check the remaining records."
                }) { Text("Confirm") }
            }
        )
    }
}

@Composable
private fun DateRow(label: String, date: LocalDate, min: LocalDate? = null, select: (LocalDate) -> Unit) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        OutlinedButton(onClick = {
            val dialog = DatePickerDialog(context, { _, year, month, day ->
                select(LocalDate.of(year, month + 1, day))
            }, date.year, date.monthValue - 1, date.dayOfMonth)
            min?.let { dialog.datePicker.minDate = it.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }
            dialog.show()
        }) { Text(date.toString()) }
    }
}
