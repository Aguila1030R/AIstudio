package com.example.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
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
import com.example.MainActivity
import com.example.R

object BlueChatNotifications {
  const val CHANNEL_SERVICE = "bluechat_service"
  const val CHANNEL_MESSAGES = "bluechat_messages"
  const val CHANNEL_SOS = "bluechat_sos"
  const val CHANNEL_BRIDGE = "bluechat_bridge"

  const val SERVICE_NOTIFICATION_ID = 1001
  const val EXTRA_PEER_ADDRESS = "extra_peer_address"
  const val EXTRA_OPEN_TAB = "extra_open_tab"
  const val EXTRA_OPEN_BRIDGE = "extra_open_bridge"

  fun ensureChannels(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = context.getSystemService(NotificationManager::class.java) ?: return

    val serviceChannel =
      NotificationChannel(
        CHANNEL_SERVICE,
        "Servicio Bluetooth BlueChat",
        NotificationManager.IMPORTANCE_LOW,
      )
        .apply {
          description = "Mantiene activa la escucha y enlaces RFCOMM en segundo plano"
          setShowBadge(false)
        }

    val messageChannel =
      NotificationChannel(
        CHANNEL_MESSAGES,
        "Mensajes y archivos Bluetooth",
        NotificationManager.IMPORTANCE_HIGH,
      )
        .apply { description = "Notifica mensajes, notas de voz y archivos recibidos sin internet" }

    val sosChannel =
      NotificationChannel(
        CHANNEL_SOS,
        "Alertas SOS BlueNet",
        NotificationManager.IMPORTANCE_HIGH,
      )
        .apply {
          description = "Avisos prioritarios de emergencia propagados por la red Mesh"
          enableVibration(true)
        }

    val bridgeChannel =
      NotificationChannel(
        CHANNEL_BRIDGE,
        "Solicitudes Bluetooth Puente",
        NotificationManager.IMPORTANCE_HIGH,
      )
        .apply {
          description = "Solicitudes de autorización cuando el modo Puente está en Manual"
          enableVibration(true)
        }

    manager.createNotificationChannel(serviceChannel)
    manager.createNotificationChannel(messageChannel)
    manager.createNotificationChannel(sosChannel)
    manager.createNotificationChannel(bridgeChannel)
  }

  fun canPostNotifications(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    } else {
      true
    }
  }

  fun buildServiceNotification(
    context: Context,
    activePeersCount: Int,
    isListening: Boolean,
    bleRadarActive: Boolean,
  ): Notification {
    ensureChannels(context)
    val openAppIntent =
      Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val contentPendingIntent =
      PendingIntent.getActivity(
        context,
        10,
        openAppIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val stopIntent =
      Intent(context, BlueChatConnectionService::class.java).apply {
        action = BlueChatConnectionService.ACTION_STOP_SERVICE
      }
    val stopPendingIntent =
      PendingIntent.getService(
        context,
        11,
        stopIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val statusText =
      buildString {
        when {
          activePeersCount > 0 -> append("$activePeersCount nodo(s) RFCOMM conectados")
          isListening -> append("Esperando conexiones entrantes RFCOMM")
          else -> append("Modo enlace activo")
        }
        if (bleRadarActive) {
          append(" • Radar BLE activo")
        }
      }

    return NotificationCompat.Builder(context, CHANNEL_SERVICE)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle("BlueNet activo en segundo plano")
      .setContentText(statusText)
      .setOngoing(true)
      .setSilent(true)
      .setContentIntent(contentPendingIntent)
      .addAction(0, "Detener servicio", stopPendingIntent)
      .build()
  }

  @SuppressLint("MissingPermission")
  fun notifyIncomingMessage(
    context: Context,
    peerAddress: String,
    senderName: String,
    previewText: String,
  ) {
    if (!canPostNotifications(context)) return
    ensureChannels(context)
    val intent =
      Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_PEER_ADDRESS, peerAddress)
      }
    val pendingIntent =
      PendingIntent.getActivity(
        context,
        peerAddress.hashCode(),
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val notification =
      NotificationCompat.Builder(context, CHANNEL_MESSAGES)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle(senderName.ifBlank { "Mensaje Bluetooth" })
        .setContentText(previewText)
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setContentIntent(pendingIntent)
        .build()
    runCatching {
      NotificationManagerCompat.from(context).notify(peerAddress.hashCode(), notification)
    }
  }

  @SuppressLint("MissingPermission")
  fun notifySosAlert(
    context: Context,
    authorName: String,
    title: String,
    body: String,
  ) {
    if (!canPostNotifications(context)) return
    ensureChannels(context)
    val intent =
      Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_OPEN_TAB, "bluenet")
      }
    val pendingIntent =
      PendingIntent.getActivity(
        context,
        9090,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val notification =
      NotificationCompat.Builder(context, CHANNEL_SOS)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle("SOS BlueNet • $authorName")
        .setContentText("$title: $body")
        .setStyle(NotificationCompat.BigTextStyle().bigText("$title\n$body"))
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setContentIntent(pendingIntent)
        .build()
    runCatching {
      NotificationManagerCompat.from(context)
        .notify(("sos_$authorName$title").hashCode(), notification)
    }
  }

  fun buildScreenProjectionNotification(
    context: Context,
    peerName: String,
    stopPendingIntent: PendingIntent,
  ): Notification {
    ensureChannels(context)
    val openAppIntent =
      Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val contentPendingIntent =
      PendingIntent.getActivity(
        context,
        2001,
        openAppIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    return NotificationCompat.Builder(context, CHANNEL_SERVICE)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle("Compartiendo pantalla por Bluetooth")
      .setContentText("Transmitiendo a ${peerName.ifBlank { "dispositivo remoto" }} (cifrado E2E)")
      .setOngoing(true)
      .setSilent(true)
      .setContentIntent(contentPendingIntent)
      .addAction(0, "Detener transmisión", stopPendingIntent)
      .build()
  }

  @SuppressLint("MissingPermission")
  fun notifyBridgeJoinRequest(
    context: Context,
    requesterName: String,
    requestId: String,
  ) {
    if (!canPostNotifications(context)) return
    ensureChannels(context)
    val intent =
      Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_OPEN_BRIDGE, true)
      }
    val pendingIntent =
      PendingIntent.getActivity(
        context,
        requestId.hashCode(),
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val notification =
      NotificationCompat.Builder(context, CHANNEL_BRIDGE)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle("Solicitud Bluetooth Puente")
        .setContentText("$requesterName quiere usar este teléfono como puente cifrado.")
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setContentIntent(pendingIntent)
        .build()
    runCatching {
      NotificationManagerCompat.from(context).notify(requestId.hashCode(), notification)
    }
  }
}
