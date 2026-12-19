package com.example.flashcardapp.receiver

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.flashcardapp.MainActivity
import com.example.flashcardapp.R
import com.example.flashcardapp.data.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Posts a single notification on app open reminding the user to resume and finish
 * their most recent unfinished pack from where they left off.
 */
object ResumePackNotifier {
    private const val CHANNEL_ID = "anki_prep_resume_pack"
    private const val NOTIFICATION_ID = 2025
    private const val PREFS_NAME = "ankiprep_settings"
    private const val KEY_LAST_PACK_ID = "last_studied_pack_id"

    private val hasNotifiedThisLaunch = AtomicBoolean(false)

    fun recordLastStudiedPack(context: Context, deckId: Long) {
        if (deckId <= 0L) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_PACK_ID, deckId)
            .apply()
    }

    suspend fun notifyIfUnfinishedPackOnOpen(context: Context) = withContext(Dispatchers.IO) {
        if (!hasNotifiedThisLaunch.compareAndSet(false, true)) return@withContext

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return@withContext
        }

        val appDb = AppDatabase.getInstance(context)
        val allDecks = appDb.deckDao().getAllDecksOnce()
        if (allDecks.isEmpty()) return@withContext

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastPackId = prefs.getLong(KEY_LAST_PACK_ID, -1L)

        // Prioritize the last studied pack, then any other unfinished pack
        val orderedDecks = if (lastPackId > 0L) {
            allDecks.sortedByDescending { if (it.id == lastPackId) 1 else 0 }
        } else {
            allDecks.sortedByDescending { it.lastSyncTimestamp }
        }

        val cardDao = appDb.cardDao()
        val ledgerDao = appDb.deckProgressLedgerDao()

        var targetName: String? = null
        var attempted = 0
        var total = 0

        for (deck in orderedDecks) {
            val deckTotal = cardDao.getCardCountForDeck(deck.id)
            if (deckTotal <= 0) continue
            val deckAttempted = ledgerDao.getAttemptedCountForDeck(deck.id)
            if (deckAttempted in 1 until deckTotal) {
                targetName = deck.name
                attempted = deckAttempted
                total = deckTotal
                break
            }
        }

        val packName = targetName ?: return@withContext
        val remaining = (total - attempted).coerceAtLeast(1)

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Resume Unfinished Pack",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Reminds you to resume and finish your in-progress pack"
            }
            notificationManager.createNotificationChannel(channel)
        }

        val activityIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            activityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.app_logo)
            .setContentTitle("Resume $packName")
            .setContentText("You're at $attempted/$total ($remaining left). Pick up where you left off and finish the pack!")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        notificationManager.notify(NOTIFICATION_ID, notification)
    }
}
