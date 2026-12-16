package com.creek.dial.calendarV2

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.example.proto.CalendarV2
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarV2Screen(
    navController: NavHostController,
    viewModel: CalendarV2ViewModel = viewModel()
) {
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        viewModel.permissionsChanged(result.values.all { it })
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                windowInsets = WindowInsets(top = 0.dp),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                ),
                title = { Text("Calendar V2") },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(
                        enabled = !viewModel.isLoading && !viewModel.isSyncing,
                        onClick = viewModel::load
                    ) { Text("Refresh") }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!viewModel.hasCalendarAccess) {
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        permissionLauncher.launch(arrayOf(
                            Manifest.permission.READ_CALENDAR,
                            Manifest.permission.WRITE_CALENDAR
                        ))
                    }
                ) { Text("Authorize system calendar") }
            }

            val limits = viewModel.snapshot
            Text(
                "System max: ${limits?.systemMax ?: "--"}   " +
                    "Local max: ${limits?.localMax ?: "--"}   " +
                    "Batch max: ${limits?.batchMax ?: "--"}",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(viewModel.status, style = MaterialTheme.typography.bodySmall)
            viewModel.errorMessage?.let { message ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        message,
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                    TextButton(onClick = viewModel::clearError) { Text("Dismiss") }
                }
            }
            if (viewModel.isLoading || viewModel.isSyncing) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                item {
                    Text("Device calendars", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "All ${viewModel.snapshot?.items?.size ?: 0} device item(s)",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                items(
                    viewModel.snapshot?.items.orEmpty(),
                    key = { "device-${it.id.toStringUtf8()}-${it.deleted}" }
                ) { item ->
                    FirmwareCalendarRow(item)
                    HorizontalDivider()
                }
                item {
                    Text(
                        "Android system calendars",
                        modifier = Modifier.padding(top = 12.dp),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        "Selected ${viewModel.selectedSystemIds.size}/${limits?.systemMax ?: 0}. " +
                            "Select events to synchronize to the device.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                items(viewModel.systemEvents, key = { it.id }) { event ->
                    SystemCalendarRow(
                        event = event,
                        selected = event.id in viewModel.selectedSystemIds,
                        enabled = !viewModel.isSyncing,
                        onToggle = { viewModel.toggleSystemEvent(event.id) }
                    )
                    HorizontalDivider()
                }
            }

            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = viewModel.hasCalendarAccess && !viewModel.isLoading && !viewModel.isSyncing,
                onClick = viewModel::syncBothDirections
            ) { Text(if (viewModel.isSyncing) "Synchronizing..." else "Sync both directions") }
        }
    }
}

@Composable
private fun FirmwareCalendarRow(item: CalendarV2.calendar_v2_item) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            item.content.toStringUtf8().ifBlank { "Untitled event" },
            style = MaterialTheme.typography.bodyLarge
        )
        Text(
            "${if (item.deleted) "Pending deletion" else formatProtocolDate(item)} · ${item.origin.name}",
            style = MaterialTheme.typography.bodySmall,
            color = if (item.deleted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (item.repeatUntilYear > 0 && item.repeatUntilMonth > 0 && item.repeatUntilDay > 0) {
            Text(
                "Repeats until ${item.repeatUntilYear}-${item.repeatUntilMonth.toString().padStart(2, '0')}-${item.repeatUntilDay.toString().padStart(2, '0')}",
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (item.overridesCount > 0) {
            Text("${item.overridesCount} occurrence override(s)", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SystemCalendarRow(
    event: SystemCalendarEvent,
    selected: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = selected, enabled = enabled, onCheckedChange = { onToggle() })
        Column(modifier = Modifier.weight(1f)) {
            Text(event.title.ifBlank { "Untitled event" }, style = MaterialTheme.typography.bodyLarge)
            Text(
                "${event.source} · ${formatMillis(event.start)}${if (event.allDay) " · All day" else ""}",
                style = MaterialTheme.typography.bodySmall
            )
            event.recurrenceEnd?.let {
                Text("Repeats until ${formatDate(it)}", style = MaterialTheme.typography.bodySmall)
            }
            if (event.occurrenceOverrides.isNotEmpty()) {
                Text("${event.occurrenceOverrides.size} occurrence override(s)", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun formatMillis(value: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(value))

private fun formatDate(value: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(value))

private fun formatProtocolDate(item: CalendarV2.calendar_v2_item): String {
    val date = Calendar.getInstance().apply {
        clear()
        set(item.startYear, item.startMonth - 1, item.startDay, item.startHour, item.startMinute)
    }.time
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(date)
}
