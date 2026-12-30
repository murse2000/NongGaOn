package com.nonggaon.app.dispatch

import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import android.widget.RemoteViews
import androidx.work.*
import com.nonggaon.app.MainActivity
import com.nonggaon.app.NongGaOnApp
import com.nonggaon.app.R

class PricesWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context)
        if (context.favorites().isNotEmpty()) WorkManager.getInstance(context).enqueueUniqueWork(
            "widget-quotes", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<QuoteWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "prices.next") {
            context.store().edit().putInt("index", context.store().getInt("index", 0) + 1).apply()
            render(context)
        } else super.onReceive(context, intent)
    }

    companion object {
        fun render(c: Context) {
            val manager = AppWidgetManager.getInstance(c)
            val ids = manager.getAppWidgetIds(ComponentName(c, PricesWidget::class.java))
            if (ids.isEmpty()) return
            val list = c.favorites()
            val view = RemoteViews(c.packageName, R.layout.prices_widget)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), flags)
            view.setOnClickPendingIntent(R.id.price_lines, open)
            view.setOnClickPendingIntent(R.id.next_price, open)
            if (list.isNotEmpty()) {
                val index = c.store().getInt("index", 0) % list.size
                val f = list[index]
                val next = Intent(c, PricesWidget::class.java).setAction("prices.next")
                if (list.size > 1) view.setOnClickPendingIntent(R.id.next_price, PendingIntent.getBroadcast(c, 1, next, flags))
                view.setTextViewText(R.id.next_price, "농가온   ${f.label}" + if (list.size > 1) "   ${index+1}/${list.size} ›" else "")
                view.setTextViewText(R.id.price_lines, c.store().getString(f.label, "조회 중…"))
            }
            manager.updateAppWidget(ids, view)
        }
    }
}

class QuoteWorker(private val c: Context, params: WorkerParameters) : CoroutineWorker(c, params) {
    override suspend fun doWork(): Result {
        val repo = (c.applicationContext as NongGaOnApp).container.repository
        c.favorites().forEach { f ->
            c.store().edit().putString(f.label, readBoard(repo, f).summary()).apply()
            PricesWidget.render(c)
        }
        return Result.success()
    }
}
