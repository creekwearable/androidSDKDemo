package com.creek.dial.prayer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.model.CreekPrayerConfiguration
import com.example.model.CreekPrayerResult
import com.example.model.PrayerAsrRule
import com.example.model.PrayerCalculationMethod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch

class PrayerViewModel(private val api: PrayerDemoApi = CreekPrayerDemoApi()) : ViewModel() {
    var configuration by mutableStateOf(CreekPrayerConfiguration())
        private set
    var savedConfiguration by mutableStateOf<CreekPrayerConfiguration?>(null)
        private set
    var result by mutableStateOf<CreekPrayerResult?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var status by mutableStateOf("正在读取已保存配置…")
        private set
    var error by mutableStateOf<String?>(null)
        private set
    val dirty get() = configuration != savedConfiguration
    val canRead get() = !busy && savedConfiguration != null && !dirty
    val canSend get() = canRead && result != null

    init { reloadConfiguration() }

    fun reloadConfiguration() = operation("正在读取已保存配置…") {
        result = null
        savedConfiguration = null
        val saved = api.configuration()
        configuration = saved
        savedConfiguration = saved
        status = "已读取保存的配置"
    }

    fun setAutomatic(value: Boolean) = edit(configuration.copy(automatic = value))
    fun setMethod(value: PrayerCalculationMethod) = edit(configuration.copy(method = value))
    fun setAsrRule(value: PrayerAsrRule) = edit(configuration.copy(asrRule = value))

    private fun edit(value: CreekPrayerConfiguration) {
        if (busy || value == configuration) return
        configuration = value
        result = null
        error = null
        status = if (dirty) "配置尚未保存，请先保存后读取" else "请重新读取七天数据"
    }

    fun saveConfiguration() = operation("正在保存配置…") {
        result = null
        // A failed/timeout save may still have reached Flutter; require a reload or retry.
        savedConfiguration = null
        api.configure(configuration)
        savedConfiguration = configuration
        status = "配置已保存，重启 App 后仍生效"
    }

    fun read() {
        if (!canRead) return
        operation("正在读取 Casablanca 的七天时间…") {
            result = null
            result = api.read()
            status = "七天数据读取成功，尚未下发手表"
        }
    }

    fun send() {
        if (!canSend) return
        val snapshot = result ?: return
        operation("正在检查手表支持并下发…") {
            api.send(snapshot)
            status = "手表已确认下发成功"
        }
    }

    private fun operation(message: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        status = message
        viewModelScope.launch {
            try {
                action()
            } catch (exception: TimeoutCancellationException) {
                error = "操作超时，请重试；保存配置超时后可重新读取配置确认"
                status = "操作未完成"
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                error = exception.message ?: "操作失败"
                status = "操作未完成"
            } finally {
                busy = false
            }
        }
    }
}
