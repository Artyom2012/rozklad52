package ua.school.rozklad9b

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val pad = (24 * d).toInt()

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_VERTICAL
        box.setPadding(pad, pad, pad, pad)
        box.setBackgroundColor(Color.parseColor("#0A4A30"))

        val title = TextView(this)
        title.text = "Розклад 9-Б"
        title.textSize = 26f
        title.setTextColor(Color.WHITE)
        title.setTypeface(title.typeface, android.graphics.Typeface.BOLD)

        val info = TextView(this)
        info.text = "Віджет додається так:\n\n" +
            "1. Утримуйте палець на порожньому місці робочого столу.\n" +
            "2. Оберіть «Віджети».\n" +
            "3. Знайдіть «Розклад 9-Б» і перетягніть його на екран (розмір 4×2).\n\n" +
            "Розклад оновлюється сам. Крапка в куті віджета: зелена — дані з сайту, жовта — збережена копія. " +
            "Натисніть на віджет, щоб оновити вручну."
        info.textSize = 16f
        info.setTextColor(Color.parseColor("#EAFFF4"))
        info.setPadding(0, pad / 2, 0, pad / 2)

        val btn = Button(this)
        btn.text = "Оновити розклад зараз"
        btn.setOnClickListener {
            sendBroadcast(Intent(this, ScheduleWidget::class.java).setAction(ScheduleWidget.ACTION_REFRESH))
        }

        box.addView(title)
        box.addView(info)
        box.addView(btn)
        setContentView(box)
    }
}
