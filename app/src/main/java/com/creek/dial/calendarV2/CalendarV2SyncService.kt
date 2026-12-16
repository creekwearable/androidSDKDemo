package com.creek.dial.calendarV2

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.example.mylibrary.CreekManager
import com.example.proto.CalendarV2
import com.example.proto.Enums
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.google.protobuf.ByteString
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

data class SystemCalendarEvent(
    val id: String,
    val eventId: Long,
    val calendarId: Long,
    val title: String,
    val source: String,
    val colorCode: String,
    val start: Long,
    val end: Long,
    val allDay: Boolean,
    val recurrence: Enums.repeat_calendar_v2_date,
    val recurrenceEnd: Long?,
    val reminderMinutes: Int?,
    val occurrenceOverrides: List<CalendarOccurrenceOverride>
)

data class CalendarOccurrenceOverride(
    val originalStart: Long,
    val newStart: Long,
    val newEnd: Long
)

data class FirmwareCalendarSnapshot(
    val systemMax: Int,
    val localMax: Int,
    val batchMax: Int,
    val items: List<CalendarV2.calendar_v2_item>
)

data class CalendarSyncResult(
    val systemUpserts: Int,
    val systemDeletes: Int,
    val firmwareUpserts: Int,
    val firmwareDeletes: Int
) {
    val totalChanges: Int
        get() = systemUpserts + systemDeletes + firmwareUpserts + firmwareDeletes
}

/** Android system-calendar integration owned by the Demo, not by the SDK. */
class CalendarV2SyncService(private val context: Context) {
    private data class Binding(val eventId: Long, val firmwareSnapshot: String)
    private data class FirmwareResult(
        val upserts: Int,
        val deletes: Int,
        val deleteAcks: List<CalendarV2.calendar_v2_item>
    )

    private val resolver = context.contentResolver
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    val hasCalendarAccess: Boolean
        get() = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun close() = executor.shutdownNow()

    fun getFirmwareSnapshot(callback: (Result<FirmwareCalendarSnapshot>) -> Unit) {
        CreekManager.sInstance.getCalendarListV2(model = { reply ->
            val maxItems = if (reply.maxUpsertItemsPerRequest <= 0) DEFAULT_BATCH_MAX
            else min(reply.maxUpsertItemsPerRequest, DEFAULT_BATCH_MAX)
            callback(Result.success(FirmwareCalendarSnapshot(
                reply.systemCalendarSupportMax,
                reply.localCalendarSupportMax,
                maxItems,
                reply.calendarItemList.toList()
            )))
        }, failure = { code, message -> callback(Result.failure(CalendarSyncException("$code: $message"))) })
    }

    fun getSystemEvents(callback: (Result<List<SystemCalendarEvent>>) -> Unit) {
        if (!hasCalendarAccess) {
            callback(Result.failure(CalendarSyncException("Calendar read and write access is required")))
            return
        }
        executor.execute {
            val result = runCatching { querySystemEvents() }
            main.post { callback(result) }
        }
    }

    fun sync(selectedIds: Set<String>, callback: (Result<CalendarSyncResult>) -> Unit) {
        if (!hasCalendarAccess) {
            callback(Result.failure(CalendarSyncException("Calendar read and write access is required")))
            return
        }
        getFirmwareSnapshot { result ->
            result.fold(onSuccess = { snapshot ->
                if (selectedIds.size > snapshot.systemMax) {
                    callback(Result.failure(CalendarSyncException(
                        "The device supports up to ${snapshot.systemMax} selected system events"
                    )))
                    return@fold
                }
                executor.execute {
                    val firmwareResult = runCatching { applyFirmwareToSystem(snapshot.items) }
                    main.post {
                        firmwareResult.fold(onSuccess = { applied ->
                            sendBatches(applied.deleteAcks, true, snapshot.batchMax) { ack ->
                                ack.fold(onSuccess = {
                                    executor.execute {
                                        val systemEvents = runCatching { querySystemEvents() }
                                        main.post {
                                            systemEvents.fold(onSuccess = { events ->
                                                applySystemToFirmware(snapshot, selectedIds, events) { system ->
                                                    system.fold(onSuccess = { counts ->
                                                        callback(Result.success(CalendarSyncResult(
                                                            counts.first, counts.second,
                                                            applied.upserts, applied.deletes
                                                        )))
                                                    }, onFailure = { callback(Result.failure(it)) })
                                                }
                                            }, onFailure = { callback(Result.failure(it)) })
                                        }
                                    }
                                }, onFailure = { callback(Result.failure(it)) })
                            }
                        }, onFailure = { callback(Result.failure(it)) })
                    }
                }
            }, onFailure = { callback(Result.failure(it)) })
        }
    }

    private fun querySystemEvents(): List<SystemCalendarEvent> {
        check(hasCalendarAccess) { "Calendar permission is required" }
        val now = System.currentTimeMillis()
        val start = now - 30L * DAY_MILLIS
        val end = now + 60L * DAY_MILLIS
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, start)
            ContentUris.appendId(it, end)
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.RRULE,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
            CalendarContract.Instances.CALENDAR_COLOR,
            CalendarContract.Events.ORIGINAL_ID
        )
        val events = mutableListOf<SystemCalendarEvent>()
        resolver.query(
            uri, projection, "${CalendarContract.Instances.END}>=?",
            arrayOf(now.toString()), "${CalendarContract.Instances.BEGIN} ASC"
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                if (!cursor.isNull(9)) continue
                val source = cursor.getString(7).orEmpty()
                if (source == FIRMWARE_CALENDAR_NAME) continue
                val eventId = cursor.getLong(0)
                val calendarId = cursor.getLong(1)
                events += SystemCalendarEvent(
                    id = systemId(calendarId, eventId),
                    eventId = eventId,
                    calendarId = calendarId,
                    title = cursor.getString(2).orEmpty(),
                    source = source.ifBlank { "System Calendar" },
                    colorCode = String.format("%06X", cursor.getInt(8) and 0xFFFFFF),
                    start = cursor.getLong(3),
                    end = cursor.getLong(4),
                    allDay = cursor.getInt(5) != 0,
                    recurrence = recurrenceFromRule(cursor.getString(6)),
                    recurrenceEnd = recurrenceEndFromRule(cursor.getString(6)),
                    reminderMinutes = queryReminder(eventId),
                    occurrenceOverrides = queryOccurrenceOverrides(eventId)
                )
            }
        }
        return events.distinctBy { it.id }.sortedBy { it.start }
    }

    private fun queryReminder(eventId: Long): Int? {
        resolver.query(
            CalendarContract.Reminders.CONTENT_URI,
            arrayOf(CalendarContract.Reminders.MINUTES),
            "${CalendarContract.Reminders.EVENT_ID}=?", arrayOf(eventId.toString()),
            "${CalendarContract.Reminders.MINUTES} ASC"
        )?.use { cursor ->
            while (cursor.moveToNext()) if (cursor.getInt(0) > 0) return cursor.getInt(0)
        }
        return null
    }

    private fun queryOccurrenceOverrides(eventId: Long): List<CalendarOccurrenceOverride> {
        val values = mutableListOf<CalendarOccurrenceOverride>()
        resolver.query(
            CalendarContract.Events.CONTENT_URI,
            arrayOf(
                CalendarContract.Events.ORIGINAL_INSTANCE_TIME,
                CalendarContract.Events.DTSTART,
                CalendarContract.Events.DTEND
            ),
            "${CalendarContract.Events.ORIGINAL_ID}=? AND ${CalendarContract.Events.DELETED}=0",
            arrayOf(eventId.toString()),
            "${CalendarContract.Events.ORIGINAL_INSTANCE_TIME} ASC"
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                values += CalendarOccurrenceOverride(
                    originalStart = cursor.getLong(0),
                    newStart = cursor.getLong(1),
                    newEnd = cursor.getLong(2)
                )
            }
        }
        return values
    }

    private fun applyFirmwareToSystem(items: List<CalendarV2.calendar_v2_item>): FirmwareResult {
        val bindings = loadBindings().toMutableMap()
        val acks = mutableListOf<CalendarV2.calendar_v2_item>()
        var upserts = 0
        var deletes = 0
        items.filter { it.deleted }.forEach { item ->
            val id = item.id.toStringUtf8()
            if (id.isBlank()) return@forEach
            val eventId = if (item.origin == Enums.calendar_origin_type.CALENDAR_ORIGIN_SYSTEM) {
                parseSystemEventId(id)
            } else bindings[id]?.eventId ?: recoverEventId(id)
            if (eventId != null && deleteEvent(eventId)) deletes++
            acks += CalendarV2.calendar_v2_item.newBuilder()
                .setId(item.id).setOrigin(item.origin).build()
            bindings.remove(id)
        }
        items.filter {
            it.origin == Enums.calendar_origin_type.CALENDAR_ORIGIN_FIRMWARE_LOCAL && !it.deleted
        }.forEach { item ->
            val id = item.id.toStringUtf8()
            if (id.isBlank()) return@forEach
            val snapshot = contentSnapshot(item)
            val binding = bindings[id]
            if (binding != null && binding.firmwareSnapshot == snapshot && eventExists(binding.eventId)) {
                return@forEach
            }
            val existing = binding?.eventId?.takeIf(::eventExists) ?: recoverEventId(id)
            val eventId = writeFirmwareEvent(item, id, existing)
            bindings[id] = Binding(eventId, snapshot)
            upserts++
        }
        saveBindings(bindings)
        return FirmwareResult(upserts, deletes, acks)
    }

    private fun applySystemToFirmware(
        snapshot: FirmwareCalendarSnapshot,
        selectedIds: Set<String>,
        events: List<SystemCalendarEvent>,
        callback: (Result<Pair<Int, Int>>) -> Unit
    ) {
        val candidates = events.associateBy { it.id }
        val desired = selectedIds.intersect(candidates.keys)
        val existing = snapshot.items.filter {
            it.origin == Enums.calendar_origin_type.CALENDAR_ORIGIN_SYSTEM && !it.deleted
        }.associateBy { it.id.toStringUtf8() }
        val deletes = (existing.keys - desired).map { id ->
            CalendarV2.calendar_v2_item.newBuilder()
                .setId(ByteString.copyFromUtf8(id))
                .setOrigin(Enums.calendar_origin_type.CALENDAR_ORIGIN_SYSTEM)
                .build()
        }
        val upserts = desired.mapNotNull { id ->
            val next = protocolItem(candidates[id] ?: return@mapNotNull null)
            existing[id]?.takeIf { sameContent(it, next) }?.let { null } ?: next
        }.sortedBy(::startMillis)
        sendBatches(deletes, true, snapshot.batchMax) { deleted ->
            deleted.fold(onSuccess = {
                sendBatches(upserts, false, snapshot.batchMax) { saved ->
                    saved.fold(
                        onSuccess = { callback(Result.success(upserts.size to deletes.size)) },
                        onFailure = { callback(Result.failure(it)) }
                    )
                }
            }, onFailure = { callback(Result.failure(it)) })
        }
    }

    private fun sendBatches(
        items: List<CalendarV2.calendar_v2_item>,
        delete: Boolean,
        maxItems: Int,
        callback: (Result<Unit>) -> Unit
    ) {
        val batches = runCatching { buildBatches(items, delete, maxItems) }
            .getOrElse { callback(Result.failure(it)); return }
        fun send(index: Int) {
            if (index >= batches.size) {
                callback(Result.success(Unit))
                return
            }
            val success = { send(index + 1) }
            val failure = { code: Int, message: String ->
                callback(Result.failure(CalendarSyncException("$code: $message")))
            }
            if (delete) CreekManager.sInstance.deleteCalendarV2(batches[index], success, failure)
            else CreekManager.sInstance.upsertCalendarV2(batches[index], success, failure)
        }
        send(0)
    }

    private fun buildBatches(
        items: List<CalendarV2.calendar_v2_item>,
        delete: Boolean,
        maximum: Int
    ): List<List<CalendarV2.calendar_v2_item>> {
        val itemLimit = max(1, min(if (maximum <= 0) DEFAULT_BATCH_MAX else maximum, DEFAULT_BATCH_MAX))
        val batches = mutableListOf<List<CalendarV2.calendar_v2_item>>()
        var current = mutableListOf<CalendarV2.calendar_v2_item>()
        items.forEach { item ->
            val candidate = current + item
            if (((!delete && candidate.size > itemLimit) || !fitsFrame(candidate, delete)) && current.isNotEmpty()) {
                batches += current.toList()
                current = mutableListOf(item)
            } else current.add(item)
            if (!fitsFrame(current, delete)) throw CalendarSyncException("A calendar item exceeds the protocol frame limit")
        }
        if (current.isNotEmpty()) batches += current
        return batches
    }

    private fun fitsFrame(items: List<CalendarV2.calendar_v2_item>, delete: Boolean): Boolean {
        val operation = CalendarV2.protocol_calendar_v2_operate.newBuilder()
            .setOperate(if (delete) Enums.calendar_v2_operate_type.CALENDAR_V2_DELETE
            else Enums.calendar_v2_operate_type.CALENDAR_V2_UPSERT)
            .addAllCalendarItem(items).build()
        return operation.serializedSize + PROTOCOL_HEADER_BYTES <= MAX_FRAME_BYTES
    }

    private fun protocolItem(event: SystemCalendarEvent): CalendarV2.calendar_v2_item {
        val start = Calendar.getInstance().apply { timeInMillis = event.start }
        val end = Calendar.getInstance().apply { timeInMillis = event.end }
        val builder = CalendarV2.calendar_v2_item.newBuilder()
            .setId(ByteString.copyFromUtf8(event.id))
            .setStartYear(start.get(Calendar.YEAR)).setStartMonth(start.get(Calendar.MONTH) + 1)
            .setStartDay(start.get(Calendar.DAY_OF_MONTH)).setStartHour(start.get(Calendar.HOUR_OF_DAY))
            .setStartMinute(start.get(Calendar.MINUTE)).setEndYear(end.get(Calendar.YEAR))
            .setEndMonth(end.get(Calendar.MONTH) + 1).setEndDay(end.get(Calendar.DAY_OF_MONTH))
            .setEndHour(end.get(Calendar.HOUR_OF_DAY)).setEndMinute(end.get(Calendar.MINUTE))
            .setAllDay(event.allDay).setRepeatDate(event.recurrence)
            .setRepeatTime(repeatTime(event.reminderMinutes))
            .setContent(ByteString.copyFromUtf8(event.title))
            .setCalendarSource(ByteString.copyFromUtf8(event.source))
            .setColorCode(ByteString.copyFromUtf8(event.colorCode))
            .setOrigin(Enums.calendar_origin_type.CALENDAR_ORIGIN_SYSTEM)
            .setDeleted(false)
        event.recurrenceEnd?.let { value ->
            val until = Calendar.getInstance().apply { timeInMillis = value }
            builder.setRepeatUntilYear(until.get(Calendar.YEAR))
                .setRepeatUntilMonth(until.get(Calendar.MONTH) + 1)
                .setRepeatUntilDay(until.get(Calendar.DAY_OF_MONTH))
        }
        builder.addAllOverrides(event.occurrenceOverrides.map { value ->
            CalendarV2.override_item.newBuilder()
                .setOverrideStart(calendarTime(value.originalStart))
                .setOverrideNewStart(calendarTime(value.newStart))
                .setOverrideNewEnd(calendarTime(value.newEnd))
                .build()
        })
        return builder.build()
    }

    private fun writeFirmwareEvent(
        item: CalendarV2.calendar_v2_item,
        firmwareId: String,
        existingId: Long?
    ): Long {
        val start = startMillis(item)
        val end = endMillis(item).coerceAtLeast(start + 60_000)
        val rule = recurrenceRule(item)
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, firmwareCalendarId())
            put(CalendarContract.Events.TITLE, item.content.toStringUtf8())
            put(CalendarContract.Events.DESCRIPTION, "[creek-fw-id:$firmwareId]")
            put(CalendarContract.Events.DTSTART, start)
            put(CalendarContract.Events.ALL_DAY, if (item.allDay) 1 else 0)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            if (rule == null) {
                put(CalendarContract.Events.DTEND, end)
                putNull(CalendarContract.Events.RRULE)
                putNull(CalendarContract.Events.DURATION)
            } else {
                put(CalendarContract.Events.RRULE, rule)
                put(CalendarContract.Events.DURATION, "P${max(60, (end - start) / 1000)}S")
                putNull(CalendarContract.Events.DTEND)
            }
            put(CalendarContract.Events.HAS_ALARM, if (reminderMinutes(item.repeatTime) == null) 0 else 1)
        }
        val eventId = if (existingId == null) {
            ContentUris.parseId(resolver.insert(CalendarContract.Events.CONTENT_URI, values)
                ?: throw CalendarSyncException("Unable to create an Android calendar event"))
        } else {
            resolver.update(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, existingId), values, null, null)
            existingId
        }
        resolver.delete(CalendarContract.Reminders.CONTENT_URI,
            "${CalendarContract.Reminders.EVENT_ID}=?", arrayOf(eventId.toString()))
        reminderMinutes(item.repeatTime)?.let { minutes ->
            resolver.insert(CalendarContract.Reminders.CONTENT_URI, ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, eventId)
                put(CalendarContract.Reminders.MINUTES, minutes)
                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            })
        }
        replaceOccurrenceOverrides(eventId, item.overridesList)
        return eventId
    }

    private fun replaceOccurrenceOverrides(
        eventId: Long,
        overrides: List<CalendarV2.override_item>
    ) {
        resolver.delete(
            CalendarContract.Events.CONTENT_URI,
            "${CalendarContract.Events.ORIGINAL_ID}=?",
            arrayOf(eventId.toString())
        )
        overrides.forEach { value ->
            resolver.insert(CalendarContract.Events.CONTENT_URI, ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, firmwareCalendarId())
                put(CalendarContract.Events.ORIGINAL_ID, eventId)
                put(CalendarContract.Events.ORIGINAL_INSTANCE_TIME, calendarTimeMillis(value.overrideStart))
                put(CalendarContract.Events.DTSTART, calendarTimeMillis(value.overrideNewStart))
                put(CalendarContract.Events.DTEND, calendarTimeMillis(value.overrideNewEnd))
                put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                put(CalendarContract.Events.STATUS, CalendarContract.Events.STATUS_CONFIRMED)
            })
        }
    }

    private fun firmwareCalendarId(): Long {
        resolver.query(CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID),
            "${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME}=?",
            arrayOf(FIRMWARE_CALENDAR_NAME), null
        )?.use { if (it.moveToFirst()) return it.getLong(0) }
        val account = "Creek"
        val type = CalendarContract.ACCOUNT_TYPE_LOCAL
        val uri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, account)
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, type).build()
        return ContentUris.parseId(resolver.insert(uri, ContentValues().apply {
            put(CalendarContract.Calendars.ACCOUNT_NAME, account)
            put(CalendarContract.Calendars.ACCOUNT_TYPE, type)
            put(CalendarContract.Calendars.NAME, FIRMWARE_CALENDAR_NAME)
            put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, FIRMWARE_CALENDAR_NAME)
            put(CalendarContract.Calendars.CALENDAR_COLOR, 0xFF1976D2.toInt())
            put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
            put(CalendarContract.Calendars.OWNER_ACCOUNT, account)
            put(CalendarContract.Calendars.VISIBLE, 1)
            put(CalendarContract.Calendars.SYNC_EVENTS, 1)
        }) ?: throw CalendarSyncException("No writable Android calendar is available"))
    }

    private fun recoverEventId(id: String): Long? {
        resolver.query(CalendarContract.Events.CONTENT_URI,
            arrayOf(CalendarContract.Events._ID),
            "${CalendarContract.Events.DESCRIPTION}=? AND ${CalendarContract.Events.DELETED}=0",
            arrayOf("[creek-fw-id:$id]"), null
        )?.use { if (it.moveToFirst()) return it.getLong(0) }
        return null
    }

    private fun eventExists(id: Long): Boolean {
        resolver.query(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id),
            arrayOf(CalendarContract.Events._ID), null, null, null
        )?.use { return it.moveToFirst() }
        return false
    }

    private fun deleteEvent(id: Long) = resolver.delete(
        ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id), null, null
    ) > 0

    private fun loadBindings(): Map<String, Binding> {
        val json = preferences.getString(BINDINGS_KEY, null) ?: return emptyMap()
        return runCatching {
            gson.fromJson<Map<String, Binding>>(json,
                object : TypeToken<Map<String, Binding>>() {}.type)
        }.getOrDefault(emptyMap())
    }

    private fun saveBindings(value: Map<String, Binding>) {
        preferences.edit().putString(BINDINGS_KEY, gson.toJson(value)).apply()
    }

    private fun systemId(calendarId: Long, eventId: Long) = "sys:$calendarId:$eventId"
    private fun parseSystemEventId(id: String) = id.removePrefix("sys:").substringAfter(':', "").toLongOrNull()

    private fun startMillis(item: CalendarV2.calendar_v2_item) = Calendar.getInstance().apply {
        clear(); set(item.startYear, item.startMonth - 1, item.startDay, item.startHour, item.startMinute)
    }.timeInMillis
    private fun endMillis(item: CalendarV2.calendar_v2_item) = Calendar.getInstance().apply {
        clear(); set(item.endYear, item.endMonth - 1, item.endDay, item.endHour, item.endMinute)
    }.timeInMillis

    private fun contentSnapshot(item: CalendarV2.calendar_v2_item) = listOf(
        item.startYear, item.startMonth, item.startDay, item.startHour, item.startMinute,
        item.endYear, item.endMonth, item.endDay, item.endHour, item.endMinute,
        item.allDay, item.repeatDateValue, item.repeatTimeValue,
        item.content.toByteArray().contentHashCode(), item.allDayTypeValue,
        item.repeatCustom, item.customTypeList.joinToString(","),
        item.calendarSource.toByteArray().contentHashCode(), item.colorCode.toByteArray().contentHashCode(),
        item.focusModeUuid.toByteArray().contentHashCode(),
        item.repeatUntilYear, item.repeatUntilMonth, item.repeatUntilDay,
        item.overridesList.joinToString(";") { overrideSnapshot(it) }
    ).joinToString("|")

    private fun sameContent(left: CalendarV2.calendar_v2_item, right: CalendarV2.calendar_v2_item) =
        left.startYear == right.startYear && left.startMonth == right.startMonth &&
            left.startDay == right.startDay && left.startHour == right.startHour &&
            left.startMinute == right.startMinute && left.endYear == right.endYear &&
            left.endMonth == right.endMonth && left.endDay == right.endDay &&
            left.endHour == right.endHour && left.endMinute == right.endMinute &&
            left.allDay == right.allDay && left.repeatDateValue == right.repeatDateValue &&
            left.repeatTimeValue == right.repeatTimeValue && left.content == right.content &&
            left.allDayTypeValue == right.allDayTypeValue && left.repeatCustom == right.repeatCustom &&
            left.customTypeList == right.customTypeList && left.calendarSource == right.calendarSource &&
            left.colorCode == right.colorCode && left.focusModeUuid == right.focusModeUuid &&
            left.repeatUntilYear == right.repeatUntilYear &&
            left.repeatUntilMonth == right.repeatUntilMonth &&
            left.repeatUntilDay == right.repeatUntilDay &&
            left.overridesList == right.overridesList

    private fun recurrenceFromRule(rule: String?) = when {
        rule == null -> Enums.repeat_calendar_v2_date.REPEAT_V2_NULL
        rule.contains("FREQ=DAILY", true) -> Enums.repeat_calendar_v2_date.REPEAT_V2_EVERY_DAY
        rule.contains("BYDAY=MO,TU,WE,TH,FR", true) -> Enums.repeat_calendar_v2_date.REPEAT_V2_EVERY_WEEKDAYS
        rule.contains("BYDAY=SA,SU", true) -> Enums.repeat_calendar_v2_date.REPEAT_V2_EVERY_WEEKENDS
        rule.contains("FREQ=WEEKLY", true) -> Enums.repeat_calendar_v2_date.REPEAT_V2_EVERY_WEEK
        rule.contains("FREQ=MONTHLY", true) -> Enums.repeat_calendar_v2_date.REPEAT_V2_EVERY_MONTH
        rule.contains("FREQ=YEARLY", true) -> Enums.repeat_calendar_v2_date.REPEAT_V2_EVERY_YEAR
        else -> Enums.repeat_calendar_v2_date.REPEAT_V2_NULL
    }

    private fun recurrenceRule(item: CalendarV2.calendar_v2_item): String? {
        val base = when (item.repeatDate) {
        Enums.repeat_calendar_v2_date.REPEAT_V2_EVERY_DAY -> "FREQ=DAILY"
        Enums.repeat_calendar_v2_date.REPEAT_V2_EVERY_WEEK -> "FREQ=WEEKLY"
        Enums.repeat_calendar_v2_date.REPEAT_V2_EVERY_MONTH -> "FREQ=MONTHLY"
        Enums.repeat_calendar_v2_date.REPEAT_V2_EVERY_YEAR -> "FREQ=YEARLY"
        Enums.repeat_calendar_v2_date.REPEAT_V2_EVERY_WEEKDAYS -> "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"
        Enums.repeat_calendar_v2_date.REPEAT_V2_EVERY_WEEKENDS -> "FREQ=WEEKLY;BYDAY=SA,SU"
        else -> null
        } ?: return null
        return if (item.repeatUntilYear > 0 && item.repeatUntilMonth > 0 && item.repeatUntilDay > 0) {
            "$base;UNTIL=${String.format(Locale.US, "%04d%02d%02dT235959Z", item.repeatUntilYear, item.repeatUntilMonth, item.repeatUntilDay)}"
        } else base
    }

    private fun recurrenceEndFromRule(rule: String?): Long? {
        val value = Regex("(?:^|;)UNTIL=(\\d{8})", RegexOption.IGNORE_CASE)
            .find(rule.orEmpty())?.groupValues?.getOrNull(1) ?: return null
        val date = runCatching { SimpleDateFormat("yyyyMMdd", Locale.US).parse(value) }.getOrNull() ?: return null
        return date.time
    }

    private fun calendarTime(value: Long): CalendarV2.calendar_time {
        val calendar = Calendar.getInstance().apply { timeInMillis = value }
        return CalendarV2.calendar_time.newBuilder()
            .setYear(calendar.get(Calendar.YEAR))
            .setMonth(calendar.get(Calendar.MONTH) + 1)
            .setDay(calendar.get(Calendar.DAY_OF_MONTH))
            .setHour(calendar.get(Calendar.HOUR_OF_DAY))
            .setMinute(calendar.get(Calendar.MINUTE))
            .build()
    }

    private fun calendarTimeMillis(value: CalendarV2.calendar_time) = Calendar.getInstance().apply {
        clear()
        set(value.year, value.month - 1, value.day, value.hour, value.minute)
    }.timeInMillis

    private fun overrideSnapshot(value: CalendarV2.override_item) = listOf(
        calendarTimeMillis(value.overrideStart),
        calendarTimeMillis(value.overrideNewStart),
        calendarTimeMillis(value.overrideNewEnd)
    ).joinToString(",")

    private fun repeatTime(minutes: Int?) = when {
        minutes == null -> Enums.repeat_calendar_v2_time.REPEAT_V2_TIME_NULL
        minutes >= 1440 -> Enums.repeat_calendar_v2_time.REPEAT_V2_TIME_1DAY
        minutes >= 120 -> Enums.repeat_calendar_v2_time.REPEAT_V2_TIME_2HOUR
        minutes >= 60 -> Enums.repeat_calendar_v2_time.REPEAT_V2_TIME_1HOUR
        minutes >= 30 -> Enums.repeat_calendar_v2_time.REPEAT_V2_TIME_30MINUTES
        minutes >= 15 -> Enums.repeat_calendar_v2_time.REPEAT_V2_TIME_15MINUTES
        minutes >= 10 -> Enums.repeat_calendar_v2_time.REPEAT_V2_TIME_10MINUTES
        minutes >= 5 -> Enums.repeat_calendar_v2_time.REPEAT_V2_TIME_5MINUTES
        else -> Enums.repeat_calendar_v2_time.REPEAT_V2_TIME_NULL
    }

    private fun reminderMinutes(value: Enums.repeat_calendar_v2_time) = when (value) {
        Enums.repeat_calendar_v2_time.REPEAT_V2_TIME_5MINUTES -> 5
        Enums.repeat_calendar_v2_time.REPEAT_V2_TIME_10MINUTES -> 10
        Enums.repeat_calendar_v2_time.REPEAT_V2_TIME_15MINUTES -> 15
        Enums.repeat_calendar_v2_time.REPEAT_V2_TIME_30MINUTES -> 30
        Enums.repeat_calendar_v2_time.REPEAT_V2_TIME_1HOUR -> 60
        Enums.repeat_calendar_v2_time.REPEAT_V2_TIME_2HOUR -> 120
        Enums.repeat_calendar_v2_time.REPEAT_V2_TIME_1DAY -> 1440
        else -> null
    }

    private companion object {
        const val FIRMWARE_CALENDAR_NAME = "Creek"
        const val PREFS_NAME = "calendar_v2_demo"
        const val BINDINGS_KEY = "calendar_v2_firmware_bindings_android"
        const val DEFAULT_BATCH_MAX = 15
        const val MAX_FRAME_BYTES = 3 * 1024
        const val PROTOCOL_HEADER_BYTES = 11
        const val DAY_MILLIS = 24L * 60 * 60 * 1000
    }
}

class CalendarSyncException(message: String) : Exception(message)
