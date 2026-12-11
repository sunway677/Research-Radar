package com.researchradar.app.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.researchradar.app.MainActivity
import com.researchradar.app.R
import com.researchradar.app.data.Paper
import com.researchradar.app.tr
import java.util.Locale

object Notifier {
    private const val CHANNEL = "high_value"
    private const val MAX_INDIVIDUAL = 5
    const val EXTRA_PAPER_ID = "paperId"

    fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL, tr("高价值论文", "High-value papers"), NotificationManager.IMPORTANCE_DEFAULT)
        channel.description = tr(
            "与你的研究方向高度相关，且评分高或已录用的论文",
            "Papers that match your interests and are well rated or accepted",
        )
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun open(context: Context, paperId: String?, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        paperId?.let { intent.putExtra(EXTRA_PAPER_ID, it) }
        return PendingIntent.getActivity(
            context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Shows the top few papers individually and folds the rest into one summary. */
    fun notifyPapers(context: Context, papers: List<Paper>) {
        if (!canNotify(context)) return
        val manager = NotificationManagerCompat.from(context)
        papers.take(MAX_INDIVIDUAL).forEach { p ->
            val rating = p.avgRating?.let { avg ->
                String.format(Locale.US, " · %s %.1f", tr("均分", "avg"), avg) + (p.ratingMax?.let { "/${it.toInt()}" } ?: "")
            }.orEmpty()
            val line = "${p.venueLabel} · ${tr("相关度", "relevance")} ${p.relevance.toInt()}$rating"
            val n = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_radar)
                .setContentTitle(p.title)
                .setContentText(line)
                .setStyle(NotificationCompat.BigTextStyle().bigText(line + "\n" + p.matched.joinToString(", ")))
                .setContentIntent(open(context, p.id, p.id.hashCode()))
                .setAutoCancel(true)
                .build()
            manager.notify(p.id.hashCode(), n)
        }
        val rest = papers.size - MAX_INDIVIDUAL
        if (rest > 0) {
            val n = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_radar)
                .setContentTitle(tr("另有 $rest 篇高价值论文", "$rest more high-value papers"))
                .setContentText(tr("打开科研雷达查看", "Open Research Radar to see them"))
                .setContentIntent(open(context, null, 0))
                .setAutoCancel(true)
                .build()
            manager.notify(0, n)
        }
    }
}
