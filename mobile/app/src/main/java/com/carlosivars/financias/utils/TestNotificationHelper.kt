package com.carlosivars.financias.utils

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.carlosivars.financias.R
import com.carlosivars.financias.data.TransactionRepository
import com.carlosivars.financias.notification.NotificationParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object TestNotificationHelper {

    private const val CHANNEL_ID = "financias_test_channel"
    private const val CHANNEL_NAME = "Notificaciones FinancIAs"

    private fun getAppIconBitmap(context: Context): Bitmap? {
        return try {
            val drawable = ContextCompat.getDrawable(context, R.mipmap.ic_launcher) ?: return null
            if (drawable is BitmapDrawable) {
                return drawable.bitmap
            }
            val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: 192
            val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: 192
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bitmap
        } catch (_: Exception) {
            null
        }
    }

    fun postRealSystemNotification(
        context: Context,
        title: String,
        text: String,
        subText: String? = null,
        packageName: String = "com.carlosivars.financias"
    ) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Canal para eventos y alertas de FinancIAs"
                enableVibration(true)
                setShowBadge(true)
            }
            notificationManager.createNotificationChannel(channel)
        }

        val notificationId = (System.currentTimeMillis() % 100000).toInt()
        val largeIcon = getAppIconBitmap(context)

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_financias)
            .apply {
                if (largeIcon != null) {
                    setLargeIcon(largeIcon)
                }
            }
            .setColor(Color.parseColor("#3B82F6"))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)

        if (!subText.isNullOrBlank()) {
            builder.setSubText(subText)
        }

        notificationManager.notify(notificationId, builder.build())

        // Aseguramos también inserción directa en el repositorio para prueba instantánea
        val now = System.currentTimeMillis()
        val parsed = NotificationParser.parse(packageName, title, text, now)
        if (parsed != null) {
            val hash = "test_${now}_${Math.abs(text.hashCode())}"
            CoroutineScope(Dispatchers.IO).launch {
                val repo = TransactionRepository(context)
                repo.saveTransaction(parsed, hash)
            }
        }
    }

    /** Avisos como los que envía cada banco. */
    enum class Sample(val label: String, val title: String, val text: String, val packageName: String) {
        BIZUM("Bizum", "Banco Sabadell", "Has recibido un Bizum de 10,00 EUR de Carlos.", "net.inverline.bancosabadell.officelocator.android"),
        SABADELL("Sabadell", "Banco Sabadell", "Pago con tarjeta de 34,00 EUR en Mercadona.", "net.inverline.bancosabadell.officelocator.android"),
        WALLET("Wallet", "Google Wallet", "45,00 € en Repsol", "com.google.android.apps.walletnfcrel"),
        BBVA("BBVA", "BBVA", "Has realizado un pago de 18,50 € en ZARA con tu tarjeta BBVA.", "com.bbva.bbvacontigo"),
        SANTANDER("Santander", "Santander", "Compra con tarjeta Santander de 22,00 EUR en Decathlon.", "es.santander.apps.android"),
        REVOLUT("Revolut", "Revolut", "Has gastado 9,20 € en Starbucks", "com.revolut.revolut"),
        UNKNOWN("Dudoso", "Banco", "Movimiento: cargo realizado 1.234,56 €", "com.bbva.bbvacontigo")
    }

    fun sendSample(context: Context, sample: Sample) =
        postRealSystemNotification(context, sample.title, sample.text, packageName = sample.packageName)
}
