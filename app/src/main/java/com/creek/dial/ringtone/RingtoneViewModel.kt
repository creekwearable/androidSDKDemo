package com.creek.dial.ringtone

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.model.CreekRingtoneModel
import com.example.mylibrary.CreekManager
import com.example.proto.Ringtone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class RingtoneViewModel : ViewModel() {
    var selectedName by mutableStateOf<String?>(null)
        private set
    private var selectedData: ByteArray? = null

    var ringtoneInfo by mutableStateOf<Ringtone.protocol_ringtone_inquire_reply?>(null)
        private set
    var isProcessing by mutableStateOf(false)
        private set
    var isListLoading by mutableStateOf(false)
        private set
    var progress by mutableStateOf(0)
        private set
    var status by mutableStateOf("Select an audio file to begin")
        private set

    val ringtoneItems: List<Ringtone.protocol_ringtone_item>
        get() = ringtoneInfo?.itemsList.orEmpty()

    val canUpload: Boolean
        get() = !isProcessing && selectedData?.isNotEmpty() == true

    init {
        refreshRingtones()
    }

    fun selectFile(name: String, data: ByteArray) {
        if (data.isEmpty()) {
            status = "The selected audio file is empty"
            return
        }
        selectedName = name
        selectedData = data
        progress = 0
        status = "Selected: ${formatSize(data.size.toLong())}"
    }

    fun selectFileFailed(message: String) {
        status = "Unable to read audio: $message"
    }

    fun refreshRingtones() {
        if (isListLoading || isProcessing) return
        isListLoading = true
        CreekManager.sInstance.getRingtoneList(model = { reply ->
            onMain {
                ringtoneInfo = reply
                isListLoading = false
                status = "Loaded ${reply.itemsCount} ringtone(s)"
            }
        }, failure = { code, message ->
            onMain {
                isListLoading = false
                status = "Unable to load ringtone list ($code): $message"
            }
        })
    }

    fun uploadRingtone() {
        val source = selectedData
        if (source == null || source.isEmpty()) {
            status = "Select an audio file first"
            return
        }
        isProcessing = true
        progress = 0
        status = "Converting audio..."
        CreekManager.sInstance.convertRingtone(source, success = { converted ->
            onMain {
                val info = ringtoneInfo
                if (info == null) {
                    finish("Ringtone storage information is unavailable. Refresh and try again.")
                    return@onMain
                }
                val remaining = info.remainSize.toLong()
                if (converted.size.toLong() > remaining) {
                    finish("Not enough space. Required: ${formatSize(converted.size.toLong())}, " +
                        "remaining: ${formatSize(remaining)}")
                    return@onMain
                }
                uploadConverted(converted)
            }
        }, failure = { code, message ->
            onMain { finish("Conversion failed ($code): $message") }
        })
    }

    private fun uploadConverted(data: ByteArray) {
        val id = System.currentTimeMillis() / 1000L
        val name = selectedName?.substringBeforeLast('.')?.ifBlank { "Ringtone" } ?: "Ringtone"
        status = "Uploading ringtone..."
        CreekManager.sInstance.uploadRingtone(
            model = CreekRingtoneModel(id, name),
            convertedData = data,
            progress = { value ->
                onMain {
                    progress = value.coerceIn(0, 100)
                    status = "Uploading: $value%"
                }
            },
            success = {
                onMain {
                    progress = 100
                    finish("Upload succeeded (ID: $id)")
                    refreshRingtones()
                }
            },
            failure = { code, message -> onMain { finish("Upload failed ($code): $message") } }
        )
    }

    fun setDefault(item: Ringtone.protocol_ringtone_item) {
        if (item.isDefault || isProcessing) return
        isProcessing = true
        status = "Setting default ringtone..."
        CreekManager.sInstance.setDefaultRingtone(item.ringtoneId.toLong(), success = {
            onMain {
                finish("Default ringtone updated")
                refreshRingtones()
            }
        }, failure = { code, message -> onMain { finish("Unable to set default ($code): $message") } })
    }

    fun delete(item: Ringtone.protocol_ringtone_item) {
        if (!item.isCustom || isProcessing) return
        isProcessing = true
        status = "Deleting custom ringtone..."
        CreekManager.sInstance.deleteCustomRingtones(listOf(item.ringtoneId.toLong()), success = {
            onMain {
                finish("Custom ringtone deleted")
                refreshRingtones()
            }
        }, failure = { code, message -> onMain { finish("Delete failed ($code): $message") } })
    }

    fun ringtoneName(item: Ringtone.protocol_ringtone_item): String =
        item.ringtoneName.toStringUtf8().trimEnd('\u0000')
            .ifBlank { "Ringtone ${item.ringtoneId}" }

    fun formatSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format("%.1f KB", bytes / 1024.0)
        else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    }

    private fun finish(message: String) {
        isProcessing = false
        status = message
    }

    private fun onMain(block: () -> Unit) {
        viewModelScope.launch(Dispatchers.Main.immediate) { block() }
    }
}
