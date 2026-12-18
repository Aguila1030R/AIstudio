package com.example.bluetooth

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.BlueChatApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class BlueChatConnectionService : Service() {

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var stateJob: Job? = null

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP_SERVICE) {
      val app = application as? BlueChatApplication
      app?.chatRepository?.setForegroundServiceEnabled(false)
      stopSelfCompat()
      return START_NOT_STICKY
    }

    val app = application as? BlueChatApplication
    if (app == null || !BluetoothPermissions.hasConnectPermission(this)) {
      stopSelfCompat()
      return START_NOT_STICKY
    }

    val activeCount = app.bluetoothManager.activePeerSessions.value.size
    val isListening = app.bluetoothManager.connectionState.value is ConnectionState.Listening
    val bleRadar = app.bluetoothManager.bleRadarActive.value

    val initialNotification =
      BlueChatNotifications.buildServiceNotification(
        context = this,
        activePeersCount = activeCount,
        isListening = isListening,
        bleRadarActive = bleRadar,
      )

    val startedOk =
      runCatching {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
              BlueChatNotifications.SERVICE_NOTIFICATION_ID,
              initialNotification,
              ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
          } else {
            startForeground(BlueChatNotifications.SERVICE_NOTIFICATION_ID, initialNotification)
          }
          true
        }
        .getOrDefault(false)

    if (!startedOk) {
      stopSelfCompat()
      return START_NOT_STICKY
    }

    if (stateJob == null) {
      stateJob =
        serviceScope.launch {
          combine(
            app.bluetoothManager.activePeerSessions,
            app.bluetoothManager.connectionState,
            app.bluetoothManager.bleRadarActive,
          ) { peers, connState, radar ->
            Triple(peers.size, connState is ConnectionState.Listening, radar)
          }
            .collect { (peerCount, listening, radar) ->
              val updated =
                BlueChatNotifications.buildServiceNotification(
                  context = this@BlueChatConnectionService,
                  activePeersCount = peerCount,
                  isListening = listening,
                  bleRadarActive = radar,
                )
              val nm = getSystemService(android.app.NotificationManager::class.java)
              nm?.notify(BlueChatNotifications.SERVICE_NOTIFICATION_ID, updated)
            }
        }
    }

    return START_STICKY
  }

  private fun stopSelfCompat() {
    stateJob?.cancel()
    stateJob = null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      stopForeground(STOP_FOREGROUND_REMOVE)
    } else {
      @Suppress("DEPRECATION")
      stopForeground(true)
    }
    stopSelf()
  }

  override fun onDestroy() {
    stateJob?.cancel()
    serviceScope.cancel()
    super.onDestroy()
  }

  companion object {
    const val ACTION_START_OR_SYNC = "com.example.action.START_BLUECHAT_SERVICE"
    const val ACTION_STOP_SERVICE = "com.example.action.STOP_BLUECHAT_SERVICE"

    fun syncServiceState(context: Context, shouldRun: Boolean) {
      if (shouldRun && BluetoothPermissions.hasConnectPermission(context)) {
        val intent =
          Intent(context, BlueChatConnectionService::class.java).apply {
            action = ACTION_START_OR_SYNC
          }
        runCatching { ContextCompat.startForegroundService(context, intent) }
      } else {
        runCatching {
          context.stopService(Intent(context, BlueChatConnectionService::class.java))
        }
      }
    }
  }
}
