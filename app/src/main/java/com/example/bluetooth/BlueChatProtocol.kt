package com.example.bluetooth

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class MeshWirePacket(
  val packetId: String,
  val packetType: String,
  val originNodeId: String,
  val originName: String,
  val targetNodeId: String? = null,
  val hopCount: Int,
  val maxHops: Int,
  val createdAt: Long,
  val expiresAt: Long,
  val payloadJson: String,
  val signatureBase64: String,
  val sha256: String,
)

sealed interface BlueChatPacket {
  data class Hello(
    val userName: String,
    val senderId: String = "",
    val nodeId: String = "",
    val identityPublicKey: String = "",
    val ecdhPublicKey: String = "",
    val signature: String = "",
  ) : BlueChatPacket

  data class ChatMessage(
    val id: String,
    val senderName: String,
    val text: String,
    val timestamp: Long,
    val armAutoReconnect: Boolean = true,
    val replyToMessageId: String? = null,
    val replyPreviewText: String? = null,
    val audioDurationMs: Long = 0L,
  ) : BlueChatPacket

  data class Ack(val messageId: String, val timestamp: Long) : BlueChatPacket

  data class Ping(val sentAtMs: Long) : BlueChatPacket

  data class Pong(val pingSentAtMs: Long, val respondedAtMs: Long) : BlueChatPacket

  data class PinToggle(
    val messageId: String,
    val isPinned: Boolean,
    val timestamp: Long,
  ) : BlueChatPacket

  data class DisconnectNotice(val reason: String) : BlueChatPacket

  data class EncryptedEnvelope(
    val ivBase64: String,
    val ciphertextBase64: String,
    val compressed: Boolean = false,
  ) : BlueChatPacket

  data class MeshInventory(
    val senderNodeId: String,
    val packetIds: List<String>,
    val sinceTimestamp: Long = 0L,
  ) : BlueChatPacket

  data class MeshSyncData(val packets: List<MeshWirePacket>) : BlueChatPacket

  data class FileOffer(
    val transferId: String,
    val fileName: String,
    val mimeType: String,
    val totalBytes: Long,
    val totalChunks: Int,
    val sha256: String,
    val senderName: String,
    val timestamp: Long,
    val chunkSizeBytes: Int = 16384,
    val audioDurationMs: Long = 0L,
  ) : BlueChatPacket

  data class FileChunkRequest(
    val transferId: String,
    val startChunkIndex: Int,
    val preferredChunkSizeBytes: Int = 16384,
  ) : BlueChatPacket

  data class FileChunk(
    val transferId: String,
    val chunkIndex: Int,
    val dataBase64: String,
  ) : BlueChatPacket

  data class FileComplete(val transferId: String, val sha256: String, val success: Boolean) :
    BlueChatPacket

  data class FileCancel(val transferId: String, val reason: String) : BlueChatPacket

  data class ClusterHeartbeat(
    val nodeId: String,
    val displayName: String,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val freeRamMb: Long,
    val freeStorageMb: Long,
    val capabilityScore: Int,
    val activePorts: List<Int>,
    val leaderNodeId: String,
    val leaderTerm: Long,
    val timestamp: Long,
  ) : BlueChatPacket

  data class LeaderTransfer(
    val fromNodeId: String,
    val toNodeId: String,
    val newTerm: Long,
    val timestamp: Long,
  ) : BlueChatPacket

  data class ServiceHttpRequest(
    val requestId: String,
    val port: Int,
    val method: String,
    val path: String,
    val body: String = "",
  ) : BlueChatPacket

  data class ServiceHttpResponse(
    val requestId: String,
    val statusCode: Int,
    val contentType: String,
    val bodyBase64: String,
  ) : BlueChatPacket

  data class RemoteCommandRequest(
    val requestId: String,
    val command: String,
  ) : BlueChatPacket

  data class RemoteCommandResponse(
    val requestId: String,
    val command: String,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
  ) : BlueChatPacket

  data class ClusterTaskRequest(
    val taskId: String,
    val runtime: String,
    val codeOrSql: String,
    val projectSlug: String = "",
  ) : BlueChatPacket

  data class ClusterTaskResult(
    val taskId: String,
    val workerNodeId: String,
    val success: Boolean,
    val stdout: String,
    val stderr: String,
    val durationMs: Long,
  ) : BlueChatPacket

  data class ProjectSyncOffer(
    val projectId: String,
    val name: String,
    val runtimeType: String,
    val entryFile: String,
    val version: Int,
    val zipBase64: String,
  ) : BlueChatPacket

  data class RemoteControlRequest(
    val requestId: String,
    val sessionId: String,
    val requestedCapabilities: List<String>,
    val desiredRole: String,
    val requesterName: String,
    val timestamp: Long,
  ) : BlueChatPacket

  data class RemoteControlResponse(
    val requestId: String,
    val sessionId: String,
    val accepted: Boolean,
    val grantedCapabilities: List<String>,
    val responderRole: String,
    val reason: String,
    val timestamp: Long,
  ) : BlueChatPacket

  data class RemoteControlRevoke(
    val sessionId: String,
    val revokedCapabilities: List<String>,
    val stopAll: Boolean,
    val reason: String,
    val timestamp: Long,
  ) : BlueChatPacket

  data class RemoteScreenFrame(
    val sessionId: String,
    val seq: Int,
    val width: Int,
    val height: Int,
    val quality: Int,
    val targetFps: Int,
    val codec: String,
    val jpegBase64: String,
    val timestamp: Long,
  ) : BlueChatPacket

  data class RemoteScreenAck(
    val sessionId: String,
    val seq: Int,
    val receivedAtMs: Long,
  ) : BlueChatPacket

  data class RemoteInputCommand(
    val commandId: String,
    val sessionId: String,
    val actionType: String,
    val xNorm: Float = 0.5f,
    val yNorm: Float = 0.5f,
    val endXNorm: Float = 0.5f,
    val endYNorm: Float = 0.5f,
    val payload: String = "",
    val timestamp: Long = System.currentTimeMillis(),
  ) : BlueChatPacket

  data class RemoteInputFeedback(
    val commandId: String,
    val sessionId: String,
    val executed: Boolean,
    val supported: Boolean,
    val message: String,
    val fallbackHint: String = "",
  ) : BlueChatPacket

  data class RemoteDeviceInfoRequest(
    val requestId: String,
    val sessionId: String,
  ) : BlueChatPacket

  data class RemoteDeviceInfoResponse(
    val requestId: String,
    val sessionId: String,
    val sharedFieldsJson: String,
  ) : BlueChatPacket

  data class RemoteCameraRequest(
    val requestId: String,
    val sessionId: String,
    val action: String,
    val lensFacing: String = "BACK",
  ) : BlueChatPacket

  data class RemoteCameraResponse(
    val requestId: String,
    val sessionId: String,
    val success: Boolean,
    val availableCameras: List<String>,
    val activeLens: String,
    val width: Int,
    val height: Int,
    val jpegBase64: String,
    val savedFileName: String,
    val errorMessage: String = "",
  ) : BlueChatPacket

  data class RemoteSafBrowseRequest(
    val requestId: String,
    val sessionId: String,
    val subPath: String = "",
  ) : BlueChatPacket

  data class RemoteSafBrowseResponse(
    val requestId: String,
    val sessionId: String,
    val authorizedRootName: String,
    val currentPath: String,
    val entriesJson: String,
    val errorMessage: String = "",
  ) : BlueChatPacket

  data class RemoteSafTransferControl(
    val transferId: String,
    val sessionId: String,
    val action: String,
    val filePathOrId: String = "",
    val nextChunkIndex: Int = 0,
    val duplicatePolicy: String = "RENAME",
  ) : BlueChatPacket

  data class BridgeTopologyAnnounce(
    val originNodeId: String,
    val displayName: String,
    val publicKeyBase64: String,
    val bridgeMode: String,
    val neighbors: List<String>,
    val authorizedRequesterIds: List<String> = emptyList(),
    val timestamp: Long,
    val seq: Long,
    val hopCount: Int = 0,
    val visitedNodeIds: List<String> = emptyList(),
    val signatureBase64: String = "",
  ) : BlueChatPacket

  data class BridgeJoinRequest(
    val requestId: String,
    val requesterNodeId: String,
    val requesterName: String,
    val requesterPublicKeyBase64: String = "",
    val targetBridgeNodeId: String,
    val timestamp: Long,
  ) : BlueChatPacket

  data class BridgeJoinResponse(
    val requestId: String,
    val bridgeNodeId: String,
    val bridgeName: String,
    val accepted: Boolean,
    val mode: String,
    val reason: String,
    val timestamp: Long,
  ) : BlueChatPacket

  data class BridgeRoutedEnvelope(
    val messageId: String,
    val senderNodeId: String,
    val senderName: String,
    val senderPublicKeyBase64: String,
    val recipientNodeId: String,
    val ephemeralPubKeyBase64: String,
    val ivBase64: String,
    val ciphertextBase64: String,
    val plannedRoute: List<String> = emptyList(),
    val visitedNodeIds: List<String> = emptyList(),
    val hopCount: Int = 0,
    val createdAt: Long,
    val expiresAt: Long,
    val isAck: Boolean = false,
    val ackForMessageId: String = "",
    val signatureBase64: String = "",
  ) : BlueChatPacket

  data class WalkieTalkieFrame(
    val channel: Int = 1,
    val senderName: String,
    val sampleRateHz: Int = 8000,
    val pcmBase64: String,
    val isEndBeep: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
    val frameId: String = UUID.randomUUID().toString(),
    val originNodeId: String = "",
    val hopCount: Int = 0,
    val ttl: Int = 5,
  ) : BlueChatPacket

  data class CallInvite(
    val callId: String,
    val callerName: String,
    val isVideo: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
  ) : BlueChatPacket

  data class CallAccept(val callId: String, val timestamp: Long = System.currentTimeMillis()) :
    BlueChatPacket

  data class CallReject(
    val callId: String,
    val reason: String = "Rechazada",
    val timestamp: Long = System.currentTimeMillis(),
  ) : BlueChatPacket

  data class CallHangup(val callId: String, val timestamp: Long = System.currentTimeMillis()) :
    BlueChatPacket

  data class CallAudioFrame(
    val callId: String,
    val pcmBase64: String,
    val sampleRateHz: Int = 8000,
  ) : BlueChatPacket

  data class CallVideoFrame(
    val callId: String,
    val width: Int,
    val height: Int,
    val jpegBase64: String,
    val timestamp: Long = System.currentTimeMillis(),
  ) : BlueChatPacket

  data class CoverageBeacon(
    val nodeId: String,
    val displayName: String,
    val hasLocation: Boolean,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val localRadiusMeters: Int,
    val bridgeNodesCount: Int,
    val maxHopCount: Int,
    val coverageAreaKm2: Double,
    val supportsLongRangePhy: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
  ) : BlueChatPacket
}

object BlueChatProtocol {
  private const val MAX_FRAME_BYTES = 256 * 1024
  private const val KEY_TYPE = "type"
  private const val TYPE_HELLO = "HELLO"
  private const val TYPE_MSG = "MSG"
  private const val TYPE_ACK = "ACK"
  private const val TYPE_PING = "PING"
  private const val TYPE_PONG = "PONG"
  private const val TYPE_PIN = "PIN"
  private const val TYPE_BYE = "BYE"
  private const val TYPE_ENC = "ENC"
  private const val TYPE_MESH_INV = "MESH_INV"
  private const val TYPE_MESH_DATA = "MESH_DATA"
  private const val TYPE_FILE_OFFER = "FILE_OFFER"
  private const val TYPE_FILE_REQ = "FILE_REQ"
  private const val TYPE_FILE_CHUNK = "FILE_CHUNK"
  private const val TYPE_FILE_DONE = "FILE_DONE"
  private const val TYPE_FILE_CANCEL = "FILE_CANCEL"
  private const val TYPE_CLUSTER_HB = "CLUSTER_HB"
  private const val TYPE_LEADER_XFER = "LEADER_XFER"
  private const val TYPE_SRV_HTTP_REQ = "SRV_HTTP_REQ"
  private const val TYPE_SRV_HTTP_RES = "SRV_HTTP_RES"
  private const val TYPE_REMOTE_CMD_REQ = "REMOTE_CMD_REQ"
  private const val TYPE_REMOTE_CMD_RES = "REMOTE_CMD_RES"
  private const val TYPE_CLUSTER_TASK_REQ = "CLUSTER_TASK_REQ"
  private const val TYPE_CLUSTER_TASK_RES = "CLUSTER_TASK_RES"
  private const val TYPE_PROJECT_SYNC = "PROJECT_SYNC"
  private const val TYPE_RC_REQ = "RC_REQ"
  private const val TYPE_RC_RES = "RC_RES"
  private const val TYPE_RC_REVOKE = "RC_REVOKE"
  private const val TYPE_RC_SCREEN = "RC_SCREEN"
  private const val TYPE_RC_SCREEN_ACK = "RC_SCREEN_ACK"
  private const val TYPE_RC_INPUT = "RC_INPUT"
  private const val TYPE_RC_INPUT_FB = "RC_INPUT_FB"
  private const val TYPE_RC_INFO_REQ = "RC_INFO_REQ"
  private const val TYPE_RC_INFO_RES = "RC_INFO_RES"
  private const val TYPE_RC_CAM_REQ = "RC_CAM_REQ"
  private const val TYPE_RC_CAM_RES = "RC_CAM_RES"
  private const val TYPE_RC_SAF_REQ = "RC_SAF_REQ"
  private const val TYPE_RC_SAF_RES = "RC_SAF_RES"
  private const val TYPE_RC_SAF_XFER = "RC_SAF_XFER"
  private const val TYPE_BR_TOPO = "BR_TOPO"
  private const val TYPE_BR_JOIN_REQ = "BR_JOIN_REQ"
  private const val TYPE_BR_JOIN_RES = "BR_JOIN_RES"
  private const val TYPE_BR_ENV = "BR_ENV"
  private const val TYPE_WT_FRAME = "WT_FRAME"
  private const val TYPE_CALL_INVITE = "CALL_INVITE"
  private const val TYPE_CALL_ACCEPT = "CALL_ACCEPT"
  private const val TYPE_CALL_REJECT = "CALL_REJECT"
  private const val TYPE_CALL_HANGUP = "CALL_HANGUP"
  private const val TYPE_CALL_AUDIO = "CALL_AUDIO"
  private const val TYPE_CALL_VIDEO = "CALL_VIDEO"
  private const val TYPE_COV_BEACON = "COV_BEACON"

  fun encodePacket(packet: BlueChatPacket): ByteArray {
    val json =
      JSONObject().apply {
        when (packet) {
          is BlueChatPacket.Hello -> {
            put(KEY_TYPE, TYPE_HELLO)
            put("userName", packet.userName)
            if (packet.senderId.isNotBlank()) put("senderId", packet.senderId)
            if (packet.nodeId.isNotBlank()) put("nodeId", packet.nodeId)
            if (packet.identityPublicKey.isNotBlank()) {
              put("identityPublicKey", packet.identityPublicKey)
            }
            if (packet.ecdhPublicKey.isNotBlank()) put("ecdhPublicKey", packet.ecdhPublicKey)
            if (packet.signature.isNotBlank()) put("signature", packet.signature)
          }
          is BlueChatPacket.ChatMessage -> {
            put(KEY_TYPE, TYPE_MSG)
            put("id", packet.id)
            put("senderName", packet.senderName)
            put("text", packet.text)
            put("timestamp", packet.timestamp)
            put("armAutoReconnect", packet.armAutoReconnect)
            if (!packet.replyToMessageId.isNullOrBlank()) {
              put("replyToId", packet.replyToMessageId)
            }
            if (!packet.replyPreviewText.isNullOrBlank()) {
              put("replyPreview", packet.replyPreviewText)
            }
            if (packet.audioDurationMs > 0L) {
              put("audioDurationMs", packet.audioDurationMs)
            }
          }
          is BlueChatPacket.Ack -> {
            put(KEY_TYPE, TYPE_ACK)
            put("messageId", packet.messageId)
            put("timestamp", packet.timestamp)
          }
          is BlueChatPacket.Ping -> {
            put(KEY_TYPE, TYPE_PING)
            put("sentAtMs", packet.sentAtMs)
          }
          is BlueChatPacket.Pong -> {
            put(KEY_TYPE, TYPE_PONG)
            put("pingSentAtMs", packet.pingSentAtMs)
            put("respondedAtMs", packet.respondedAtMs)
          }
          is BlueChatPacket.PinToggle -> {
            put(KEY_TYPE, TYPE_PIN)
            put("messageId", packet.messageId)
            put("isPinned", packet.isPinned)
            put("timestamp", packet.timestamp)
          }
          is BlueChatPacket.DisconnectNotice -> {
            put(KEY_TYPE, TYPE_BYE)
            put("reason", packet.reason)
          }
          is BlueChatPacket.EncryptedEnvelope -> {
            put(KEY_TYPE, TYPE_ENC)
            put("iv", packet.ivBase64)
            put("ct", packet.ciphertextBase64)
            if (packet.compressed) put("gz", true)
          }
          is BlueChatPacket.MeshInventory -> {
            put(KEY_TYPE, TYPE_MESH_INV)
            put("senderNodeId", packet.senderNodeId)
            put("packetIds", JSONArray(packet.packetIds))
            if (packet.sinceTimestamp > 0L) put("sinceTimestamp", packet.sinceTimestamp)
          }
          is BlueChatPacket.MeshSyncData -> {
            put(KEY_TYPE, TYPE_MESH_DATA)
            val arr = JSONArray()
            packet.packets.forEach { wp ->
              arr.put(
                JSONObject().apply {
                  put("packetId", wp.packetId)
                  put("packetType", wp.packetType)
                  put("originNodeId", wp.originNodeId)
                  put("originName", wp.originName)
                  if (!wp.targetNodeId.isNullOrBlank()) put("targetNodeId", wp.targetNodeId)
                  put("hopCount", wp.hopCount)
                  put("maxHops", wp.maxHops)
                  put("createdAt", wp.createdAt)
                  put("expiresAt", wp.expiresAt)
                  put("payloadJson", wp.payloadJson)
                  put("signatureBase64", wp.signatureBase64)
                  put("sha256", wp.sha256)
                }
              )
            }
            put("packets", arr)
          }
          is BlueChatPacket.FileOffer -> {
            put(KEY_TYPE, TYPE_FILE_OFFER)
            put("transferId", packet.transferId)
            put("fileName", packet.fileName)
            put("mimeType", packet.mimeType)
            put("totalBytes", packet.totalBytes)
            put("totalChunks", packet.totalChunks)
            put("sha256", packet.sha256)
            put("senderName", packet.senderName)
            put("timestamp", packet.timestamp)
            put("chunkSizeBytes", packet.chunkSizeBytes)
            if (packet.audioDurationMs > 0L) put("audioDurationMs", packet.audioDurationMs)
          }
          is BlueChatPacket.FileChunkRequest -> {
            put(KEY_TYPE, TYPE_FILE_REQ)
            put("transferId", packet.transferId)
            put("startChunkIndex", packet.startChunkIndex)
            put("preferredChunkSizeBytes", packet.preferredChunkSizeBytes)
          }
          is BlueChatPacket.FileChunk -> {
            put(KEY_TYPE, TYPE_FILE_CHUNK)
            put("transferId", packet.transferId)
            put("chunkIndex", packet.chunkIndex)
            put("dataBase64", packet.dataBase64)
          }
          is BlueChatPacket.FileComplete -> {
            put(KEY_TYPE, TYPE_FILE_DONE)
            put("transferId", packet.transferId)
            put("sha256", packet.sha256)
            put("success", packet.success)
          }
          is BlueChatPacket.FileCancel -> {
            put(KEY_TYPE, TYPE_FILE_CANCEL)
            put("transferId", packet.transferId)
            put("reason", packet.reason)
          }
          is BlueChatPacket.ClusterHeartbeat -> {
            put(KEY_TYPE, TYPE_CLUSTER_HB)
            put("nodeId", packet.nodeId)
            put("displayName", packet.displayName)
            put("batteryPercent", packet.batteryPercent)
            put("isCharging", packet.isCharging)
            put("freeRamMb", packet.freeRamMb)
            put("freeStorageMb", packet.freeStorageMb)
            put("capabilityScore", packet.capabilityScore)
            put("activePorts", JSONArray(packet.activePorts))
            put("leaderNodeId", packet.leaderNodeId)
            put("leaderTerm", packet.leaderTerm)
            put("timestamp", packet.timestamp)
          }
          is BlueChatPacket.LeaderTransfer -> {
            put(KEY_TYPE, TYPE_LEADER_XFER)
            put("fromNodeId", packet.fromNodeId)
            put("toNodeId", packet.toNodeId)
            put("newTerm", packet.newTerm)
            put("timestamp", packet.timestamp)
          }
          is BlueChatPacket.ServiceHttpRequest -> {
            put(KEY_TYPE, TYPE_SRV_HTTP_REQ)
            put("requestId", packet.requestId)
            put("port", packet.port)
            put("method", packet.method)
            put("path", packet.path)
            if (packet.body.isNotEmpty()) put("body", packet.body)
          }
          is BlueChatPacket.ServiceHttpResponse -> {
            put(KEY_TYPE, TYPE_SRV_HTTP_RES)
            put("requestId", packet.requestId)
            put("statusCode", packet.statusCode)
            put("contentType", packet.contentType)
            put("bodyBase64", packet.bodyBase64)
          }
          is BlueChatPacket.RemoteCommandRequest -> {
            put(KEY_TYPE, TYPE_REMOTE_CMD_REQ)
            put("requestId", packet.requestId)
            put("command", packet.command)
          }
          is BlueChatPacket.RemoteCommandResponse -> {
            put(KEY_TYPE, TYPE_REMOTE_CMD_RES)
            put("requestId", packet.requestId)
            put("command", packet.command)
            put("exitCode", packet.exitCode)
            put("stdout", packet.stdout)
            if (packet.stderr.isNotEmpty()) put("stderr", packet.stderr)
          }
          is BlueChatPacket.ClusterTaskRequest -> {
            put(KEY_TYPE, TYPE_CLUSTER_TASK_REQ)
            put("taskId", packet.taskId)
            put("runtime", packet.runtime)
            put("codeOrSql", packet.codeOrSql)
            if (packet.projectSlug.isNotEmpty()) put("projectSlug", packet.projectSlug)
          }
          is BlueChatPacket.ClusterTaskResult -> {
            put(KEY_TYPE, TYPE_CLUSTER_TASK_RES)
            put("taskId", packet.taskId)
            put("workerNodeId", packet.workerNodeId)
            put("success", packet.success)
            put("stdout", packet.stdout)
            if (packet.stderr.isNotEmpty()) put("stderr", packet.stderr)
            put("durationMs", packet.durationMs)
          }
          is BlueChatPacket.ProjectSyncOffer -> {
            put(KEY_TYPE, TYPE_PROJECT_SYNC)
            put("projectId", packet.projectId)
            put("name", packet.name)
            put("runtimeType", packet.runtimeType)
            put("entryFile", packet.entryFile)
            put("version", packet.version)
            put("zipBase64", packet.zipBase64)
          }
          is BlueChatPacket.RemoteControlRequest -> {
            put(KEY_TYPE, TYPE_RC_REQ)
            put("requestId", packet.requestId)
            put("sessionId", packet.sessionId)
            put("caps", JSONArray(packet.requestedCapabilities))
            put("desiredRole", packet.desiredRole)
            put("requesterName", packet.requesterName)
            put("timestamp", packet.timestamp)
          }
          is BlueChatPacket.RemoteControlResponse -> {
            put(KEY_TYPE, TYPE_RC_RES)
            put("requestId", packet.requestId)
            put("sessionId", packet.sessionId)
            put("accepted", packet.accepted)
            put("caps", JSONArray(packet.grantedCapabilities))
            put("responderRole", packet.responderRole)
            put("reason", packet.reason)
            put("timestamp", packet.timestamp)
          }
          is BlueChatPacket.RemoteControlRevoke -> {
            put(KEY_TYPE, TYPE_RC_REVOKE)
            put("sessionId", packet.sessionId)
            put("caps", JSONArray(packet.revokedCapabilities))
            put("stopAll", packet.stopAll)
            put("reason", packet.reason)
            put("timestamp", packet.timestamp)
          }
          is BlueChatPacket.RemoteScreenFrame -> {
            put(KEY_TYPE, TYPE_RC_SCREEN)
            put("sessionId", packet.sessionId)
            put("seq", packet.seq)
            put("w", packet.width)
            put("h", packet.height)
            put("q", packet.quality)
            put("fps", packet.targetFps)
            put("codec", packet.codec)
            put("jpg", packet.jpegBase64)
            put("timestamp", packet.timestamp)
          }
          is BlueChatPacket.RemoteScreenAck -> {
            put(KEY_TYPE, TYPE_RC_SCREEN_ACK)
            put("sessionId", packet.sessionId)
            put("seq", packet.seq)
            put("receivedAtMs", packet.receivedAtMs)
          }
          is BlueChatPacket.RemoteInputCommand -> {
            put(KEY_TYPE, TYPE_RC_INPUT)
            put("commandId", packet.commandId)
            put("sessionId", packet.sessionId)
            put("actionType", packet.actionType)
            put("x", packet.xNorm.toDouble())
            put("y", packet.yNorm.toDouble())
            put("ex", packet.endXNorm.toDouble())
            put("ey", packet.endYNorm.toDouble())
            put("payload", packet.payload)
            put("timestamp", packet.timestamp)
          }
          is BlueChatPacket.RemoteInputFeedback -> {
            put(KEY_TYPE, TYPE_RC_INPUT_FB)
            put("commandId", packet.commandId)
            put("sessionId", packet.sessionId)
            put("executed", packet.executed)
            put("supported", packet.supported)
            put("message", packet.message)
            put("fallbackHint", packet.fallbackHint)
          }
          is BlueChatPacket.RemoteDeviceInfoRequest -> {
            put(KEY_TYPE, TYPE_RC_INFO_REQ)
            put("requestId", packet.requestId)
            put("sessionId", packet.sessionId)
          }
          is BlueChatPacket.RemoteDeviceInfoResponse -> {
            put(KEY_TYPE, TYPE_RC_INFO_RES)
            put("requestId", packet.requestId)
            put("sessionId", packet.sessionId)
            put("sharedFieldsJson", packet.sharedFieldsJson)
          }
          is BlueChatPacket.RemoteCameraRequest -> {
            put(KEY_TYPE, TYPE_RC_CAM_REQ)
            put("requestId", packet.requestId)
            put("sessionId", packet.sessionId)
            put("action", packet.action)
            put("lens", packet.lensFacing)
          }
          is BlueChatPacket.RemoteCameraResponse -> {
            put(KEY_TYPE, TYPE_RC_CAM_RES)
            put("requestId", packet.requestId)
            put("sessionId", packet.sessionId)
            put("success", packet.success)
            put("cams", JSONArray(packet.availableCameras))
            put("lens", packet.activeLens)
            put("w", packet.width)
            put("h", packet.height)
            put("jpg", packet.jpegBase64)
            put("saved", packet.savedFileName)
            put("err", packet.errorMessage)
          }
          is BlueChatPacket.RemoteSafBrowseRequest -> {
            put(KEY_TYPE, TYPE_RC_SAF_REQ)
            put("requestId", packet.requestId)
            put("sessionId", packet.sessionId)
            put("subPath", packet.subPath)
          }
          is BlueChatPacket.RemoteSafBrowseResponse -> {
            put(KEY_TYPE, TYPE_RC_SAF_RES)
            put("requestId", packet.requestId)
            put("sessionId", packet.sessionId)
            put("root", packet.authorizedRootName)
            put("path", packet.currentPath)
            put("entries", packet.entriesJson)
            put("err", packet.errorMessage)
          }
          is BlueChatPacket.RemoteSafTransferControl -> {
            put(KEY_TYPE, TYPE_RC_SAF_XFER)
            put("transferId", packet.transferId)
            put("sessionId", packet.sessionId)
            put("action", packet.action)
            put("file", packet.filePathOrId)
            put("next", packet.nextChunkIndex)
            put("dup", packet.duplicatePolicy)
          }
          is BlueChatPacket.BridgeTopologyAnnounce -> {
            put(KEY_TYPE, TYPE_BR_TOPO)
            put("originNodeId", packet.originNodeId)
            put("displayName", packet.displayName)
            put("pubKey", packet.publicKeyBase64)
            put("mode", packet.bridgeMode)
            put("neighbors", JSONArray(packet.neighbors))
            put("authIds", JSONArray(packet.authorizedRequesterIds))
            put("ts", packet.timestamp)
            put("seq", packet.seq)
            put("hops", packet.hopCount)
            put("visited", JSONArray(packet.visitedNodeIds))
            if (packet.signatureBase64.isNotBlank()) put("sig", packet.signatureBase64)
          }
          is BlueChatPacket.BridgeJoinRequest -> {
            put(KEY_TYPE, TYPE_BR_JOIN_REQ)
            put("requestId", packet.requestId)
            put("reqNodeId", packet.requesterNodeId)
            put("reqName", packet.requesterName)
            if (packet.requesterPublicKeyBase64.isNotBlank()) put("reqPub", packet.requesterPublicKeyBase64)
            put("targetNodeId", packet.targetBridgeNodeId)
            put("ts", packet.timestamp)
          }
          is BlueChatPacket.BridgeJoinResponse -> {
            put(KEY_TYPE, TYPE_BR_JOIN_RES)
            put("requestId", packet.requestId)
            put("bridgeNodeId", packet.bridgeNodeId)
            put("bridgeName", packet.bridgeName)
            put("accepted", packet.accepted)
            put("mode", packet.mode)
            put("reason", packet.reason)
            put("ts", packet.timestamp)
          }
          is BlueChatPacket.BridgeRoutedEnvelope -> {
            put(KEY_TYPE, TYPE_BR_ENV)
            put("msgId", packet.messageId)
            put("senderId", packet.senderNodeId)
            put("senderName", packet.senderName)
            put("senderPub", packet.senderPublicKeyBase64)
            put("recipientId", packet.recipientNodeId)
            put("ephPub", packet.ephemeralPubKeyBase64)
            put("iv", packet.ivBase64)
            put("ct", packet.ciphertextBase64)
            put("route", JSONArray(packet.plannedRoute))
            put("visited", JSONArray(packet.visitedNodeIds))
            put("hops", packet.hopCount)
            put("createdAt", packet.createdAt)
            put("expiresAt", packet.expiresAt)
            if (packet.isAck) put("isAck", true)
            if (packet.ackForMessageId.isNotBlank()) put("ackFor", packet.ackForMessageId)
            if (packet.signatureBase64.isNotBlank()) put("sig", packet.signatureBase64)
          }
          is BlueChatPacket.WalkieTalkieFrame -> {
            put(KEY_TYPE, TYPE_WT_FRAME)
            put("ch", packet.channel)
            put("sender", packet.senderName)
            put("sr", packet.sampleRateHz)
            put("pcm", packet.pcmBase64)
            if (packet.isEndBeep) put("end", true)
            put("ts", packet.timestamp)
            put("fid", packet.frameId)
            if (packet.originNodeId.isNotBlank()) put("orig", packet.originNodeId)
            if (packet.hopCount > 0) put("hops", packet.hopCount)
            put("ttl", packet.ttl)
          }
          is BlueChatPacket.CallInvite -> {
            put(KEY_TYPE, TYPE_CALL_INVITE)
            put("callId", packet.callId)
            put("caller", packet.callerName)
            put("video", packet.isVideo)
            put("ts", packet.timestamp)
          }
          is BlueChatPacket.CallAccept -> {
            put(KEY_TYPE, TYPE_CALL_ACCEPT)
            put("callId", packet.callId)
            put("ts", packet.timestamp)
          }
          is BlueChatPacket.CallReject -> {
            put(KEY_TYPE, TYPE_CALL_REJECT)
            put("callId", packet.callId)
            put("reason", packet.reason)
            put("ts", packet.timestamp)
          }
          is BlueChatPacket.CallHangup -> {
            put(KEY_TYPE, TYPE_CALL_HANGUP)
            put("callId", packet.callId)
            put("ts", packet.timestamp)
          }
          is BlueChatPacket.CallAudioFrame -> {
            put(KEY_TYPE, TYPE_CALL_AUDIO)
            put("callId", packet.callId)
            put("pcm", packet.pcmBase64)
            put("sr", packet.sampleRateHz)
          }
          is BlueChatPacket.CallVideoFrame -> {
            put(KEY_TYPE, TYPE_CALL_VIDEO)
            put("callId", packet.callId)
            put("w", packet.width)
            put("h", packet.height)
            put("jpg", packet.jpegBase64)
            put("ts", packet.timestamp)
          }
          is BlueChatPacket.CoverageBeacon -> {
            put(KEY_TYPE, TYPE_COV_BEACON)
            put("nodeId", packet.nodeId)
            put("name", packet.displayName)
            put("hasLoc", packet.hasLocation)
            put("lat", packet.latitude)
            put("lon", packet.longitude)
            put("acc", packet.accuracyMeters.toDouble())
            put("radiusM", packet.localRadiusMeters)
            put("bridges", packet.bridgeNodesCount)
            put("hops", packet.maxHopCount)
            put("km2", packet.coverageAreaKm2)
            put("lrPhy", packet.supportsLongRangePhy)
            put("ts", packet.timestamp)
          }
        }
      }
    return json.toString().toByteArray(StandardCharsets.UTF_8)
  }

  fun decodePacket(bytes: ByteArray): BlueChatPacket {
    val raw = String(bytes, StandardCharsets.UTF_8)
    val json = JSONObject(raw)
    return when (val type = json.optString(KEY_TYPE)) {
      TYPE_HELLO ->
        BlueChatPacket.Hello(
          userName = json.optString("userName", ""),
          senderId = json.optString("senderId", ""),
          nodeId = json.optString("nodeId", ""),
          identityPublicKey = json.optString("identityPublicKey", ""),
          ecdhPublicKey = json.optString("ecdhPublicKey", ""),
          signature = json.optString("signature", ""),
        )
      TYPE_MSG ->
        BlueChatPacket.ChatMessage(
          id = json.optString("id"),
          senderName = json.optString("senderName"),
          text = json.optString("text"),
          timestamp = json.optLong("timestamp", System.currentTimeMillis()),
          armAutoReconnect = json.optBoolean("armAutoReconnect", true),
          replyToMessageId = json.optString("replyToId", "").ifBlank { null },
          replyPreviewText = json.optString("replyPreview", "").ifBlank { null },
          audioDurationMs = json.optLong("audioDurationMs", 0L),
        )
      TYPE_ACK ->
        BlueChatPacket.Ack(
          messageId = json.optString("messageId"),
          timestamp = json.optLong("timestamp", System.currentTimeMillis()),
        )
      TYPE_PING ->
        BlueChatPacket.Ping(sentAtMs = json.optLong("sentAtMs", System.currentTimeMillis()))
      TYPE_PONG ->
        BlueChatPacket.Pong(
          pingSentAtMs = json.optLong("pingSentAtMs", 0L),
          respondedAtMs = json.optLong("respondedAtMs", System.currentTimeMillis()),
        )
      TYPE_PIN ->
        BlueChatPacket.PinToggle(
          messageId = json.optString("messageId"),
          isPinned = json.optBoolean("isPinned", false),
          timestamp = json.optLong("timestamp", System.currentTimeMillis()),
        )
      TYPE_BYE -> BlueChatPacket.DisconnectNotice(reason = json.optString("reason", ""))
      TYPE_ENC ->
        BlueChatPacket.EncryptedEnvelope(
          ivBase64 = json.optString("iv"),
          ciphertextBase64 = json.optString("ct"),
          compressed = json.optBoolean("gz", false),
        )
      TYPE_MESH_INV -> {
        val arr = json.optJSONArray("packetIds") ?: JSONArray()
        val ids = buildList(arr.length()) {
          for (i in 0 until arr.length()) {
            val item = arr.optString(i)
            if (item.isNotBlank()) add(item)
          }
        }
        BlueChatPacket.MeshInventory(
          senderNodeId = json.optString("senderNodeId", ""),
          packetIds = ids,
          sinceTimestamp = json.optLong("sinceTimestamp", 0L),
        )
      }
      TYPE_MESH_DATA -> {
        val arr = json.optJSONArray("packets") ?: JSONArray()
        val list = buildList(arr.length()) {
          for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val target = obj.optString("targetNodeId", "").ifBlank { null }
            add(
              MeshWirePacket(
                packetId = obj.optString("packetId"),
                packetType = obj.optString("packetType"),
                originNodeId = obj.optString("originNodeId"),
                originName = obj.optString("originName"),
                targetNodeId = target,
                hopCount = obj.optInt("hopCount", 0),
                maxHops = obj.optInt("maxHops", 4),
                createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                expiresAt = obj.optLong("expiresAt", System.currentTimeMillis()),
                payloadJson = obj.optString("payloadJson"),
                signatureBase64 = obj.optString("signatureBase64", ""),
                sha256 = obj.optString("sha256", ""),
              )
            )
          }
        }
        BlueChatPacket.MeshSyncData(packets = list)
      }
      TYPE_FILE_OFFER ->
        BlueChatPacket.FileOffer(
          transferId = json.optString("transferId"),
          fileName = json.optString("fileName"),
          mimeType = json.optString("mimeType", "application/octet-stream"),
          totalBytes = json.optLong("totalBytes", 0L),
          totalChunks = json.optInt("totalChunks", 0),
          sha256 = json.optString("sha256", ""),
          senderName = json.optString("senderName", ""),
          timestamp = json.optLong("timestamp", System.currentTimeMillis()),
          chunkSizeBytes = json.optInt("chunkSizeBytes", 16384),
          audioDurationMs = json.optLong("audioDurationMs", 0L),
        )
      TYPE_FILE_REQ ->
        BlueChatPacket.FileChunkRequest(
          transferId = json.optString("transferId"),
          startChunkIndex = json.optInt("startChunkIndex", 0),
          preferredChunkSizeBytes = json.optInt("preferredChunkSizeBytes", 16384),
        )
      TYPE_FILE_CHUNK ->
        BlueChatPacket.FileChunk(
          transferId = json.optString("transferId"),
          chunkIndex = json.optInt("chunkIndex", 0),
          dataBase64 = json.optString("dataBase64", ""),
        )
      TYPE_FILE_DONE ->
        BlueChatPacket.FileComplete(
          transferId = json.optString("transferId"),
          sha256 = json.optString("sha256", ""),
          success = json.optBoolean("success", false),
        )
      TYPE_FILE_CANCEL ->
        BlueChatPacket.FileCancel(
          transferId = json.optString("transferId"),
          reason = json.optString("reason", ""),
        )
      TYPE_CLUSTER_HB -> {
        val arr = json.optJSONArray("activePorts") ?: JSONArray()
        val ports = buildList(arr.length()) { for (i in 0 until arr.length()) add(arr.optInt(i)) }
        BlueChatPacket.ClusterHeartbeat(
          nodeId = json.optString("nodeId"),
          displayName = json.optString("displayName"),
          batteryPercent = json.optInt("batteryPercent", 80),
          isCharging = json.optBoolean("isCharging", false),
          freeRamMb = json.optLong("freeRamMb", 512L),
          freeStorageMb = json.optLong("freeStorageMb", 512L),
          capabilityScore = json.optInt("capabilityScore", 50),
          activePorts = ports,
          leaderNodeId = json.optString("leaderNodeId", ""),
          leaderTerm = json.optLong("leaderTerm", 1L),
          timestamp = json.optLong("timestamp", System.currentTimeMillis()),
        )
      }
      TYPE_LEADER_XFER ->
        BlueChatPacket.LeaderTransfer(
          fromNodeId = json.optString("fromNodeId"),
          toNodeId = json.optString("toNodeId"),
          newTerm = json.optLong("newTerm", 1L),
          timestamp = json.optLong("timestamp", System.currentTimeMillis()),
        )
      TYPE_SRV_HTTP_REQ ->
        BlueChatPacket.ServiceHttpRequest(
          requestId = json.optString("requestId"),
          port = json.optInt("port", 8080),
          method = json.optString("method", "GET"),
          path = json.optString("path", "/"),
          body = json.optString("body", ""),
        )
      TYPE_SRV_HTTP_RES ->
        BlueChatPacket.ServiceHttpResponse(
          requestId = json.optString("requestId"),
          statusCode = json.optInt("statusCode", 200),
          contentType = json.optString("contentType", "text/plain"),
          bodyBase64 = json.optString("bodyBase64", ""),
        )
      TYPE_REMOTE_CMD_REQ ->
        BlueChatPacket.RemoteCommandRequest(
          requestId = json.optString("requestId"),
          command = json.optString("command", ""),
        )
      TYPE_REMOTE_CMD_RES ->
        BlueChatPacket.RemoteCommandResponse(
          requestId = json.optString("requestId"),
          command = json.optString("command", ""),
          exitCode = json.optInt("exitCode", 0),
          stdout = json.optString("stdout", ""),
          stderr = json.optString("stderr", ""),
        )
      TYPE_CLUSTER_TASK_REQ ->
        BlueChatPacket.ClusterTaskRequest(
          taskId = json.optString("taskId"),
          runtime = json.optString("runtime", "PYTHON"),
          codeOrSql = json.optString("codeOrSql", ""),
          projectSlug = json.optString("projectSlug", ""),
        )
      TYPE_CLUSTER_TASK_RES ->
        BlueChatPacket.ClusterTaskResult(
          taskId = json.optString("taskId"),
          workerNodeId = json.optString("workerNodeId", ""),
          success = json.optBoolean("success", false),
          stdout = json.optString("stdout", ""),
          stderr = json.optString("stderr", ""),
          durationMs = json.optLong("durationMs", 0L),
        )
      TYPE_PROJECT_SYNC ->
        BlueChatPacket.ProjectSyncOffer(
          projectId = json.optString("projectId"),
          name = json.optString("name"),
          runtimeType = json.optString("runtimeType", "WEB"),
          entryFile = json.optString("entryFile", "index.html"),
          version = json.optInt("version", 1),
          zipBase64 = json.optString("zipBase64", ""),
        )
      TYPE_RC_REQ -> {
        val arr = json.optJSONArray("caps") ?: JSONArray()
        val caps = buildList(arr.length()) { for (i in 0 until arr.length()) add(arr.optString(i)) }
        BlueChatPacket.RemoteControlRequest(
          requestId = json.optString("requestId"),
          sessionId = json.optString("sessionId"),
          requestedCapabilities = caps.filter { it.isNotBlank() },
          desiredRole = json.optString("desiredRole", "CONTROLLER"),
          requesterName = json.optString("requesterName", ""),
          timestamp = json.optLong("timestamp", System.currentTimeMillis()),
        )
      }
      TYPE_RC_RES -> {
        val arr = json.optJSONArray("caps") ?: JSONArray()
        val caps = buildList(arr.length()) { for (i in 0 until arr.length()) add(arr.optString(i)) }
        BlueChatPacket.RemoteControlResponse(
          requestId = json.optString("requestId"),
          sessionId = json.optString("sessionId"),
          accepted = json.optBoolean("accepted", false),
          grantedCapabilities = caps.filter { it.isNotBlank() },
          responderRole = json.optString("responderRole", "CONTROLLED"),
          reason = json.optString("reason", ""),
          timestamp = json.optLong("timestamp", System.currentTimeMillis()),
        )
      }
      TYPE_RC_REVOKE -> {
        val arr = json.optJSONArray("caps") ?: JSONArray()
        val caps = buildList(arr.length()) { for (i in 0 until arr.length()) add(arr.optString(i)) }
        BlueChatPacket.RemoteControlRevoke(
          sessionId = json.optString("sessionId"),
          revokedCapabilities = caps.filter { it.isNotBlank() },
          stopAll = json.optBoolean("stopAll", false),
          reason = json.optString("reason", ""),
          timestamp = json.optLong("timestamp", System.currentTimeMillis()),
        )
      }
      TYPE_RC_SCREEN ->
        BlueChatPacket.RemoteScreenFrame(
          sessionId = json.optString("sessionId"),
          seq = json.optInt("seq", 0),
          width = json.optInt("w", 320),
          height = json.optInt("h", 568),
          quality = json.optInt("q", 45),
          targetFps = json.optInt("fps", 4),
          codec = json.optString("codec", "JPEG_ADAPTIVE"),
          jpegBase64 = json.optString("jpg", ""),
          timestamp = json.optLong("timestamp", System.currentTimeMillis()),
        )
      TYPE_RC_SCREEN_ACK ->
        BlueChatPacket.RemoteScreenAck(
          sessionId = json.optString("sessionId"),
          seq = json.optInt("seq", 0),
          receivedAtMs = json.optLong("receivedAtMs", System.currentTimeMillis()),
        )
      TYPE_RC_INPUT ->
        BlueChatPacket.RemoteInputCommand(
          commandId = json.optString("commandId"),
          sessionId = json.optString("sessionId"),
          actionType = json.optString("actionType", "TAP"),
          xNorm = json.optDouble("x", 0.5).toFloat(),
          yNorm = json.optDouble("y", 0.5).toFloat(),
          endXNorm = json.optDouble("ex", 0.5).toFloat(),
          endYNorm = json.optDouble("ey", 0.5).toFloat(),
          payload = json.optString("payload", ""),
          timestamp = json.optLong("timestamp", System.currentTimeMillis()),
        )
      TYPE_RC_INPUT_FB ->
        BlueChatPacket.RemoteInputFeedback(
          commandId = json.optString("commandId"),
          sessionId = json.optString("sessionId"),
          executed = json.optBoolean("executed", false),
          supported = json.optBoolean("supported", true),
          message = json.optString("message", ""),
          fallbackHint = json.optString("fallbackHint", ""),
        )
      TYPE_RC_INFO_REQ ->
        BlueChatPacket.RemoteDeviceInfoRequest(
          requestId = json.optString("requestId"),
          sessionId = json.optString("sessionId"),
        )
      TYPE_RC_INFO_RES ->
        BlueChatPacket.RemoteDeviceInfoResponse(
          requestId = json.optString("requestId"),
          sessionId = json.optString("sessionId"),
          sharedFieldsJson = json.optString("sharedFieldsJson", "{}"),
        )
      TYPE_RC_CAM_REQ ->
        BlueChatPacket.RemoteCameraRequest(
          requestId = json.optString("requestId"),
          sessionId = json.optString("sessionId"),
          action = json.optString("action", "LIST"),
          lensFacing = json.optString("lens", "BACK"),
        )
      TYPE_RC_CAM_RES -> {
        val arr = json.optJSONArray("cams") ?: JSONArray()
        val cams = buildList(arr.length()) { for (i in 0 until arr.length()) add(arr.optString(i)) }
        BlueChatPacket.RemoteCameraResponse(
          requestId = json.optString("requestId"),
          sessionId = json.optString("sessionId"),
          success = json.optBoolean("success", false),
          availableCameras = cams,
          activeLens = json.optString("lens", "BACK"),
          width = json.optInt("w", 0),
          height = json.optInt("h", 0),
          jpegBase64 = json.optString("jpg", ""),
          savedFileName = json.optString("saved", ""),
          errorMessage = json.optString("err", ""),
        )
      }
      TYPE_RC_SAF_REQ ->
        BlueChatPacket.RemoteSafBrowseRequest(
          requestId = json.optString("requestId"),
          sessionId = json.optString("sessionId"),
          subPath = json.optString("subPath", ""),
        )
      TYPE_RC_SAF_RES ->
        BlueChatPacket.RemoteSafBrowseResponse(
          requestId = json.optString("requestId"),
          sessionId = json.optString("sessionId"),
          authorizedRootName = json.optString("root", ""),
          currentPath = json.optString("path", ""),
          entriesJson = json.optString("entries", "[]"),
          errorMessage = json.optString("err", ""),
        )
      TYPE_RC_SAF_XFER ->
        BlueChatPacket.RemoteSafTransferControl(
          transferId = json.optString("transferId"),
          sessionId = json.optString("sessionId"),
          action = json.optString("action", "PAUSE"),
          filePathOrId = json.optString("file", ""),
          nextChunkIndex = json.optInt("next", 0),
          duplicatePolicy = json.optString("dup", "RENAME"),
        )
      TYPE_BR_TOPO -> {
        fun readStrings(key: String): List<String> {
          val arr = json.optJSONArray(key) ?: return emptyList()
          return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
              val s = arr.optString(i)
              if (s.isNotBlank()) add(s)
            }
          }
        }
        BlueChatPacket.BridgeTopologyAnnounce(
          originNodeId = json.optString("originNodeId"),
          displayName = json.optString("displayName"),
          publicKeyBase64 = json.optString("pubKey", ""),
          bridgeMode = json.optString("mode", "OFF"),
          neighbors = readStrings("neighbors"),
          authorizedRequesterIds = readStrings("authIds"),
          timestamp = json.optLong("ts", System.currentTimeMillis()),
          seq = json.optLong("seq", 0L),
          hopCount = json.optInt("hops", 0),
          visitedNodeIds = readStrings("visited"),
          signatureBase64 = json.optString("sig", ""),
        )
      }
      TYPE_BR_JOIN_REQ ->
        BlueChatPacket.BridgeJoinRequest(
          requestId = json.optString("requestId"),
          requesterNodeId = json.optString("reqNodeId"),
          requesterName = json.optString("reqName"),
          requesterPublicKeyBase64 = json.optString("reqPub", ""),
          targetBridgeNodeId = json.optString("targetNodeId"),
          timestamp = json.optLong("ts", System.currentTimeMillis()),
        )
      TYPE_BR_JOIN_RES ->
        BlueChatPacket.BridgeJoinResponse(
          requestId = json.optString("requestId"),
          bridgeNodeId = json.optString("bridgeNodeId"),
          bridgeName = json.optString("bridgeName"),
          accepted = json.optBoolean("accepted", false),
          mode = json.optString("mode", "OFF"),
          reason = json.optString("reason", ""),
          timestamp = json.optLong("ts", System.currentTimeMillis()),
        )
      TYPE_BR_ENV -> {
        fun readStrings(key: String): List<String> {
          val arr = json.optJSONArray(key) ?: return emptyList()
          return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
              val s = arr.optString(i)
              if (s.isNotBlank()) add(s)
            }
          }
        }
        BlueChatPacket.BridgeRoutedEnvelope(
          messageId = json.optString("msgId"),
          senderNodeId = json.optString("senderId"),
          senderName = json.optString("senderName"),
          senderPublicKeyBase64 = json.optString("senderPub", ""),
          recipientNodeId = json.optString("recipientId"),
          ephemeralPubKeyBase64 = json.optString("ephPub", ""),
          ivBase64 = json.optString("iv", ""),
          ciphertextBase64 = json.optString("ct", ""),
          plannedRoute = readStrings("route"),
          visitedNodeIds = readStrings("visited"),
          hopCount = json.optInt("hops", 0),
          createdAt = json.optLong("createdAt", System.currentTimeMillis()),
          expiresAt = json.optLong("expiresAt", System.currentTimeMillis()),
          isAck = json.optBoolean("isAck", false),
          ackForMessageId = json.optString("ackFor", ""),
          signatureBase64 = json.optString("sig", ""),
        )
      }
      TYPE_WT_FRAME ->
        BlueChatPacket.WalkieTalkieFrame(
          channel = json.optInt("ch", 1),
          senderName = json.optString("sender", ""),
          sampleRateHz = json.optInt("sr", 8000),
          pcmBase64 = json.optString("pcm", ""),
          isEndBeep = json.optBoolean("end", false),
          timestamp = json.optLong("ts", System.currentTimeMillis()),
          frameId = json.optString("fid").ifBlank { UUID.randomUUID().toString() },
          originNodeId = json.optString("orig", ""),
          hopCount = json.optInt("hops", 0),
          ttl = json.optInt("ttl", 5),
        )
      TYPE_CALL_INVITE ->
        BlueChatPacket.CallInvite(
          callId = json.optString("callId"),
          callerName = json.optString("caller", ""),
          isVideo = json.optBoolean("video", false),
          timestamp = json.optLong("ts", System.currentTimeMillis()),
        )
      TYPE_CALL_ACCEPT ->
        BlueChatPacket.CallAccept(
          callId = json.optString("callId"),
          timestamp = json.optLong("ts", System.currentTimeMillis()),
        )
      TYPE_CALL_REJECT ->
        BlueChatPacket.CallReject(
          callId = json.optString("callId"),
          reason = json.optString("reason", "Rechazada"),
          timestamp = json.optLong("ts", System.currentTimeMillis()),
        )
      TYPE_CALL_HANGUP ->
        BlueChatPacket.CallHangup(
          callId = json.optString("callId"),
          timestamp = json.optLong("ts", System.currentTimeMillis()),
        )
      TYPE_CALL_AUDIO ->
        BlueChatPacket.CallAudioFrame(
          callId = json.optString("callId"),
          pcmBase64 = json.optString("pcm", ""),
          sampleRateHz = json.optInt("sr", 8000),
        )
      TYPE_CALL_VIDEO ->
        BlueChatPacket.CallVideoFrame(
          callId = json.optString("callId"),
          width = json.optInt("w", 240),
          height = json.optInt("h", 320),
          jpegBase64 = json.optString("jpg", ""),
          timestamp = json.optLong("ts", System.currentTimeMillis()),
        )
      TYPE_COV_BEACON ->
        BlueChatPacket.CoverageBeacon(
          nodeId = json.optString("nodeId"),
          displayName = json.optString("name", ""),
          hasLocation = json.optBoolean("hasLoc", false),
          latitude = json.optDouble("lat", 0.0),
          longitude = json.optDouble("lon", 0.0),
          accuracyMeters = json.optDouble("acc", 0.0).toFloat(),
          localRadiusMeters = json.optInt("radiusM", 100),
          bridgeNodesCount = json.optInt("bridges", 0),
          maxHopCount = json.optInt("hops", 0),
          coverageAreaKm2 = json.optDouble("km2", 0.0),
          supportsLongRangePhy = json.optBoolean("lrPhy", false),
          timestamp = json.optLong("ts", System.currentTimeMillis()),
        )
      else -> throw IOException("Tipo de paquete desconocido: $type")
    }
  }

  @Throws(IOException::class)
  fun writePacket(output: DataOutputStream, packet: BlueChatPacket) {
    val payload = encodePacket(packet)
    if (payload.size > MAX_FRAME_BYTES) {
      throw IOException("Mensaje demasiado grande (${payload.size} bytes)")
    }
    output.writeInt(payload.size)
    output.write(payload)
    output.flush()
  }

  @Throws(IOException::class)
  fun readPacket(input: DataInputStream): BlueChatPacket {
    val length = input.readInt()
    if (length <= 0 || length > MAX_FRAME_BYTES) {
      throw IOException("Tamaño de trama inválido: $length")
    }
    val buffer = ByteArray(length)
    input.readFully(buffer)
    return decodePacket(buffer)
  }
}
