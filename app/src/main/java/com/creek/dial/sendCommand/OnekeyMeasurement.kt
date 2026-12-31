package com.creek.dial.sendCommand

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.mylibrary.CreekManager
import com.example.proto.OnekeyMeasure

@Composable
internal fun OnekeyMeasurement(modifier: Modifier) {
    val sdk = CreekManager.sInstance
    var timeout by remember { mutableStateOf(90) }
    var ready by remember { mutableStateOf(false) }
    var measuring by remember { mutableStateOf(false) }
    var stopping by remember { mutableStateOf(false) }
    var remaining by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf("Reading measurement duration…") }
    var reading by remember { mutableStateOf<OnekeyMeasure.protocol_onekey_measure_inquire_reply?>(null) }

    DisposableEffect(sdk) {
        sdk.getFirmware({ info ->
            timeout = info.onekeyMeasureTime.takeIf { it > 0 } ?: 90
            ready = true
            status = if (info.onekeyMeasureTime > 0) "Watch duration · $timeout s" else "Default duration · 90 s"
        }, { _, _ ->
            ready = true
            status = "Default duration · 90 s"
        })
        onDispose { if (measuring) sdk.stopOnekeyMeasure() }
    }

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(status)
        Button(enabled = ready && !stopping, onClick = {
            if (measuring) {
                stopping = true
                measuring = false
                status = "Stopping…"
                sdk.stopOnekeyMeasure({
                    stopping = false
                    status = "Stopped"
                }, { _, message ->
                    stopping = false
                    status = message
                })
            } else {
                measuring = true
                status = "Measuring…"
                remaining = timeout
                reading = null
                sdk.startOnekeyMeasure(
                    timeout = timeout,
                    success = {
                        reading = it
                        measuring = false
                        status = "Completed"
                    },
                    failure = {
                        measuring = false
                        status = "${it.code} · ${it.message}"
                    },
                    abnormal = { status = "Abnormal measurement" },
                    wearingNoStandard = { status = "Check how the device is worn" },
                    onRemainingTime = { remaining = it },
                    onResult = { reading = it }
                )
            }
        }) {
            Text(if (measuring) "Stop · $remaining s left" else "Start Measurement")
        }
        reading?.let {
            Text("Heart rate    ${it.heartrateValue} bpm")
            Text("SpO₂    ${it.spo2Value}%")
            Text("HRV    ${it.hrvValue} ms")
            Text("Stress    ${it.stressValue}")
            Text("Respiratory rate    ${it.breathtrateValue} breaths/min")
            Text("Measurement status    ${it.measureStatus}")
            Text("Alert status    ${it.abnormalStatus}")
        }
    }
}
