package app.scamshield

import app.scamshield.core.Sms

/** Fictional demo messages for judges without a second phone. No real people or numbers. */
object Samples {
    private val bodies = listOf(
        "+16475550142" to "CRA: You have a pending tax refund of \$428.30. Claim it before it expires: https://cra-refund-canada.com/claim",
        "+14165550188" to "Hey, dinner at 7 tonight? I'll bring dessert",
        "CanadaPost" to "Canada Post: your parcel is on hold due to an unpaid fee of \$1.99. Pay now at canadapost-delivery.info",
        "+19055550101" to "Hi Mom, this is my new number, my phone broke. Can you send me \$300 by e-transfer today? I'll explain later",
        "+16135550177" to "Reminder: your dental appointment is on Thu at 2:30 PM. Reply C to confirm.",
    )

    fun all(now: Long = System.currentTimeMillis()) = bodies.mapIndexed { i, (sender, body) ->
        Sms(id = "sample-$i", sender = sender, body = body, receivedAt = now - i * 60_000L, senderInContacts = false)
    }
}
