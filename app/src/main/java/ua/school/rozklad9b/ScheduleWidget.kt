package ua.school.rozklad9b

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar

class ScheduleWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val app = context.applicationContext
        // 1. СИНХРОННО рисуем начальный виджет сразу в onUpdate (критично для Xiaomi MIUI/HyperOS)
        try {
            val schedule = loadSchedule(app)
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            render(app, schedule, prefs.getBoolean("live", false), appWidgetIds)
        } catch (e: Exception) {
            // Запасной минимальный виджет, если кэш ещё не прочитан
            val fallback = RemoteViews(app.packageName, R.layout.widget)
            fallback.setTextViewText(R.id.date, "9-Б")
            appWidgetManager.updateAppWidget(appWidgetIds, fallback)
        }

        // 2. В фоне обновляем расписание с сайта и ставим таймер
        val pending = goAsync()
        Thread {
            try {
                update(app, false, appWidgetIds)
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }.start()
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH || intent.action == ACTION_TICK) {
            val app = context.applicationContext
            val force = intent.action == ACTION_REFRESH
            val pending = goAsync()
            Thread {
                try {
                    update(app, force, null)
                } catch (_: Exception) {
                } finally {
                    pending.finish()
                }
            }.start()
        }
    }

    companion object {
        const val ACTION_REFRESH = "ua.school.rozklad9b.REFRESH"
        const val ACTION_TICK = "ua.school.rozklad9b.TICK"
        private const val PREFS = "rozklad"
        private const val REFETCH_MS = 25 * 60_000L

        private class Row(val root: Int, val num: Int, val name: Int, val sub: Int, val bar: Int)

        private val ROWS = listOf(
            Row(R.id.row1, R.id.num1, R.id.name1, R.id.sub1, R.id.bar1),
            Row(R.id.row2, R.id.num2, R.id.name2, R.id.sub2, R.id.bar2)
        )

        fun update(ctx: Context, force: Boolean, explicitIds: IntArray? = null) {
            val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

            var schedule = loadSchedule(ctx)
            render(ctx, schedule, prefs.getBoolean("live", false), explicitIds)
            scheduleNext(ctx, schedule)

            val now = System.currentTimeMillis()
            if (force || now - prefs.getLong("fetched", 0L) > REFETCH_MS) {
                try {
                    val data = extractData(fetchHtml())
                    val fresh = buildSchedule(data)
                    prefs.edit()
                        .putString("schedule", scheduleToJson(fresh))
                        .putLong("fetched", now)
                        .putBoolean("live", true)
                        .apply()
                    schedule = fresh
                } catch (_: Exception) {
                    prefs.edit().putBoolean("live", false).apply()
                }
                render(ctx, schedule, prefs.getBoolean("live", false), explicitIds)
                scheduleNext(ctx, schedule)
            }
        }

        private fun fetchHtml(): String {
            val conn = URL(SOURCE_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 6000
            conn.readTimeout = 8000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
            try {
                if (conn.responseCode != 200) throw IOException("HTTP " + conn.responseCode)
                return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }

        private fun loadSchedule(ctx: Context): Schedule {
            val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val saved = prefs.getString("schedule", null)
            if (saved != null) {
                try {
                    return scheduleFromJson(saved)
                } catch (_: Exception) {
                }
            }
            val text = ctx.assets.open("snapshot.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            return scheduleFromJson(text)
        }

        private fun render(ctx: Context, schedule: Schedule, live: Boolean, explicitIds: IntArray?) {
            val v = computeView(schedule, Calendar.getInstance())
            val rv = RemoteViews(ctx.packageName, R.layout.widget)

            rv.setTextViewText(R.id.date, v.dateText)
            rv.setTextColor(R.id.dot, if (live) 0xFFD2FF6A.toInt() else 0xFFFFD24D.toInt())

            if (v.lessons.isEmpty()) {
                val r = ROWS[0]
                rv.setViewVisibility(r.root, View.VISIBLE)
                rv.setTextViewText(r.num, "–")
                rv.setTextViewText(r.name, "Уроків немає")
                rv.setTextViewText(r.sub, "")
                rv.setViewVisibility(r.bar, View.GONE)
                rv.setViewVisibility(ROWS[1].root, View.INVISIBLE)
            } else {
                for ((i, r) in ROWS.withIndex()) {
                    val idx = v.top + i
                    val l = v.lessons.getOrNull(idx)
                    if (l == null) {
                        rv.setViewVisibility(r.root, View.INVISIBLE)
                        continue
                    }
                    rv.setViewVisibility(r.root, View.VISIBLE)
                    val isNow = idx == v.nowIdx
                    val past = v.offset == 0 && v.nowMin >= l.endMin

                    var title = l.items.map { it.name }.distinct().joinToString(" / ")
                    if (l.items.any { it.ds }) title += "  · ДС"
                    if (l.items.map { it.group }.filter { it != 0 }.distinct().size > 1) title += " · 2 гр."
                    val teachers = l.items.map { it.teacher }.filter { it.isNotEmpty() }.distinct().joinToString(", ")
                    val sub = pad(l.start) + "–" + pad(l.end) + (if (teachers.isNotEmpty()) " · $teachers" else "")

                    rv.setTextViewText(r.num, l.n.toString())
                    rv.setTextViewText(r.name, title)
                    rv.setTextViewText(r.sub, sub)

                    rv.setTextColor(r.num, if (isNow) 0xFFD2FF6A.toInt() else 0xFFFFFFFF.toInt())
                    rv.setTextColor(r.name, if (past) 0x99FFFFFF.toInt() else 0xFFFFFFFF.toInt())
                    rv.setTextColor(r.sub, if (past) 0x77EAFFF4.toInt() else 0xD9EAFFF4.toInt())

                    if (isNow) {
                        val len = l.endMin - l.startMin
                        val pct = if (len > 0) ((v.nowMin - l.startMin) * 100 / len).coerceIn(0, 100) else 0
                        rv.setViewVisibility(r.bar, View.VISIBLE)
                        rv.setProgressBar(r.bar, 100, pct, false)
                    } else {
                        rv.setViewVisibility(r.bar, View.GONE)
                    }
                }
            }

            val refresh = Intent(ctx, ScheduleWidget::class.java).setAction(ACTION_REFRESH)
            val pi = PendingIntent.getBroadcast(
                ctx, 1, refresh, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            rv.setOnClickPendingIntent(R.id.root, pi)

            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = explicitIds ?: mgr.getAppWidgetIds(ComponentName(ctx, ScheduleWidget::class.java))
            if (ids.isNotEmpty()) {
                mgr.updateAppWidget(ids, rv)
            }
        }

        private fun scheduleNext(ctx: Context, schedule: Schedule) {
            try {
                val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                val tick = Intent(ctx, ScheduleWidget::class.java).setAction(ACTION_TICK)
                val pi = PendingIntent.getBroadcast(
                    ctx, 0, tick, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val at = nextTickMillis(schedule, Calendar.getInstance())
                am.setAndAllowWhileIdle(AlarmManager.RTC, at, pi)
            } catch (_: Exception) {
                // Игнорируем ограничение будильников на Android 14+
            }
        }
    }
}
