package com.creek.dial.calendarV2

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel

class CalendarV2ViewModel(application: Application) : AndroidViewModel(application) {
    private val syncService = CalendarV2SyncService(application.applicationContext)

    var snapshot by mutableStateOf<FirmwareCalendarSnapshot?>(null)
        private set
    var systemEvents by mutableStateOf<List<SystemCalendarEvent>>(emptyList())
        private set
    val selectedSystemIds = mutableStateListOf<String>()

    var isLoading by mutableStateOf(false)
        private set
    var isSyncing by mutableStateOf(false)
        private set
    var status by mutableStateOf("Grant calendar access, then load events")
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set

    val hasCalendarAccess: Boolean
        get() = syncService.hasCalendarAccess

    init {
        load()
    }

    fun permissionsChanged(granted: Boolean) {
        if (granted) load()
        else status = "Calendar read and write access is required for two-way sync"
    }

    fun load() {
        if (isLoading || isSyncing) return
        isLoading = true
        errorMessage = null
        status = "Loading device calendars..."
        syncService.getFirmwareSnapshot { firmwareResult ->
            firmwareResult.fold(onSuccess = { firmware ->
                snapshot = firmware
                if (!hasCalendarAccess) {
                    isLoading = false
                    status = "Device calendars loaded. Grant calendar access to read Android events."
                    return@fold
                }
                status = "Reading Android calendar..."
                syncService.getSystemEvents { systemResult ->
                    systemResult.fold(onSuccess = { events ->
                        systemEvents = events
                        val available = events.mapTo(hashSetOf()) { it.id }
                        val selected = firmware.items.asSequence()
                            .filter { !it.deleted }
                            .map { it.id.toStringUtf8() }
                            .filter { it in available }
                            .take(firmware.systemMax.coerceAtLeast(0))
                            .toList()
                        selectedSystemIds.clear()
                        selectedSystemIds.addAll(selected)
                        isLoading = false
                        status = "Loaded ${events.size} Android event(s) and ${firmware.items.size} device event(s)"
                    }, onFailure = ::showFailure)
                }
            }, onFailure = ::showFailure)
        }
    }

    fun toggleSystemEvent(id: String) {
        if (id in selectedSystemIds) {
            selectedSystemIds.remove(id)
            return
        }
        val maximum = snapshot?.systemMax ?: 0
        if (maximum <= 0 || selectedSystemIds.size >= maximum) {
            errorMessage = "The device supports up to $maximum system calendar event(s)"
            return
        }
        selectedSystemIds.add(id)
        errorMessage = null
    }

    fun syncBothDirections() {
        if (isLoading || isSyncing) return
        if (!hasCalendarAccess) {
            errorMessage = "Grant calendar read and write access first"
            return
        }
        isSyncing = true
        errorMessage = null
        status = "Synchronizing Android and device calendars..."
        syncService.sync(selectedSystemIds.toSet()) { result ->
            result.fold(onSuccess = { changes ->
                isSyncing = false
                status = "Sync complete: Android +${changes.firmwareUpserts}/-${changes.firmwareDeletes}, " +
                    "device +${changes.systemUpserts}/-${changes.systemDeletes}"
                reloadAfterSync()
            }, onFailure = ::showFailure)
        }
    }

    fun clearError() {
        errorMessage = null
    }

    private fun reloadAfterSync() {
        val completion = status
        isLoading = true
        syncService.getFirmwareSnapshot { firmwareResult ->
            firmwareResult.fold(onSuccess = { firmware ->
                snapshot = firmware
                syncService.getSystemEvents { systemResult ->
                    systemResult.fold(onSuccess = { events ->
                        systemEvents = events
                        isLoading = false
                        status = completion
                    }, onFailure = ::showFailure)
                }
            }, onFailure = ::showFailure)
        }
    }

    private fun showFailure(error: Throwable) {
        isLoading = false
        isSyncing = false
        errorMessage = error.message ?: "Unknown calendar error"
        status = "Calendar operation failed"
    }

    override fun onCleared() {
        syncService.close()
        super.onCleared()
    }
}
