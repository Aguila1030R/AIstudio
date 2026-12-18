package com.example.remotecontrol

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import org.json.JSONObject

class RemoteDeviceInfoProvider(private val context: Context) {

  fun collectAuthorizedJson(
    policy: RemoteDeviceInfoFieldPolicy,
    deviceName: String,
    bluetoothStatus: String,
    sessionStatus: String,
  ): String {
    val batteryIntent =
      runCatching {
          context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }
        .getOrNull()
    val bm = context.getSystemService(BatteryManager::class.java)
    val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val pctFromIntent =
      if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else null
    val batteryPct =
      pctFromIntent
        ?: runCatching { bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }
          .getOrNull()
          ?.takeIf { it in 0..100 }
        ?: 0

    val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
    val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val isCharging =
      plugged != 0 ||
        status == BatteryManager.BATTERY_STATUS_CHARGING ||
        status == BatteryManager.BATTERY_STATUS_FULL

    return JSONObject()
      .apply {
        put("updatedAtMs", System.currentTimeMillis())
        if (policy.shareDeviceName) put("deviceName", deviceName)
        if (policy.shareBattery) {
          put("batteryPercent", batteryPct)
          put("isCharging", isCharging)
        }
        if (policy.shareHardwareModel) {
          put("manufacturer", Build.MANUFACTURER.orEmpty())
          put("model", Build.MODEL.orEmpty())
        }
        if (policy.shareAndroidVersion) {
          put("androidVersion", Build.VERSION.RELEASE.orEmpty())
          put("sdkInt", Build.VERSION.SDK_INT)
        }
        if (policy.shareBluetoothDetails) {
          put("bluetoothState", bluetoothStatus)
        }
        if (policy.shareSessionStatus) {
          put("sessionStatus", sessionStatus)
        }
      }
      .toString()
  }

  companion object {
    fun parseSnapshot(jsonString: String): RemoteDeviceInfoSnapshot {
      val obj = runCatching { JSONObject(jsonString) }.getOrElse { return RemoteDeviceInfoSnapshot() }
      return RemoteDeviceInfoSnapshot(
        deviceName = obj.optString("deviceName", "No compartido"),
        batteryPercent = if (obj.has("batteryPercent")) obj.optInt("batteryPercent") else null,
        isCharging = if (obj.has("isCharging")) obj.optBoolean("isCharging") else null,
        manufacturer = if (obj.has("manufacturer")) obj.optString("manufacturer") else null,
        model = if (obj.has("model")) obj.optString("model") else null,
        androidVersion = if (obj.has("androidVersion")) obj.optString("androidVersion") else null,
        sdkInt = if (obj.has("sdkInt")) obj.optInt("sdkInt") else null,
        bluetoothState = if (obj.has("bluetoothState")) obj.optString("bluetoothState") else null,
        sessionStatus = if (obj.has("sessionStatus")) obj.optString("sessionStatus") else null,
        updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis()),
      )
    }
  }
}
