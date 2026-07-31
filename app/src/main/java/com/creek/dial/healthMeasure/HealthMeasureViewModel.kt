package com.creek.dial.healthMeasure

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mylibrary.CreekManager
import com.example.mylibrary.HealthMeasureCountDownType
import com.example.proto.CommonErrorOuterClass
import com.example.proto.Enums
import com.example.proto.Ring
import kotlinx.coroutines.launch



class HealthMeasureViewModel : ViewModel() {
    var selectedType by mutableStateOf(Enums.ring_health_type.RING_HEART_RATE)
    var statusText by mutableStateOf("状态：未开始")
    var resultText by mutableStateOf("--")

    fun startMeasure() {
        statusText = "状态：测量中..."
        resultText = "--"
        viewModelScope.launch {
            CreekManager.sInstance.startMeasure(
                type = selectedType,
                measureDuration = 20,
                timeout = 60,
                model =  { model: Ring.protocol_ring_click_measure_operate ->
                    resultText = "结果：${model.value}"
                    println("spo:${model.value}  pulseRateValue:${model.pulseRateValue}")
                },
                success = {
                    statusText = "状态：测量成功 ✅"
                },
                failure =  { error: CommonErrorOuterClass.CommonError ->
                    statusText = "错误：${error.message}"
                }, abnormal = {
                   println("有异动")
                }, wearingNoStandard = {
                    println("佩戴不标准")
                }, processResult = {model: Ring.protocol_ring_click_measure_operate ->
                    if (model.pulseRateValue > 0) {
                        resultText = "结果：${model.pulseRateValue}"
                    }
                }
            )
        }
    }

    fun startAFMeasure() {
        statusText = "状态：测量中..."
        resultText = "--"
        viewModelScope.launch {
            CreekManager.sInstance.startAFMeasure(
                measureDuration = 45,
                timeout = 60,
                pulseDuration = 15,
                model =  { model: Ring.protocol_ring_click_measure_operate ->
                    resultText = "结果：${model.value}"
                    println("spo:${model.value}  pulseRateValue:${model.pulseRateValue}")
                },
                success = {
                    statusText = "状态：测量成功 ✅"
                },
                failure =  { error: CommonErrorOuterClass.CommonError ->
                    statusText = "错误：${error.message}"
                }, abnormal = {
                    println("有异动")
                }, wearingNoStandard = {
                    println("佩戴不标准")
                }, processResult = {model: Ring.protocol_ring_click_measure_operate ->
                    if (model.pulseRateValue > 0) {
                        resultText = "结果：${model.pulseRateValue}"
                    }
                }, onCountDown = { type, countDown ->
                    if (type == HealthMeasureCountDownType.pulseRate){
                        statusText = "脉率倒计时：${countDown}"
                    }else if (type == HealthMeasureCountDownType.afMeasure){
                        statusText = "房颤测量倒计时：${countDown}"
                    }
                }
            )
        }
    }

    fun stopMeasure() {
        statusText = "状态：已停止测量 ⛔️"
//        CreekManager.sInstance.stopMeasure(selectedType, success = {
//
//        }, failure = {
//            c,message ->
//        })
    }


    fun stopAFMeasure() {
        statusText = "状态：已停止测量 ⛔️"
        CreekManager.sInstance.stopAFMeasure()
    }
}
