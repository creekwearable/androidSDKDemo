package com.creek.dial.sportAdjust

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mylibrary.CreekManager
import com.example.proto.Enums
import com.example.proto.Sport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** State holder for the current full-list sport-adjust protocol. */
class SportAdjustViewModel : ViewModel() {
    var isSupported by mutableStateOf<Boolean?>(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set

    val items = mutableStateListOf<Sport.sport_adjust_item>()
    private var savedItems: List<Sport.sport_adjust_item> = emptyList()

    val hasChanges: Boolean
        get() = items.size != savedItems.size || items.indices.any { index ->
            val current = items[index]
            val saved = savedItems[index]
            current.typeValue != saved.typeValue || current.isShow != saved.isShow
        }

    init {
        refresh()
    }

    fun refresh() {
        onMain {
            isLoading = true
            isSupported = null
            errorMessage = null
        }
        CreekManager.sInstance.getTable({ table ->
            onMain {
                val supported = table.hasSportAdjust() && table.sportAdjust.isSupport
                isSupported = supported
                if (supported) loadSportAdjust() else isLoading = false
            }
        }, failure = { code, message ->
            showError("Feature check failed ($code): $message")
        })
    }

    private fun loadSportAdjust() {
        onMain { isLoading = true }
        CreekManager.sInstance.getSportAdjust({ reply ->
            onMain {
                items.clear()
                items.addAll(reply.itemsList)
                savedItems = reply.itemsList.toList()
                isLoading = false
            }
        }, failure = { code, message ->
            showError("Query failed ($code): $message")
        })
    }

    fun setVisible(index: Int, visible: Boolean) {
        val item = items.getOrNull(index) ?: return
        items[index] = item.toBuilder().setIsShow(visible).build()
    }

    fun moveUp(index: Int) {
        move(index, index - 1)
    }

    fun moveDown(index: Int) {
        move(index, index + 1)
    }

    private fun move(from: Int, to: Int) {
        if (from !in items.indices || to !in items.indices) return
        val item = items.removeAt(from)
        items.add(to, item)
    }

    fun saveAll() {
        if (isLoading || !hasChanges) return
        val model = Sport.protocol_sport_adjust_operate.newBuilder()
            .setOperate(Enums.operate_type.SET)
            .addAllItems(items)
            .build()
        onMain {
            isLoading = true
            errorMessage = null
        }
        CreekManager.sInstance.setSportAdjust(model, success = {
            onMain { loadSportAdjust() }
        }, failure = { code, message ->
            showError("Save failed ($code): $message")
        })
    }

    fun clearError() {
        errorMessage = null
    }

    private fun showError(message: String) {
        onMain {
            isLoading = false
            errorMessage = message
        }
    }

    private fun onMain(block: () -> Unit) {
        viewModelScope.launch(Dispatchers.Main.immediate) { block() }
    }
}
