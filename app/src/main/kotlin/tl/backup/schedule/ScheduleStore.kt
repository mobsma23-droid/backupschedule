package tl.backup.schedule

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

data class ScheduleItem(
    var id: Int = 0,
    var enabled: Boolean = true,
    var type: Int = ScheduleItem.TYPE_BACKUP,
    var target: String = "",
    var hour: Int = 8,
    var min: Int = 0,
    var days: Int = ScheduleItem.ALL_DAYS,
    var periodMin: Int = 0,
    var anchor: Long = 0L,
    var winStart: Int = -1,
    var winEnd: Int = -1
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("h", hour)
        .put("m", min)
        .put("d", days)
        .put("e", enabled)
        .put("t", type)
        .put("n", target)
        .put("p", periodMin)
        .put("a", anchor)
        .put("ws", winStart)
        .put("we", winEnd)

    companion object {
        const val TYPE_BACKUP = 0
        const val TYPE_RESTORE = 1
        const val ALL_DAYS = 0x7f

        fun fromJson(obj: JSONObject): ScheduleItem = ScheduleItem(
            id = obj.optInt("id", 0),
            enabled = obj.optBoolean("e", true),
            type = obj.optInt("t", TYPE_BACKUP),
            target = obj.optString("n", ""),
            hour = obj.optInt("h", 8),
            min = obj.optInt("m", 0),
            days = obj.optInt("d", ALL_DAYS),
            periodMin = obj.optInt("p", 0),
            anchor = obj.optLong("a", 0L),
            winStart = obj.optInt("ws", -1),
            winEnd = obj.optInt("we", -1)
        )
    }
}

object ScheduleStore {
    const val NAME = "bkpsched"
    const val KEY_LIST = "list"
    const val KEY_NEXT_ID = "nextId"
    const val KEY_LAST = "last"
    const val KEY_KEEP = "keepN"
    const val KEY_ACTIVE = "activeProfile"
    const val KEY_PROFILES = "profiles"
    const val KEY_AUTOMATION = "automationEnabled"
    const val KEY_WIDGET = "w"
    private val DEFAULT_PROFILES = listOf("Work", "Home")
    private val PROFILE_NAME = Regex("^[A-Za-z0-9_-]{1,32}$")

    fun get(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun load(context: Context): MutableList<ScheduleItem> {
        val raw = get(context).getString(KEY_LIST, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            val result = mutableListOf<ScheduleItem>()
            for (i in 0 until array.length()) {
                runCatching { ScheduleItem.fromJson(array.getJSONObject(i)) }
                    .onSuccess { result.add(it) }
            }
            result
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun save(context: Context, items: List<ScheduleItem>) {
        val array = JSONArray()
        items.forEach { array.put(it.toJson()) }
        get(context).edit().putString(KEY_LIST, array.toString()).apply()
    }

    fun find(context: Context, id: Int): ScheduleItem? = load(context).firstOrNull { it.id == id }

    fun nextId(context: Context): Int = get(context).getInt(KEY_NEXT_ID, 1)

    fun newId(context: Context): Int {
        val id = nextId(context)
        get(context).edit().putInt(KEY_NEXT_ID, id + 1).apply()
        return id
    }

    fun add(context: Context, item: ScheduleItem): ScheduleItem {
        val saved = item.copy(id = newId(context))
        val items = load(context)
        items.add(saved)
        save(context, items)
        return saved
    }

    fun update(context: Context, item: ScheduleItem) {
        val items = load(context)
        val index = items.indexOfFirst { it.id == item.id }
        if (index >= 0) {
            items[index] = item.copy()
            save(context, items)
        }
    }

    fun remove(context: Context, id: Int) {
        save(context, load(context).filter { it.id != id })
    }

    fun getLast(context: Context): String =
        get(context).getString(KEY_LAST, "") ?: ""

    fun setLast(context: Context, value: String) {
        get(context).edit().putString(KEY_LAST, value).apply()
    }

    fun getKeep(context: Context): Int = get(context).getInt(KEY_KEEP, 0)

    fun setKeep(context: Context, value: Int) {
        get(context).edit().putInt(KEY_KEEP, value.coerceAtLeast(0)).apply()
    }

    fun isSafeProfileName(value: String): Boolean {
        val name = value.trim()
        if (!PROFILE_NAME.matches(name)) return false
        if (name.equals("active", true) || name.equals("auto", true) ||
            name.equals("automatic", true)
        ) {
            return false
        }
        return !name.startsWith("Auto", true) &&
            !name.startsWith("PreRestore", true) &&
            !name.startsWith("zz_", true)
    }

    fun getProfiles(context: Context): List<String> {
        val raw = get(context).getString(KEY_PROFILES, null) ?: return DEFAULT_PROFILES
        return try {
            val array = JSONArray(raw)
            val result = mutableListOf<String>()
            for (i in 0 until array.length()) {
                val name = array.optString(i).trim()
                if (isSafeProfileName(name) && result.none { it.equals(name, true) }) {
                    result.add(name)
                }
            }
            result.toList()
        } catch (e: Exception) {
            DEFAULT_PROFILES
        }
    }

    fun setProfiles(context: Context, profiles: List<String>) {
        val array = JSONArray()
        profiles.forEach { array.put(it.trim()) }
        get(context).edit().putString(KEY_PROFILES, array.toString()).apply()
    }

    fun canonicalProfile(context: Context, name: String): String =
        getProfiles(context).firstOrNull { it.equals(name.trim(), true) } ?: ""

    fun isValidProfile(context: Context, name: String): Boolean =
        canonicalProfile(context, name).isNotEmpty()

    fun addProfile(context: Context, name: String): Boolean {
        val profile = name.trim()
        if (!isSafeProfileName(profile)) return false
        val profiles = getProfiles(context).toMutableList()
        if (profiles.any { it.equals(profile, true) }) return false
        profiles.add(profile)
        setProfiles(context, profiles)
        return true
    }

    fun removeProfile(context: Context, name: String) {
        val profiles = getProfiles(context).filter { !it.equals(name.trim(), true) }
        setProfiles(context, profiles)
        if (getActive(context).equals(name.trim(), true)) {
            get(context).edit().putString(KEY_ACTIVE, "").apply()
        }
    }

    fun getActive(context: Context): String {
        val value = get(context).getString(KEY_ACTIVE, "") ?: ""
        return canonicalProfile(context, value)
    }

    fun setActive(context: Context, value: String) {
        get(context).edit().putString(KEY_ACTIVE, canonicalProfile(context, value)).apply()
    }

    fun automationEnabled(context: Context): Boolean =
        get(context).getBoolean(KEY_AUTOMATION, false)

    fun setAutomationEnabled(context: Context, value: Boolean) {
        get(context).edit().putBoolean(KEY_AUTOMATION, value).apply()
    }

    fun getWidgetTarget(context: Context, id: Int): String =
        get(context).getString(KEY_WIDGET + id, "") ?: ""

    fun setWidgetTarget(context: Context, id: Int, target: String) {
        get(context).edit().putString(KEY_WIDGET + id, target).apply()
    }

    fun clearWidget(context: Context, id: Int) {
        get(context).edit().remove(KEY_WIDGET + id).apply()
    }
}
