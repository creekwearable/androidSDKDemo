package com.creek.dial.customFocusMode

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.example.mylibrary.CreekManager
import com.example.proto.CustomFocusMode

class CustomFocusModeViewModel : ViewModel() {
    var items by mutableStateOf<List<CustomFocusMode.protocol_custom_focus_mode_item>>(emptyList())
        private set
    var defaultFocusModeId by mutableStateOf(0L)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var message by mutableStateOf("Loading custom focus modes...")
        private set

    init {
        refresh()
    }

    fun refresh() {
        if (isLoading) return
        isLoading = true
        message = "Loading custom focus modes..."
        CreekManager.sInstance.getCustomFocusMode(
            model = { reply ->
                defaultFocusModeId = reply.defaultFocusModeId
                items = reply.itemsList.toList()
                isLoading = false
                message = "${items.size} custom focus mode(s)"
            },
            failure = { code, error ->
                isLoading = false
                message = "Query failed ($code): $error"
            }
        )
    }

    fun save(
        item: CustomFocusMode.protocol_custom_focus_mode_item,
        setAsDefault: Boolean,
        completed: (Boolean) -> Unit
    ) {
        isLoading = true
        message = "Saving custom focus mode..."
        val operate = CustomFocusMode.protocol_custom_focus_mode_operate.newBuilder()
            .addItems(item)
            .apply { if (setAsDefault) defaultFocusModeId = item.id }
            .build()
        CreekManager.sInstance.upsertCustomFocusMode(operate, success = {
            isLoading = false
            message = "Saved"
            completed(true)
            refresh()
        }, failure = { code, error ->
            isLoading = false
            message = "Save failed ($code): $error"
            completed(false)
        })
    }

    fun setDefault(item: CustomFocusMode.protocol_custom_focus_mode_item) {
        save(item, true) {}
    }

    fun delete(id: Long, completed: (Boolean) -> Unit = {}) {
        isLoading = true
        message = "Deleting custom focus mode..."
        CreekManager.sInstance.deleteCustomFocusMode(listOf(id), success = {
            isLoading = false
            message = "Deleted"
            completed(true)
            refresh()
        }, failure = { code, error ->
            isLoading = false
            message = "Delete failed ($code): $error"
            completed(false)
        })
    }
}

data class FocusSlotDraft(
    val enabled: Boolean = true,
    val startHour: Int = 9,
    val startMinute: Int = 0,
    val endHour: Int = 18,
    val endMinute: Int = 0,
    val repeatDays: List<Boolean> = listOf(true, true, true, true, true, false, false)
) {
    constructor(value: CustomFocusMode.custom_focus_time_slot) : this(
        enabled = value.switchFlag,
        startHour = value.startHour,
        startMinute = value.startMinute,
        endHour = value.endHour,
        endMinute = value.endMinute,
        repeatDays = if (value.repeatDaysCount >= 7) value.repeatDaysList.take(7) else when (value.repeat) {
            1 -> List(7) { true }
            2 -> listOf(true, true, true, true, true, false, false)
            3 -> listOf(false, false, false, false, false, true, true)
            else -> List(7) { false }
        }
    )

    fun toProtocol(): CustomFocusMode.custom_focus_time_slot {
        val repeat = when {
            repeatDays.all { it } -> 1
            repeatDays == listOf(true, true, true, true, true, false, false) -> 2
            repeatDays == listOf(false, false, false, false, false, true, true) -> 3
            repeatDays.any { it } -> 4
            else -> 0
        }
        return CustomFocusMode.custom_focus_time_slot.newBuilder()
            .setSwitchFlag(enabled)
            .setStartHour(startHour)
            .setStartMinute(startMinute)
            .setEndHour(endHour)
            .setEndMinute(endMinute)
            .setRepeat(repeat)
            .addAllRepeatDays(repeatDays)
            .build()
    }
}
