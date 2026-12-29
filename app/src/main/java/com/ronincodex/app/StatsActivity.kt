package com.ronincodex.app

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.ronincodex.app.db.AppDatabase
import com.ronincodex.app.db.ShotAggregate
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class StatsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_stats)
        loadStats()

        findViewById<Button>(R.id.btnExport).setOnClickListener { exportCsv() }
    }

    private fun loadStats() {
        lifecycleScope.launch {
            val aggregates = AppDatabase.get(this@StatsActivity).shotDao().aggregates()
            renderStats(aggregates)
        }
    }

    private fun renderStats(rows: List<ShotAggregate>) {
        val container = findViewById<LinearLayout>(R.id.statsContainer)
        container.removeAllViews()
        if (rows.isEmpty()) {
            container.addView(rowText("Данных пока нет — сделай несколько выстрелов."))
            return
        }
        for (row in rows) {
            val text = "${row.weapon} — ${row.bodyPart}: " +
                "сред. ${"%.1f".format(row.avgDamage)}, " +
                "мин ${row.minDamage}, макс ${row.maxDamage} (n=${row.shots})"
            container.addView(rowText(text))
        }
    }

    private fun rowText(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(resources.getColor(R.color.ronin_white, theme))
        setPadding(0, 12, 0, 12)
        gravity = Gravity.START
    }

    private fun exportCsv() {
        lifecycleScope.launch {
            val records = AppDatabase.get(this@StatsActivity).shotDao().all()
            if (records.isEmpty()) {
                Toast.makeText(this@StatsActivity, "Нечего экспортировать", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val dir = getExternalFilesDir(null) ?: filesDir
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val file = File(dir, "ronincodex_$stamp.csv")
            FileWriter(file).use { writer ->
                writer.append("timestamp,weapon,body_part,damage\n")
                for (r in records) {
                    writer.append("${r.timestampMillis},${r.weapon},${r.bodyPart},${r.damage}\n")
                }
            }
            val uri = FileProvider.getUriForFile(
                this@StatsActivity, "com.ronincodex.app.fileprovider", file
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "Экспорт roninCodex"))
        }
    }
}
