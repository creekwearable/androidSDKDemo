package com.creek.dial.ringtone

import android.provider.OpenableColumns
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.example.proto.Ringtone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RingtoneScreen(
    navController: NavHostController,
    viewModel: RingtoneViewModel = viewModel()
) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val name = context.contentResolver.query(
                    uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                } ?: uri.lastPathSegment ?: "audio"
                val data = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Unable to open the selected file")
                viewModel.selectFile(name, data)
            }.onFailure { viewModel.selectFileFailed(it.message ?: "Unknown error") }
        }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                windowInsets = WindowInsets(top = 0.dp),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                ),
                title = { Text("Ringtone") },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(
                        enabled = !viewModel.isProcessing && !viewModel.isListLoading,
                        onClick = viewModel::refreshRingtones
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = !viewModel.isProcessing,
                onClick = { picker.launch(arrayOf("audio/*")) }
            ) { Text("Select audio file") }
            Text(viewModel.selectedName ?: "No file selected")
            Text(
                "Audio longer than 10 seconds will be trimmed during conversion.",
                style = MaterialTheme.typography.bodySmall
            )
            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = viewModel.canUpload,
                onClick = viewModel::uploadRingtone
            ) { Text(if (viewModel.isProcessing) "Processing..." else "Upload ringtone") }
            LinearProgressIndicator(
                progress = { viewModel.progress / 100f },
                modifier = Modifier.fillMaxWidth()
            )
            Text(viewModel.status, style = MaterialTheme.typography.bodySmall)
            Text("Device ringtones", style = MaterialTheme.typography.titleLarge)
            val info = viewModel.ringtoneInfo
            Text(
                if (info == null) "Total: --   Remaining: --" else
                    "Total: ${viewModel.formatSize(info.totolSize.toLong())}   " +
                        "Remaining: ${viewModel.formatSize(info.remainSize.toLong())}",
                style = MaterialTheme.typography.bodySmall
            )
            if (viewModel.isListLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
            }
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(viewModel.ringtoneItems, key = { it.ringtoneId }) { item ->
                    RingtoneRow(viewModel, item)
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun RingtoneRow(
    viewModel: RingtoneViewModel,
    item: Ringtone.protocol_ringtone_item
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(viewModel.ringtoneName(item), style = MaterialTheme.typography.bodyLarge)
            Text(
                "${if (item.isCustom) "Custom" else "Built-in"} · " +
                    "${String.format("%.1f", item.durationMs / 1000.0)} s · " +
                    viewModel.formatSize(item.fileSize.toLong()) +
                    if (item.isDefault) " · Default" else "",
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (!item.isDefault) {
            TextButton(
                enabled = !viewModel.isProcessing,
                onClick = { viewModel.setDefault(item) }
            ) { Text("Set") }
        }
        if (item.isCustom) {
            TextButton(
                enabled = !viewModel.isProcessing,
                onClick = { viewModel.delete(item) }
            ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        }
    }
}
