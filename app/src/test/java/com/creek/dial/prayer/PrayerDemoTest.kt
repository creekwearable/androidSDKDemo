package com.creek.dial.prayer

import androidx.lifecycle.ViewModelStore
import com.example.model.*
import com.example.mylibrary.FailureArgument
import com.example.proto.Prayer
import com.example.proto.Table
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

private fun sampleResult() = CreekPrayerResult(
    PrayerResolvedConfiguration(true, PrayerCalculationMethod.morocco, PrayerAsrRule.standard,
        PrayerResolvedLocation("Casablanca", "MA", 33.58831, -7.61138, 27.0, "Africa/Casablanca")),
    emptyList(), Prayer.protocol_prayer_operate.getDefaultInstance()
)

private class FakeApi : PrayerDemoApi {
    var saved = CreekPrayerConfiguration(false, PrayerCalculationMethod.karachi, PrayerAsrRule.hanafi)
    var configureCalls = 0
    var reads = 0
    var sends = 0
    var saveError: Exception? = null
    var sendError: Exception? = null
    var readGate: CompletableDeferred<CreekPrayerResult>? = null
    override suspend fun configuration() = saved
    override suspend fun configure(value: CreekPrayerConfiguration) {
        configureCalls++
        saveError?.let { throw it }
        saved = value
    }
    override suspend fun read(): CreekPrayerResult { reads++; return readGate?.await() ?: sampleResult() }
    override suspend fun send(value: CreekPrayerResult) { sends++; sendError?.let { throw it } }
}

private class FakeSdk : PrayerDemoSdk {
    override var connected = true
    var tableValue = Table.protocol_function_table.getDefaultInstance()
    var tables = 0
    var sends = 0
    var tableError: String? = null
    var holdTable = false
    var tableCallback: ((Table.protocol_function_table) -> Unit)? = null
    var sent: Prayer.protocol_prayer_operate? = null
    override fun configuration(success: (CreekPrayerConfiguration) -> Unit, failure: FailureArgument) = success(CreekPrayerConfiguration())
    override fun configure(value: CreekPrayerConfiguration, success: () -> Unit, failure: FailureArgument) = success()
    override fun read(success: (CreekPrayerResult) -> Unit, failure: FailureArgument) = success(sampleResult())
    override fun table(success: (Table.protocol_function_table) -> Unit, failure: FailureArgument) {
        tables++
        tableCallback = success
        if (!holdTable) tableError?.let { failure(-2, it) } ?: success(tableValue)
    }
    override fun send(value: Prayer.protocol_prayer_operate, success: () -> Unit, failure: FailureArgument) {
        sends++; sent = value; success()
    }
    fun support() {
        tableValue = Table.protocol_function_table.newBuilder()
            .setPrayerOnline(Table.function_table.newBuilder().setIsSupport(true)).build()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PrayerDemoTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun setUp() { Dispatchers.setMain(dispatcher) }
    @After fun tearDown() { Dispatchers.resetMain() }

    @Test fun openingRestoresSavedPreferencesWithoutConfiguringOrSending() = runTest(dispatcher) {
        val api = FakeApi()
        val model = PrayerViewModel(api)
        runCurrent()
        assertEquals(api.saved, model.configuration)
        assertEquals(0, api.configureCalls)
        assertTrue(model.canRead)
        model.read(); runCurrent()
        assertNotNull(model.result)
        assertEquals(0, api.sends)
        assertTrue(model.canSend)
    }

    @Test fun changedRulesInvalidateResultsAndRequireSaveBeforeRead() = runTest(dispatcher) {
        val api = FakeApi()
        val model = PrayerViewModel(api)
        runCurrent(); model.read(); runCurrent()
        model.setAsrRule(PrayerAsrRule.standard)
        assertNull(model.result)
        assertFalse(model.canRead)
        model.read(); model.send(); runCurrent()
        assertEquals(1, api.reads)
        assertEquals(0, api.sends)
        model.saveConfiguration(); runCurrent()
        assertEquals(PrayerAsrRule.standard, api.saved.asrRule)
        assertTrue(model.canRead)
        assertFalse(model.canSend)
    }

    @Test fun failedSaveRequiresReloadAndFailedSendPreservesReadData() = runTest(dispatcher) {
        val api = FakeApi()
        val model = PrayerViewModel(api)
        runCurrent()
        model.setAutomatic(true)
        api.saveError = IllegalStateException("Save failed")
        model.saveConfiguration(); runCurrent()
        assertFalse(model.canRead)
        assertEquals("Save failed", model.error)
        model.reloadConfiguration(); runCurrent()
        assertEquals(api.saved, model.configuration)
        model.read(); runCurrent()
        api.sendError = IllegalStateException("该设备不支持祈祷功能")
        model.send(); runCurrent()
        assertEquals("该设备不支持祈祷功能", model.error)
        assertNotNull(model.result)
        assertTrue(model.canSend)
    }

    @Test fun leavingPageIgnoresPendingReadAndRepeatedClicksDoNotDuplicateRequests() = runTest(dispatcher) {
        val api = FakeApi().apply { readGate = CompletableDeferred() }
        val model = PrayerViewModel(api)
        val store = ViewModelStore().apply { put("prayer", model) }
        runCurrent()
        model.read(); model.read(); runCurrent()
        assertEquals(1, api.reads)
        store.clear()
        api.readGate!!.complete(sampleResult()); runCurrent()
        assertNull(model.result)
        assertEquals(0, api.sends)
    }

    @Test fun disconnectedMissingAndUnsupportedTableNeverSend() = runTest(dispatcher) {
        for (mode in 0..2) {
            val sdk = FakeSdk()
            if (mode == 0) sdk.connected = false
            if (mode == 2) sdk.tableValue = Table.protocol_function_table.newBuilder()
                .setPrayerOnline(Table.function_table.newBuilder().setIsSupport(false)).build()
            val error = runCatching { CreekPrayerDemoApi(sdk).send(sampleResult()) }.exceptionOrNull()
            assertEquals(if (mode == 0) "请先连接手表" else "该设备不支持祈祷功能", error?.message)
            assertEquals(0, sdk.sends)
        }
    }

    @Test fun supportedWatchReceivesExactPayloadAndTableFailureIsSeparate() = runTest(dispatcher) {
        val sdk = FakeSdk().apply { support() }
        val result = sampleResult()
        CreekPrayerDemoApi(sdk).send(result)
        assertSame(result.operate, sdk.sent)
        assertEquals(1, sdk.sends)
        sdk.tableError = "Table request failed"
        val error = runCatching { CreekPrayerDemoApi(sdk).send(result) }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("读取功能表"))
        assertEquals(1, sdk.sends)
    }

    @Test fun cancellationTimeoutOrDisconnectWhileCheckingTablePreventsSending() = runTest(dispatcher) {
        for (mode in 0..2) {
            val sdk = FakeSdk().apply { support(); holdTable = true }
            val task = async { runCatching { CreekPrayerDemoApi(sdk).send(sampleResult()) } }
            runCurrent()
            when (mode) {
                0 -> task.cancel()
                1 -> { advanceTimeBy(50_001); runCurrent() }
                2 -> sdk.connected = false
            }
            sdk.tableCallback!!(sdk.tableValue)
            runCurrent()
            assertEquals(0, sdk.sends)
            if (mode != 0) assertTrue(task.await().isFailure)
        }
    }
}
