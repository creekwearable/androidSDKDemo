package com.creek.dial.prayer

import com.example.model.CreekPrayerConfiguration
import com.example.model.CreekPrayerResult
import com.example.model.PrayerLocation
import com.example.mylibrary.ConnectionStatus
import com.example.mylibrary.CreekManager
import com.example.mylibrary.FailureArgument
import com.example.proto.Prayer
import com.example.proto.Table
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface PrayerDemoApi {
    suspend fun configuration(): CreekPrayerConfiguration
    suspend fun configure(value: CreekPrayerConfiguration)
    suspend fun read(): CreekPrayerResult
    suspend fun send(value: CreekPrayerResult)
}

internal interface PrayerDemoSdk {
    val connected: Boolean
    fun configuration(success: (CreekPrayerConfiguration) -> Unit, failure: FailureArgument)
    fun configure(value: CreekPrayerConfiguration, success: () -> Unit, failure: FailureArgument)
    fun read(success: (CreekPrayerResult) -> Unit, failure: FailureArgument)
    fun table(success: (Table.protocol_function_table) -> Unit, failure: FailureArgument)
    fun send(value: Prayer.protocol_prayer_operate, success: () -> Unit, failure: FailureArgument)
}

private class NativePrayerDemoSdk : PrayerDemoSdk {
    private val sdk get() = CreekManager.sInstance
    override val connected get() = sdk.connectStatus in setOf(
        ConnectionStatus.CONNECT, ConnectionStatus.SYNC, ConnectionStatus.SYNC_COMPLETE
    )
    override fun configuration(success: (CreekPrayerConfiguration) -> Unit, failure: FailureArgument) =
        sdk.getPrayerConfiguration(success, failure)
    override fun configure(value: CreekPrayerConfiguration, success: () -> Unit, failure: FailureArgument) =
        sdk.configurePrayer(value, success, failure)
    override fun read(success: (CreekPrayerResult) -> Unit, failure: FailureArgument) =
        sdk.getPrayerTimes(
            location = PrayerLocation.coordinates(33.58831, -7.61138, "MA", "Casablanca", 27.0),
            success = success, failure = failure
        )
    override fun table(success: (Table.protocol_function_table) -> Unit, failure: FailureArgument) =
        sdk.getTable(success, failure)
    override fun send(value: Prayer.protocol_prayer_operate, success: () -> Unit, failure: FailureArgument) =
        sdk.setPrayer(value, success, failure)
}

/** Feature gating belongs to this Demo adapter, not the SDK/protocol. */
internal class CreekPrayerDemoApi(private val sdk: PrayerDemoSdk = NativePrayerDemoSdk()) : PrayerDemoApi {
    override suspend fun configuration() = awaitReply<CreekPrayerConfiguration>("读取配置", sdk::configuration)
    override suspend fun configure(value: CreekPrayerConfiguration) = awaitReply<Unit>("保存配置") { ok, error ->
        sdk.configure(value, { ok(Unit) }, error)
    }
    override suspend fun read() = awaitReply<CreekPrayerResult>("读取七天", sdk::read)
    override suspend fun send(value: CreekPrayerResult) {
        check(sdk.connected) { "请先连接手表" }
        val table = awaitReply<Table.protocol_function_table>("读取功能表", sdk::table)
        check(table.hasPrayerOnline() && table.prayerOnline.isSupport) { "该设备不支持祈祷功能" }
        check(sdk.connected) { "手表已断开，请重新连接后下发" }
        awaitReply<Unit>("下发手表") { ok, error -> sdk.send(value.operate, { ok(Unit) }, error) }
    }
}

private suspend fun <T> awaitReply(
    operation: String,
    request: (success: (T) -> Unit, failure: FailureArgument) -> Unit
): T = withTimeout(50_000) {
    suspendCancellableCoroutine { continuation ->
        request({ value ->
            if (continuation.isActive) continuation.resume(value)
        }, { code, message ->
            if (continuation.isActive) continuation.resumeWithException(
                IllegalStateException("$operation 失败 ($code)：$message")
            )
        })
    }
}
