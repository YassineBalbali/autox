package io.github.yassinebalbali.autox

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createNotificationChannels()
    }

    // Compte → Notifications → « Ouvrir les réglages » (FirebasePushService.openSystemSettings):
    // once the person has refused the prompt, Android stops showing it, and its settings are the
    // only way back.
    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "autox/notification-settings")
            .setMethodCallHandler { call, result ->
                if (call.method == "open") result.success(openNotificationSettings()) else result.notImplemented()
            }
    }

    private fun openNotificationSettings(): Boolean {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        }
        return try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) {
            false
        }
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
