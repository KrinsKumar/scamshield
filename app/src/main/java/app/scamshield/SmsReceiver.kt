package app.scamshield

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.scamshield.core.RuleEngine
import app.scamshield.core.Sms

/**
 * Tier 1, in the background, no AI: the on-device model only runs while the app is in the
 * foreground, so here we run the cheap rule check and notify if the text looks risky.
 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (parts.isEmpty()) return
        val sender = parts.first().displayOriginatingAddress ?: "Unknown"
        val body = parts.joinToString("") { it.displayMessageBody ?: "" }
        val app = context.applicationContext as ScamShieldApp
        val sms = Sms(
            id = "${parts.first().timestampMillis}-${sender.hashCode()}",
            sender = sender,
            body = body,
            receivedAt = parts.first().timestampMillis,
            senderInContacts = Contacts.isKnown(context, sender),
        )
        val risk = RuleEngine.score(sms, RemoteRules.current)
        app.store.upsert(Checked(sms, risk))
        if (risk.risky) notifyRisky(context, sms)
    }

    private fun notifyRisky(context: Context, sms: Sms) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = PendingIntent.getActivity(
            context, sms.id.hashCode(),
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_MESSAGE_ID, sms.id).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, ScamShieldApp.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("This message looks risky")
            .setContentText("From ${sms.sender}. Tap to check it privately on your phone.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        NotificationManagerCompat.from(context).notify(sms.id.hashCode(), n)
    }
}
