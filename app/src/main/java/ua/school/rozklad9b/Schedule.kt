package ua.school.rozklad9b

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

const val CLASS_NAME = "9-Б"
const val SOURCE_URL = "https://client.rozklad.org/files/rozklad/rr/r_1267.html"

data class Item(val name: String, val teacher: String, val group: Int, val ds: Boolean)

data class Lesson(val n: Int, val start: String, val end: String, val items: List<Item>) {
    val startMin: Int get() = toMin(start)
    val endMin: Int get() = toMin(end)
}

typealias Schedule = Map<Int, List<Lesson>>

fun toMin(t: String): Int {
    val p = t.split(":")
    return p[0].toInt() * 60 + p[1].toInt()
}

fun pad(t: String): String = if (t.length == 4) "0$t" else t

private val WS = Regex("\\s+")
fun clean(s: String?): String = (s ?: "").replace(WS, " ").trim()

/** Достаёт JSON из строки `var data = {...};` на странице школы. */
fun extractData(html: String): JSONObject {
    val m = html.indexOf("var data = ")
    require(m >= 0) { "no data" }
    val start = html.indexOf('{', m)
    var depth = 0
    var inStr = false
    var esc = false
    for (i in start until html.length) {
        val c = html[i]
        if (inStr) {
            if (esc) esc = false
            else if (c == '\\') esc = true
            else if (c == '"') inStr = false
            continue
        }
        if (c == '"') inStr = true
        else if (c == '{') depth++
        else if (c == '}') {
            depth--
            if (depth == 0) return JSONObject(html.substring(start, i + 1))
        }
    }
    throw IllegalStateException("bad data")
}

/** Превращает данные сайта в расписание нашего класса: день (1..5) -> уроки. */
fun buildSchedule(data: JSONObject): Schedule {
    val classes = data.getJSONObject("classes")
    var found: JSONObject? = null
    val ck = classes.keys()
    while (ck.hasNext()) {
        val c = classes.getJSONObject(ck.next())
        if (clean(c.optString("name")) == CLASS_NAME) {
            found = c
            break
        }
    }
    val cls = found ?: throw IllegalStateException("class not found")

    val times = HashMap<Int, Pair<String, String>>()
    val unums = data.optJSONArray("unums_c") ?: JSONArray()
    val re = Regex("^(\\d+)\\s*<small>(\\d{1,2}:\\d{2})-(\\d{1,2}:\\d{2})")
    for (i in 0 until unums.length()) {
        val m = re.find(unums.optString(i))
        if (m != null) times[m.groupValues[1].toInt()] = Pair(m.groupValues[2], m.groupValues[3])
    }

    val predms = data.getJSONObject("predms")
    val teachers = data.optJSONObject("teachers")
    val roz = cls.getJSONObject("roz")

    val out = HashMap<Int, List<Lesson>>()
    for (dayKey in roz.keys().asSequence().toList()) {
        val dayObj = roz.getJSONObject(dayKey)
        val lessons = ArrayList<Lesson>()
        for (nKey in dayObj.keys().asSequence().toList().sortedBy { it.toInt() }) {
            val slot = dayObj.getJSONArray(nKey)
            if (slot.length() == 0) continue
            val tm = times[nKey.toInt()] ?: continue
            val items = ArrayList<Item>()
            for (i in 0 until slot.length()) {
                val x = slot.getJSONObject(i)
                val name = clean(predms.optString(x.get("p").toString()))
                val ds = x.opt("um")?.toString() == "1"
                val nums = x.optJSONArray("nums")
                if (nums == null || nums.length() == 0) {
                    items.add(Item(name, "", x.optInt("g"), ds))
                } else {
                    for (j in 0 until nums.length()) {
                        val nm = nums.getJSONObject(j)
                        val tid = nm.opt("t")?.toString() ?: ""
                        val teacher = clean(teachers?.optJSONObject(tid)?.optString("name"))
                        val g = if (nm.optInt("g") != 0) nm.optInt("g") else x.optInt("g")
                        items.add(Item(name, teacher, g, ds))
                    }
                }
            }
            lessons.add(Lesson(nKey.toInt(), tm.first, tm.second, items))
        }
        out[dayKey.toInt()] = lessons
    }
    return out
}

fun scheduleToJson(s: Schedule): String {
    val o = JSONObject()
    for ((day, lessons) in s) {
        val arr = JSONArray()
        for (l in lessons) {
            val lo = JSONObject()
            lo.put("n", l.n)
            lo.put("start", l.start)
            lo.put("end", l.end)
            val ia = JSONArray()
            for (item in l.items) {
                val io = JSONObject()
                io.put("name", item.name)
                io.put("teacher", item.teacher)
                io.put("group", item.group)
                io.put("ds", item.ds)
                ia.put(io)
            }
            lo.put("items", ia)
            arr.put(lo)
        }
        o.put(day.toString(), arr)
    }
    return o.toString()
}

fun scheduleFromJson(text: String): Schedule {
    val o = JSONObject(text)
    val out = HashMap<Int, List<Lesson>>()
    for (dayKey in o.keys().asSequence().toList()) {
        val arr = o.getJSONArray(dayKey)
        val lessons = ArrayList<Lesson>()
        for (i in 0 until arr.length()) {
            val lo = arr.getJSONObject(i)
            val ia = lo.getJSONArray("items")
            val items = ArrayList<Item>()
            for (j in 0 until ia.length()) {
                val io = ia.getJSONObject(j)
                items.add(Item(io.getString("name"), io.optString("teacher"), io.optInt("group"), io.optBoolean("ds")))
            }
            lessons.add(Lesson(lo.getInt("n"), lo.getString("start"), lo.getString("end"), items))
        }
        out[dayKey.toInt()] = lessons
    }
    return out
}

/* ===== Что показывать прямо сейчас ===== */

data class ViewState(
    val dateText: String,
    val lessons: List<Lesson>,
    val top: Int,        // индекс урока в верхней строке
    val nowIdx: Int,     // индекс идущего урока (или -1)
    val offset: Int,     // 0 = сегодня
    val nowMin: Int
)

private val MONTHS = arrayOf(
    "січня", "лютого", "березня", "квітня", "травня", "червня",
    "липня", "серпня", "вересня", "жовтня", "листопада", "грудня"
)
private val WD = arrayOf("Нд", "Пн", "Вт", "Ср", "Чт", "Пт", "Сб")

fun computeView(s: Schedule, now: Calendar): ViewState {
    val nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
    val wd = now.get(Calendar.DAY_OF_WEEK) - 1          // 0 = воскресенье
    var offset = 0
    var key = wd
    val today = s[wd].orEmpty()
    val todayActive = wd in 1..5 && today.isNotEmpty() && nowMin < today.last().endMin
    if (!todayActive) {
        for (o in 1..7) {
            val d = (wd + o) % 7
            if (d in 1..5 && !s[d].isNullOrEmpty()) {
                offset = o
                key = d
                break
            }
        }
    }
    val lessons = s[key].orEmpty()
    val target = now.clone() as Calendar
    target.add(Calendar.DAY_OF_YEAR, offset)
    val label = when (offset) {
        0 -> "Сьогодні"
        1 -> "Завтра"
        else -> WD[target.get(Calendar.DAY_OF_WEEK) - 1]
    }
    val dateText = "$label · ${target.get(Calendar.DAY_OF_MONTH)} ${MONTHS[target.get(Calendar.MONTH)]}"

    var first = 0
    var nowIdx = -1
    if (offset == 0) {
        val f = lessons.indexOfFirst { nowMin < it.endMin }
        first = if (f < 0) 0 else f
        nowIdx = lessons.indexOfFirst { nowMin >= it.startMin && nowMin < it.endMin }
    }
    val top = minOf(first, maxOf(0, lessons.size - 2))
    return ViewState(dateText, lessons, top, nowIdx, offset, nowMin)
}

/** Когда в следующий раз обновить виджет: начало/конец урока, полночь, раз в 5 минут во время урока. */
fun nextTickMillis(s: Schedule, now: Calendar): Long {
    val nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
    val wd = now.get(Calendar.DAY_OF_WEEK) - 1
    val today = if (wd in 1..5) s[wd].orEmpty() else emptyList()
    var next = Int.MAX_VALUE
    for (l in today) {
        if (l.startMin > nowMin) next = minOf(next, l.startMin)
        if (l.endMin > nowMin) next = minOf(next, l.endMin)
    }
    val c = now.clone() as Calendar
    c.set(Calendar.SECOND, 5)
    c.set(Calendar.MILLISECOND, 0)
    if (next == Int.MAX_VALUE) {
        c.add(Calendar.DAY_OF_YEAR, 1)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 1)
    } else {
        c.set(Calendar.HOUR_OF_DAY, next / 60)
        c.set(Calendar.MINUTE, next % 60)
    }
    var t = c.timeInMillis
    if (today.any { nowMin >= it.startMin && nowMin < it.endMin }) {
        t = minOf(t, System.currentTimeMillis() + 5 * 60_000L)
    }
    return maxOf(t, System.currentTimeMillis() + 30_000L)
}
