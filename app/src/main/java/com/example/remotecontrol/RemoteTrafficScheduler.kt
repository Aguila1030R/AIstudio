package com.example.remotecontrol

import com.example.bluetooth.BlueChatPacket
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class RemoteTrafficPriority {
  HIGH,   // Session handshake, stop/revoke, touch & actions
  MEDIUM, // Device info, camera capture, SAF browse, ACKs
  LOW,    // Adaptive screen frames (latest-frame-wins)
}

/**
 * Prioritizes Bluetooth control commands over screen video frames and bulk transfers so
 * the limited ~1-2 Mbps RFCOMM channel never freezes remote touch input or emergency stop.
 */
class RemoteTrafficScheduler(
  private val sender: suspend (targetAddress: String, packet: BlueChatPacket) -> Boolean,
) {
  private data class QueuedPacket(
    val targetAddress: String,
    val packet: BlueChatPacket,
    val enqueuedAtMs: Long = System.currentTimeMillis(),
  )

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val highQueue = Channel<QueuedPacket>(capacity = 64)
  private val mediumQueue = Channel<QueuedPacket>(capacity = 64)
  private val latestScreenFrame = AtomicReference<QueuedPacket?>(null)
  private val screenNotifySignal = Channel<Unit>(capacity = Channel.CONFLATED)

  private val droppedFramesCounter = AtomicInteger(0)
  @Volatile private var lastObservedRttMs: Long? = null
  @Volatile private var workerJob: Job? = null

  fun start() {
    if (workerJob?.isActive == true) return
    workerJob =
      scope.launch {
        while (true) {
          val highItem = highQueue.tryReceive().getOrNull()
          if (highItem != null) {
            dispatchWithLatencyMeasure(highItem)
            continue
          }

          val medItem = mediumQueue.tryReceive().getOrNull()
          if (medItem != null) {
            dispatchWithLatencyMeasure(medItem)
            continue
          }

          val lowScreen = latestScreenFrame.getAndSet(null)
          if (lowScreen != null) {
            dispatchWithLatencyMeasure(lowScreen)
            continue
          }

          // Wait briefly for next signal across queues without busy-spinning
          val nextHigh = highQueue.tryReceive().getOrNull()
          if (nextHigh != null) {
            dispatchWithLatencyMeasure(nextHigh)
            continue
          }
          val nextMed = mediumQueue.tryReceive().getOrNull()
          if (nextMed != null) {
            dispatchWithLatencyMeasure(nextMed)
            continue
          }
          if (latestScreenFrame.get() == null) {
            screenNotifySignal.tryReceive()
            delay(12L)
          }
        }
      }
  }

  private suspend fun dispatchWithLatencyMeasure(item: QueuedPacket) {
    val start = System.currentTimeMillis()
    try {
      val ok = sender(item.targetAddress, item.packet)
      if (ok && item.packet is BlueChatPacket.RemoteScreenFrame) {
        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        lastObservedRttMs = elapsed
      }
    } catch (ce: CancellationException) {
      throw ce
    } catch (_: Throwable) {
      // Transport failure handled by BluetoothChatManager session lifecycle
    }
  }

  fun enqueue(
    targetAddress: String,
    packet: BlueChatPacket,
    priority: RemoteTrafficPriority,
  ) {
    if (targetAddress.isBlank()) return
    start()
    when (priority) {
      RemoteTrafficPriority.HIGH -> {
        highQueue.trySend(QueuedPacket(targetAddress, packet))
      }
      RemoteTrafficPriority.MEDIUM -> {
        mediumQueue.trySend(QueuedPacket(targetAddress, packet))
      }
      RemoteTrafficPriority.LOW -> {
        val replaced = latestScreenFrame.getAndSet(QueuedPacket(targetAddress, packet))
        if (replaced != null) {
          droppedFramesCounter.incrementAndGet()
        }
        screenNotifySignal.trySend(Unit)
      }
    }
  }

  fun currentProfile(peerRttMs: Long?): AdaptiveQualityProfile {
    val pending = if (latestScreenFrame.get() != null) 1 else 0
    val combinedLatency =
      when {
        peerRttMs != null && lastObservedRttMs != null -> maxOf(peerRttMs, lastObservedRttMs!!)
        else -> peerRttMs ?: lastObservedRttMs
      }
    return AdaptiveQualityProfile.selectForChannel(combinedLatency, pending)
  }

  fun droppedFrameCount(): Int = droppedFramesCounter.get()

  fun clearPendingMedia() {
    latestScreenFrame.set(null)
  }

  fun resetStats() {
    droppedFramesCounter.set(0)
    lastObservedRttMs = null
    latestScreenFrame.set(null)
  }

  fun shutdown() {
    clearPendingMedia()
    workerJob?.cancel()
    workerJob = null
  }
}
