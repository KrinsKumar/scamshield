package app.scamshield

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.google.firebase.Firebase
import com.google.firebase.appcheck.appCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import com.google.firebase.initialize

class ScamShieldApp : Application() {
    lateinit var store: MessageStore
        private set
    val screener by lazy { Screener(this) }

    override fun onCreate() {
        super.onCreate()
        Firebase.initialize(this)
        // App Check is enforced for AI Logic. Debug builds print a token to logcat:
        // register it in Firebase console > App Check > Apps > Manage debug tokens.
        Firebase.appCheck.installAppCheckProviderFactory(
            if (BuildConfig.DEBUG) DebugAppCheckProviderFactory.getInstance()
            else PlayIntegrityAppCheckProviderFactory.getInstance(),
        )
        store = MessageStore(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.channel_name), NotificationManager.IMPORTANCE_HIGH),
        )
    }

    companion object { const val CHANNEL_ID = "risky" }
}
