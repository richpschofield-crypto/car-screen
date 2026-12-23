package uk.schofield.carscreen.drive

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class CameraAlert(val at: Long, val id: Long, val road: String)

/** The last camera warnings, and the cameras you've said aren't there. Stored on the tablet only. */
object CameraLog {
    private var sp: SharedPreferences? = null
    private val _recent = MutableStateFlow<List<CameraAlert>>(emptyList())
    val recent: StateFlow<List<CameraAlert>> = _recent
    private val _hidden = MutableStateFlow<Set<Long>>(emptySet())
    val hidden: StateFlow<Set<Long>> = _hidden

    fun load(context: Context) {
        if (sp != null) return
        val s = context.applicationContext.getSharedPreferences("camera_log", Context.MODE_PRIVATE)
        sp = s
        _hidden.value = s.getStringSet("hidden", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
        _recent.value = s.getString("recent", "").orEmpty().lines().mapNotNull { line ->
            val f = line.split('|', limit = 3)
            val at = f.getOrNull(0)?.toLongOrNull()
            val id = f.getOrNull(1)?.toLongOrNull()
            if (at != null && id != null) CameraAlert(at, id, f.getOrElse(2) { "" }) else null
        }
    }

    fun add(id: Long, road: String) {
        _recent.value = (listOf(CameraAlert(System.currentTimeMillis(), id, road)) + _recent.value).take(KEEP)
        sp?.edit()?.putString("recent", _recent.value.joinToString("\n") { "${it.at}|${it.id}|${it.road}" })?.apply()
    }

    fun setHidden(id: Long, hide: Boolean) {
        _hidden.value = if (hide) _hidden.value + id else _hidden.value - id
        sp?.edit()?.putStringSet("hidden", _hidden.value.map { it.toString() }.toSet())?.apply()
    }

    private const val KEEP = 30
}
