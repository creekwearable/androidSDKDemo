package com.creek.dial.prayer

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.example.model.PrayerAsrRule
import com.example.model.PrayerCalculationMethod
import com.example.model.PrayerDay
import com.example.mylibrary.CreekManager
import com.example.proto.PrayerSwitch
import com.example.model.PrayerTimeSource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrayerScreen(navController: NavHostController, model: PrayerViewModel = viewModel()) {
    val reminder = remember { ReminderState() }
    LaunchedEffect(reminder) { reminder.read() }
    Scaffold(topBar = {
        CenterAlignedTopAppBar(
            windowInsets = WindowInsets(top = 0.dp),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            title = { Text("Prayer · 七天祈祷时间") },
            navigationIcon = {
                IconButton(onClick = { navController.navigateUp() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            }
        )
    }) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(reminder.status, Modifier.weight(1f))
                    if (reminder.supported) {
                        Switch(checked = reminder.enabled, onCheckedChange = reminder::set,
                            enabled = !reminder.busy)
                    } else if (reminder.retry) {
                        TextButton(onClick = reminder::read) { Text("Retry") }
                    }
                }
            }
            item {
                Text("Casablanca · Morocco (MA)", style = MaterialTheme.typography.titleLarge)
                Text("固定测试地点：33.58831, -7.61138 · 海拔 27 m")
                Text("配置和读取无需连接手表", style = MaterialTheme.typography.bodySmall)
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("按地区自动选择规则", modifier = Modifier.weight(1f))
                    Switch(checked = model.configuration.automatic, onCheckedChange = model::setAutomatic,
                        enabled = !model.busy && model.savedConfiguration != null)
                }
                if (!model.configuration.automatic) {
                    PrayerChoice("计算方式", model.configuration.method, PrayerCalculationMethod.values().toList(),
                        !model.busy, model::setMethod)
                    PrayerChoice("晡礼规则", model.configuration.asrRule, PrayerAsrRule.values().toList(),
                        !model.busy, model::setAsrRule)
                }
                Text(if (model.dirty) "尚未保存" else "已保存配置：${model.configuration.method.name} / ${model.configuration.asrRule.name}",
                    style = MaterialTheme.typography.bodySmall)
                if (model.configuration.automatic) Text("自动模式读取时按国家选择；实际规则显示在结果中。",
                    style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = model::reloadConfiguration, enabled = !model.busy) { Text("读取配置") }
                    Button(onClick = model::saveConfiguration, enabled = !model.busy && model.dirty) { Text("保存配置") }
                }
            }
            item {
                Button(onClick = model::read, enabled = model.canRead, modifier = Modifier.fillMaxWidth()) {
                    Text("读取未来 7 天")
                }
                Button(onClick = model::send, enabled = model.canSend, modifier = Modifier.fillMaxWidth()) {
                    Text("下发给手表")
                }
                Text(model.status)
                model.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (model.busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
            model.result?.let { result ->
                item {
                    HorizontalDivider()
                    val config = result.configuration
                    Text("实际规则：${config.method.name} / ${config.asrRule.name}")
                    Text("时区：${config.location.timezoneId}")
                    Text("以下均为目标地点当地时间；读取成功后需手动下发。", style = MaterialTheme.typography.bodySmall)
                }
                items(result.days, key = { it.date }) { day -> PrayerDayCard(day) }
            }
        }
    }
}

@Composable
private fun <T : Enum<T>> PrayerChoice(label: String, selected: T, choices: List<T>, enabled: Boolean, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text("$label：${selected.name}")
        }
        DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(text = { Text(choice.name) }, onClick = { expanded = false; onSelect(choice) })
            }
        }
    }
}

@Composable
private fun PrayerDayCard(day: PrayerDay) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(day.date, style = MaterialTheme.typography.titleMedium)
            listOf("Fajr · 晨礼" to day.fajr, "Sunrise · 日出" to day.sunrise,
                "Dhuhr · 晌礼" to day.dhuhr, "Asr · 晡礼" to day.asr,
                "Maghrib · 昏礼" to day.maghrib, "Isha · 宵礼" to day.isha).forEach { (label, time) ->
                Row { Text(label, modifier = Modifier.weight(1f)); Text(time) }
            }
            val source = when (day.source) {
                PrayerTimeSource.onlineTimetable -> "服务器时间表"
                PrayerTimeSource.localCalculation -> "本地计算"
                PrayerTimeSource.suppliedTimetable -> "提供的时间表"
            }
            Text("来源：$source · UTC 偏移 ${day.utcOffsetMinutes} 分钟", style = MaterialTheme.typography.bodySmall)
            if (day.extreme.any { it }) Text("包含高纬度修正", style = MaterialTheme.typography.bodySmall)
            day.diagnostics.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

private class ReminderState {
    private val sdk = CreekManager.sInstance
    var busy by mutableStateOf(false)
    var supported by mutableStateOf(false)
    var enabled by mutableStateOf(false)
    var retry by mutableStateOf(false)
    var status by mutableStateOf("Checking prayer reminders…")

    private fun failed(code: Int, message: String) {
        busy = false
        retry = !supported
        status = "Prayer reminders ($code) $message"
    }

    fun read() {
        retry = false
        busy = true
        status = "Checking prayer reminders…"
        sdk.getTable({ table ->
            if (!table.prayerRemindSwitch.isSupport) {
                status = "Prayer reminder switch is not supported."
                busy = false
            } else {
                sdk.getPrayerSwitch({ reply ->
                    enabled = reply.switch
                    supported = true
                    busy = false
                    status = "Prayer reminders"
                }, ::failed)
            }
        }, ::failed)
    }

    fun set(value: Boolean) {
        busy = true
        val command = PrayerSwitch.protocol_prayer_switch_operate().apply {
            switch = value
        }
        sdk.setPrayerSwitch(command, {
            enabled = value
            busy = false
            status = "Prayer reminders"
        }, ::failed)
    }
}
