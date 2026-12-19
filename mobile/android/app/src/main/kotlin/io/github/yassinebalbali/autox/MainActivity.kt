package io.github.yassinebalbali.autox

import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.os.Bundle
import io.flutter.embedding.android.FlutterActivity

class MainActivity : FlutterActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createNotificationChannels()
    }

    // The channels the server names (PushKind on the API), so each can be turned off in Android's
    // settings. Creating an existing channel again changes nothing the person has set.
    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val messages = NotificationChannel("messages", "Messages", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Un nouveau message dans une conversation. Le texte du message n’est jamais affiché."
        }
        manager.createNotificationChannel(messages)
        val priceDrops = NotificationChannel("price-drops", "Baisses de prix", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Le prix d’une annonce de vos favoris a baissé d’au moins 2 % et 100 €."
        }
        manager.createNotificationChannel(priceDrops)
    }
}
