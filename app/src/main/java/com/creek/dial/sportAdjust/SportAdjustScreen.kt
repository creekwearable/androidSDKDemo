package com.creek.dial.sportAdjust

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.example.proto.Sport

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SportAdjustScreen(
    navController: NavHostController,
    viewModel: SportAdjustViewModel = viewModel()
) {
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                windowInsets = WindowInsets(top = 0.dp),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                ),
                title = { Text("Dynamic Sport Adjust") },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            when {
                viewModel.isLoading || viewModel.isSupported == null -> CircularProgressIndicator()
                viewModel.isSupported == false -> Text(
                    "Dynamic sport adjustment is not supported by this device.",
                    modifier = Modifier.padding(24.dp)
                )
                else -> SportAdjustContent(viewModel)
            }
        }
    }

    viewModel.errorMessage?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::clearError,
            title = { Text("Error") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = viewModel::clearError) { Text("OK") }
            }
        )
    }
}

@Composable
private fun SportAdjustContent(viewModel: SportAdjustViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Text(
            "Toggle visibility and change the order, then save the complete list.",
            style = MaterialTheme.typography.titleMedium
        )
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(top = 8.dp)
        ) {
            itemsIndexed(
                items = viewModel.items,
                key = { index, item -> "$index-${item.typeValue}" }
            ) { index, item ->
                SportAdjustRow(
                    index = index,
                    item = item,
                    canMoveUp = index > 0,
                    canMoveDown = index < viewModel.items.lastIndex,
                    onVisibleChange = { viewModel.setVisible(index, it) },
                    onMoveUp = { viewModel.moveUp(index) },
                    onMoveDown = { viewModel.moveDown(index) }
                )
                HorizontalDivider()
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                modifier = Modifier.weight(1f),
                enabled = viewModel.hasChanges && !viewModel.isLoading,
                onClick = viewModel::saveAll
            ) { Text("Save All") }
            Button(
                modifier = Modifier.weight(1f),
                enabled = !viewModel.isLoading,
                onClick = viewModel::refresh
            ) { Text("Reload") }
        }
    }
}

@Composable
private fun SportAdjustRow(
    index: Int,
    item: Sport.sport_adjust_item,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onVisibleChange: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(sportDisplayName(item), style = MaterialTheme.typography.bodyLarge)
            Text(
                "Position ${index + 1} · ${if (item.isShow) "Shown" else "Hidden"}",
                style = MaterialTheme.typography.bodySmall
            )
        }
        Switch(checked = item.isShow, onCheckedChange = onVisibleChange)
        Spacer(Modifier.width(4.dp))
        TextButton(enabled = canMoveUp, onClick = onMoveUp) { Text("↑") }
        TextButton(enabled = canMoveDown, onClick = onMoveDown) { Text("↓") }
    }
}

private fun sportDisplayName(item: Sport.sport_adjust_item): String {
    val value = item.type.name.lowercase().replace('_', ' ')
    return value.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() } +
        " (${item.typeValue})"
}
