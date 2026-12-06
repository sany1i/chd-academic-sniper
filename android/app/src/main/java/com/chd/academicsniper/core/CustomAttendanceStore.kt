package com.chd.academicsniper.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 个人自主登记出勤记录的本地持久化存储。
 *
 * 对应桌面版 custom_attendance.json。
 * 存储于应用私有文件目录，保证脱机可用、应用重启不丢失。
 */
class CustomAttendanceStore(private val context: Context) {

    private val file: File
        get() = File(context.filesDir, "custom_attendance.json")

    @Synchronized
    fun load(): List<RegistrationService.AttendanceRecord> {
        val f = file
        if (!f.exists()) return emptyList()
        return try {
            val text = f.readText()
            val arr = JSONArray(text)
            val list = mutableListOf<RegistrationService.AttendanceRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(
                    RegistrationService.AttendanceRecord(
                        id = obj.optString("id"),
                        academicName = obj.optString("academicName"),
                        academicTheme = obj.optString("academicTheme").takeIf { it.isNotBlank() },
                        academicType = obj.optString("academicType").takeIf { it.isNotBlank() },
                        academicCode = obj.optString("academicCode").takeIf { it.isNotBlank() },
                        startTime = obj.optString("academicStarttime").takeIf { it.isNotBlank() },
                        endTime = obj.optString("academicEndtime").takeIf { it.isNotBlank() },
                        remarks = obj.optString("remarks").takeIf { it.isNotBlank() },
                        isCustom = true,
                        academicOrganizer = obj.optString("academicOrganizer").takeIf { it.isNotBlank() },
                        academicLecturer = obj.optString("academicLecturer").takeIf { it.isNotBlank() },
                        academicAddress = obj.optString("academicAddress").takeIf { it.isNotBlank() }
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun save(records: List<RegistrationService.AttendanceRecord>) {
        val arr = JSONArray()
        records.forEach { r ->
            val obj = JSONObject().apply {
                put("id", r.id)
                put("academicName", r.academicName)
                put("academicTheme", r.academicTheme.orEmpty())
                put("academicType", r.academicType.orEmpty())
                put("academicCode", r.academicCode.orEmpty())
                put("academicStarttime", r.startTime.orEmpty())
                put("academicEndtime", r.endTime.orEmpty())
                put("remarks", r.remarks.orEmpty())
                put("isCustom", true)
                put("academicOrganizer", r.academicOrganizer.orEmpty())
                put("academicLecturer", r.academicLecturer.orEmpty())
                put("academicAddress", r.academicAddress.orEmpty())
            }
            arr.put(obj)
        }
        try {
            val tmp = File(context.filesDir, "custom_attendance.json.tmp")
            tmp.writeText(arr.toString(2))
            tmp.renameTo(file)
        } catch (_: Exception) {
            try {
                file.writeText(arr.toString(2))
            } catch (_: Exception) {}
        }
    }

    @Synchronized
    fun add(record: RegistrationService.AttendanceRecord): List<RegistrationService.AttendanceRecord> {
        val current = load().toMutableList()
        current.add(0, record.copy(isCustom = true))
        save(current)
        return current
    }

    @Synchronized
    fun update(record: RegistrationService.AttendanceRecord): List<RegistrationService.AttendanceRecord> {
        val current = load().map { if (it.id == record.id) record.copy(isCustom = true) else it }
        save(current)
        return current
    }

    @Synchronized
    fun delete(id: String): List<RegistrationService.AttendanceRecord> {
        val current = load().filter { it.id != id }
        save(current)
        return current
    }
}
