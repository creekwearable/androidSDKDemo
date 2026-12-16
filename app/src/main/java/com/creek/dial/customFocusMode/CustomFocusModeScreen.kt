package com.creek.dial.customFocusMode

import android.Manifest
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.example.proto.CustomFocusMode
import com.example.proto.Enums
import com.google.protobuf.ByteString

private data class ContactDraft(val name: String, val phone: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomFocusModeScreen(
    navController: NavHostController,
    viewModel: CustomFocusModeViewModel = viewModel()
) {
    var editing by remember { mutableStateOf<CustomFocusMode.protocol_custom_focus_mode_item?>(null) }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<CustomFocusMode.protocol_custom_focus_mode_item?>(null) }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                windowInsets = WindowInsets(top = 0.dp),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                title = { Text("Custom Focus Mode") },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = { TextButton(onClick = viewModel::refresh) { Text("Refresh") } }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(modifier = Modifier.fillMaxWidth(), onClick = { adding = true }) { Text("Add custom focus mode") }
            Text(viewModel.message, style = MaterialTheme.typography.bodySmall)
            if (viewModel.isLoading) CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(viewModel.items, key = { it.id }) { item ->
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(
                            item.name.toStringUtf8().ifBlank { "Focus mode ${item.id}" } +
                                if (item.id == viewModel.defaultFocusModeId) "  (Default)" else "",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text("ID ${item.id} · ${item.slotsCount} slot(s) · priority ${item.priority}", style = MaterialTheme.typography.bodySmall)
                        Text(item.modeType.name, style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(onClick = { editing = item }) { Text("Edit") }
                            TextButton(onClick = { viewModel.setDefault(item) }) { Text("Set default") }
                            TextButton(onClick = { deleting = item }) { Text("Delete") }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    if (adding || editing != null) {
        FocusEditorDialog(
            source = editing,
            currentDefaultId = viewModel.defaultFocusModeId,
            onDismiss = { adding = false; editing = null },
            onSave = { item, setDefault ->
                viewModel.save(item, setDefault) { success ->
                    if (success) { adding = false; editing = null }
                }
            },
            onDelete = editing?.let { item ->
                {
                    editing = null
                    deleting = item
                }
            }
        )
    }

    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete focus mode") },
            text = { Text("Delete ${item.name.toStringUtf8()}? This operation cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(item.id) { if (it) deleting = null } }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun FocusEditorDialog(
    source: CustomFocusMode.protocol_custom_focus_mode_item?,
    currentDefaultId: Long,
    onDismiss: () -> Unit,
    onSave: (CustomFocusMode.protocol_custom_focus_mode_item, Boolean) -> Unit,
    onDelete: (() -> Unit)?
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val modeId = remember(source) { source?.id ?: System.currentTimeMillis() }
    var name by remember(source) { mutableStateOf(source?.name?.toStringUtf8() ?: "Work") }
    var setDefault by remember(source) { mutableStateOf(source?.id == currentDefaultId) }
    var priority by remember(source) { mutableStateOf(source?.priority?.takeIf { it in listOf(80, 50, 20) } ?: 80) }
    var brightness by remember(source) { mutableStateOf((source?.brightnessPercent ?: 60).coerceIn(1, 100).toFloat()) }
    var timeout by remember(source) { mutableStateOf((source?.screenTimeoutSec ?: 15).takeIf { it in listOf(7, 10, 15, 25, 30, 45, 60) } ?: 15) }
    var contactScope by remember(source) { mutableStateOf(source?.contactScope ?: Enums.custom_focus_contact_scope_type.CONTACT_SCOPE_EVERYONE) }
    var appScope by remember(source) { mutableStateOf(source?.appScope ?: Enums.custom_focus_app_scope_type.APP_SCOPE_ALL) }
    var conflict by remember(source) { mutableStateOf(source?.conflictPolicy ?: Enums.custom_focus_conflict_policy_type.CONFLICT_POLICY_DISCARD) }
    val contacts = remember(source) { mutableStateListOf<ContactDraft>().apply { source?.contactsList?.forEach { add(ContactDraft(it.contactName.toStringUtf8(), it.phoneNumber.toStringUtf8())) } } }
    val selectedApps = remember(source) { mutableStateListOf<Enums.message_remind_type>().apply {
        addAll(source?.allowedAppsList?.filter { it != Enums.message_remind_type.NULL } ?: listOf(Enums.message_remind_type.SMS, Enums.message_remind_type.Email))
    } }
    val slots = remember(source) { mutableStateListOf<FocusSlotDraft>().apply { addAll(source?.slotsList?.map(::FocusSlotDraft) ?: listOf(FocusSlotDraft())) } }
    val flags = source?.takeIf { it.hasModeFlags() }?.modeFlags
    var silent by remember(source) { mutableStateOf(flags?.silentModeFlag ?: false) }
    var aod by remember(source) { mutableStateOf(flags?.aodFlag ?: false) }
    var wifi by remember(source) { mutableStateOf(flags?.wifiFlag ?: true) }
    var btCalling by remember(source) { mutableStateOf(flags?.btCallingFlag ?: true) }
    var powerSaving by remember(source) { mutableStateOf(flags?.powerSavingFlag ?: false) }
    var raiseToWake by remember(source) { mutableStateOf(flags?.raiseToWakeFlag ?: true) }
    var error by remember { mutableStateOf<String?>(null) }
    var appPicker by remember { mutableStateOf(false) }
    var editingSlot by remember { mutableStateOf<Int?>(null) }
    var addingSlot by remember { mutableStateOf(false) }

    val contactPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        if (uri != null) {
            var contactId: Long? = null
            var displayName = ""
            context.contentResolver.query(uri, arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) { contactId = it.getLong(0); displayName = it.getString(1).orEmpty() }
            }
            contactId?.let { id ->
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                    "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID}=?", arrayOf(id.toString()), null
                )?.use { cursor -> if (cursor.moveToFirst()) contacts += ContactDraft(displayName, cursor.getString(0).orEmpty()) }
            }
        }
    }
    val contactsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) contactPicker.launch(null) else error = "Contact permission is required"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.fillMaxWidth().heightIn(max = 760.dp),
        title = { Text(if (source == null) "Add Custom Focus Mode" else "Edit Custom Focus Mode") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).clearFocusOnBlankTap(focusManager),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Section("Basic information")
                Text("64-bit mode ID\n$modeId", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Mode name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                ChoiceButton("Priority: $priority", listOf(80, 50, 20), { it.toString() }) { priority = it }
                CheckRow("Set as default when saving", setDefault) { setDefault = it }
                Text("Mode type: FOUS_CUSTOM. Icon and color are fixed to 0.", style = MaterialTheme.typography.bodySmall)

                Section("Time slots")
                slots.forEachIndexed { index, slot ->
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(slot.summary(), modifier = Modifier.weight(1f))
                        TextButton(onClick = { editingSlot = index }) { Text("Edit") }
                        TextButton(onClick = { slots.removeAt(index) }) { Text("Delete") }
                    }
                }
                OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { addingSlot = true }) { Text("Add time slot") }

                Section("Display")
                Text("Brightness: ${brightness.toInt()}%")
                Slider(value = brightness, onValueChange = { brightness = it }, valueRange = 1f..100f)
                ChoiceButton("Screen timeout: $timeout seconds", listOf(7, 10, 15, 25, 30, 45, 60), { "$it seconds" }) { timeout = it }
                ChoiceButton("Conflict policy: ${conflict.name}", enumValues<Enums.custom_focus_conflict_policy_type>().toList().filterValid(), { it.name }) { conflict = it }

                Section("Contacts")
                ChoiceButton("Contact scope: ${contactScope.name}", enumValues<Enums.custom_focus_contact_scope_type>().toList().filterValid(), { it.name }) { contactScope = it }
                if (contactScope == Enums.custom_focus_contact_scope_type.CONTACT_SCOPE_CUSTOM) {
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
                            contactPicker.launch(null)
                        } else {
                            contactsPermission.launch(Manifest.permission.READ_CONTACTS)
                        }
                    }) { Text("Select from system contacts") }
                    contacts.forEachIndexed { index, contact ->
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("${contact.name}  ${contact.phone}", modifier = Modifier.weight(1f))
                            TextButton(onClick = { contacts.removeAt(index) }) { Text("Remove") }
                        }
                    }
                }

                Section("App messages")
                ChoiceButton("App scope: ${appScope.name}", enumValues<Enums.custom_focus_app_scope_type>().toList().filterValid(), { it.name }) { appScope = it }
                if (appScope == Enums.custom_focus_app_scope_type.FOCUS_APP_SCOPE_CUSTOM) {
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { appPicker = true }) { Text("Select allowed message types") }
                    Text(selectedApps.joinToString { it.name }, style = MaterialTheme.typography.bodySmall)
                }

                Section("Mode switches")
                SwitchRow("Silent mode", silent) { silent = it }
                SwitchRow("Always-on display (AOD)", aod) { aod = it }
                SwitchRow("Wi-Fi", wifi) { wifi = it }
                SwitchRow("Bluetooth calling", btCalling) { btCalling = it }
                SwitchRow("Power saving", powerSaving) { powerSaving = it }
                SwitchRow("Raise to wake", raiseToWake) { raiseToWake = it }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                onDelete?.let { TextButton(modifier = Modifier.fillMaxWidth(), onClick = it) { Text("Delete this focus mode") } }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                focusManager.clearFocus()
                error = validateEditor(name, contactScope, contacts, appScope, selectedApps)
                if (error == null) {
                    val item = CustomFocusMode.protocol_custom_focus_mode_item.newBuilder()
                        .setId(modeId)
                        .setName(ByteString.copyFromUtf8(name.trim()))
                        .setIcon(0).setColor(0)
                        .addAllSlots(slots.map { it.toProtocol() })
                        .setContactScope(contactScope)
                        .apply { if (contactScope == Enums.custom_focus_contact_scope_type.CONTACT_SCOPE_CUSTOM) addAllContacts(contacts.map { it.toProtocol() }) }
                        .setAppScope(appScope)
                        .apply { if (appScope == Enums.custom_focus_app_scope_type.FOCUS_APP_SCOPE_CUSTOM) addAllAllowedApps(selectedApps) }
                        .setBrightnessPercent(brightness.toInt())
                        .setScreenTimeoutSec(timeout)
                        .setConflictPolicy(conflict)
                        .setModeType(Enums.focus_mode_type.FOUS_CUSTOM)
                        .setPriority(priority)
                        .setModeFlags(CustomFocusMode.custom_focus_mode_flags.newBuilder()
                            .setSilentModeFlag(silent).setAodFlag(aod).setWifiFlag(wifi)
                            .setBtCallingFlag(btCalling).setPowerSavingFlag(powerSaving)
                            .setRaiseToWakeFlag(raiseToWake).build())
                        .build()
                    onSave(item, setDefault)
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    if (appPicker) {
        AppPickerDialog(selectedApps, onDismiss = { appPicker = false })
    }
    if (addingSlot) {
        SlotEditorDialog(FocusSlotDraft(), onDismiss = { addingSlot = false }) {
            slots += it; addingSlot = false
        }
    }
    editingSlot?.let { index ->
        if (index in slots.indices) SlotEditorDialog(slots[index], onDismiss = { editingSlot = null }) {
            slots[index] = it; editingSlot = null
        }
    }
}

@Composable
private fun AppPickerDialog(
    selected: MutableList<Enums.message_remind_type>,
    onDismiss: () -> Unit
) {
    val values = remember { enumValues<Enums.message_remind_type>().filter { it != Enums.message_remind_type.NULL && it.name != "UNRECOGNIZED" } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Allowed message types") },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 480.dp)) {
                items(values) { value ->
                    CheckRow(value.name, value in selected) { checked ->
                        if (checked && value !in selected) selected.add(value)
                        if (!checked) selected.remove(value)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
private fun SlotEditorDialog(initial: FocusSlotDraft, onDismiss: () -> Unit, onSave: (FocusSlotDraft) -> Unit) {
    var enabled by remember { mutableStateOf(initial.enabled) }
    var startHour by remember { mutableStateOf(initial.startHour.toString()) }
    var startMinute by remember { mutableStateOf(initial.startMinute.toString()) }
    var endHour by remember { mutableStateOf(initial.endHour.toString()) }
    var endMinute by remember { mutableStateOf(initial.endMinute.toString()) }
    val days = remember { mutableStateListOf<Boolean>().apply { addAll(initial.repeatDays) } }
    val labels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Time slot") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                SwitchRow("Enabled", enabled) { enabled = it }
                NumberField("Start hour", startHour) { startHour = it }
                NumberField("Start minute", startMinute) { startMinute = it }
                NumberField("End hour", endHour) { endHour = it }
                NumberField("End minute", endMinute) { endMinute = it }
                labels.forEachIndexed { index, label -> CheckRow(label, days.getOrElse(index) { false }) { days[index] = it } }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(FocusSlotDraft(
                    enabled,
                    startHour.toIntOrNull()?.coerceIn(0, 23) ?: 0,
                    startMinute.toIntOrNull()?.coerceIn(0, 59) ?: 0,
                    endHour.toIntOrNull()?.coerceIn(0, 23) ?: 0,
                    endMinute.toIntOrNull()?.coerceIn(0, 59) ?: 0,
                    days.toList()
                ))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable private fun NumberField(label: String, value: String, changed: (String) -> Unit) =
    OutlinedTextField(value, changed, label = { Text(label) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())

@Composable private fun Section(value: String) = Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))

@Composable private fun CheckRow(label: String, checked: Boolean, changed: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().clickable { changed(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, changed)
        Text(label)
    }
}

@Composable private fun SwitchRow(label: String, checked: Boolean, changed: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked, changed)
    }
}

@Composable
private fun <T> ChoiceButton(label: String, values: List<T>, valueLabel: (T) -> String, selected: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { expanded = true }) { Text(label) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            values.forEach { value -> DropdownMenuItem(text = { Text(valueLabel(value)) }, onClick = { selected(value); expanded = false }) }
        }
    }
}

private fun FocusSlotDraft.summary() = "%02d:%02d-%02d:%02d  %s".format(startHour, startMinute, endHour, endMinute, if (enabled) "On" else "Off")

private fun ContactDraft.toProtocol() = CustomFocusMode.custom_focus_contact.newBuilder()
    .setContactName(ByteString.copyFromUtf8(name.takeUtf8(64)))
    .setPhoneNumber(ByteString.copyFromUtf8(phone.takeUtf8(32))).build()

private fun validateEditor(
    name: String,
    contactScope: Enums.custom_focus_contact_scope_type,
    contacts: List<ContactDraft>,
    appScope: Enums.custom_focus_app_scope_type,
    apps: List<Enums.message_remind_type>
): String? = when {
    name.isBlank() -> "Enter a mode name"
    name.toByteArray().size > 64 -> "Mode name cannot exceed 64 UTF-8 bytes"
    contactScope == Enums.custom_focus_contact_scope_type.CONTACT_SCOPE_CUSTOM && contacts.isEmpty() -> "Select at least one contact"
    appScope == Enums.custom_focus_app_scope_type.FOCUS_APP_SCOPE_CUSTOM && apps.isEmpty() -> "Select at least one message type"
    else -> null
}

private fun String.takeUtf8(maxBytes: Int): String {
    var value = this
    while (value.toByteArray().size > maxBytes && value.isNotEmpty()) value = value.dropLast(1)
    return value
}

private fun <T : Enum<T>> List<T>.filterValid(): List<T> = filter { it.name != "UNRECOGNIZED" }

private fun Modifier.clearFocusOnBlankTap(focusManager: FocusManager) = this.then(
    Modifier.pointerInput(Unit) {
        detectTapGestures(onTap = { focusManager.clearFocus() })
    }
)
