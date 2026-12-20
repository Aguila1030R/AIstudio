package com.example.comms

import android.content.Context
import android.util.Log
import androidx.annotation.Keep
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
  CREATE("create"),
  UPDATE("update"),
  DELETE("delete"),
  LIST("list"),
  GET("get"),
  WRITE("write"),
}

fun handleFirestoreError(
  exception: Throwable,
  operationType: OperationType,
  path: String?,
): String {
  val causes = generateSequence(exception) { it.cause }
  val rootError =
    causes.firstOrNull { it is FirebaseFirestoreException }
      ?: causes.firstOrNull { it !is CancellationException }
      ?: exception

  val currentUser = runCatching { Firebase.auth.currentUser }.getOrNull()
  val providerInfoList =
    currentUser?.providerData?.map { provider ->
      JSONObject().apply {
        put("providerId", provider.providerId)
        put("email", provider.email)
      }
    } ?: emptyList()

  val authInfoJson =
    JSONObject().apply {
      put("userId", currentUser?.uid)
      put("email", currentUser?.email)
      put("emailVerified", currentUser?.isEmailVerified)
      put("tenantId", currentUser?.tenantId)
      put("providerInfo", JSONArray(providerInfoList))
    }

  val errorInfoJson =
    JSONObject().apply {
      put("error", rootError.message ?: rootError.toString())
      put("operationType", operationType.value)
      put("path", path)
      put("authInfo", authInfoJson)
    }

  val jsonString = errorInfoJson.toString()
  Log.e("FirestoreError", "Firestore Error: $jsonString")
  return jsonString
}

@Keep
@IgnoreExtraProperties
data class CoverageNodeDoc(
  @DocumentId val id: String = "",
  val ownerUid: String = "",
  val meshNodeId: String = "",
  val displayName: String = "",
  val visibility: String = "PUBLIC",
  val latitude: Double = 0.0,
  val longitude: Double = 0.0,
  val localRadiusMeters: Int = 60,
  val bridgeNodesCount: Int = 0,
  val maxHopCount: Int = 0,
  val coverageAreaKm2: Double = 0.0,
  val longRangePhy: Boolean = false,
  val connectedNodeIds: List<String> = emptyList(),
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

/**
 * Repository for the optional worldwide public Bluetooth coverage map backed by
 * Firebase Firestore (named database from R.string.firestore_database_id).
 * Never requires authentication to read public entries or use offline app features.
 */
class GlobalCoverageRepository(
  private val db: FirebaseFirestore?,
) {
  constructor(context: Context) : this(
    runCatching {
      FirebaseFirestore.getInstance(
        context.applicationContext.getString(R.string.firestore_database_id)
      )
    }.getOrNull()
  )

  private fun requireUserId(): String =
    runCatching { Firebase.auth.currentUser?.uid }.getOrNull()
      ?: throw IllegalStateException("Inicia sesión con Google para publicar tu cobertura.")

  fun currentSignedInUid(): String? = runCatching { Firebase.auth.currentUser?.uid }.getOrNull()

  fun isSignedIn(): Boolean = !currentSignedInUid().isNullOrBlank()

  suspend fun publishCoverageNode(entry: CoverageRankingEntry): Result<Unit> {
    val firestore = db ?: return Result.failure(IllegalStateException("Firestore no disponible."))
    var docPath = COLLECTION_COVERAGE_NODES
    return try {
      val uid = requireUserId()
      val safeName = entry.displayName.trim().ifBlank { "BlueChat Nodo" }.take(40)
      val safeMeshId = entry.nodeId.trim().ifBlank { uid }.take(64)
      val safeLat = entry.latitude.coerceIn(-90.0, 90.0)
      val safeLon = entry.longitude.coerceIn(-180.0, 180.0)
      val safeRadius = entry.localRadiusMeters.coerceIn(10, 500_000)
      val safeBridges = entry.bridgeNodesCount.coerceIn(0, 500)
      val safeHops = entry.maxHopCount.coerceIn(0, 100)
      val safeArea = entry.coverageAreaKm2.coerceIn(0.0, 800_000.0)
      val safeLinks =
        entry.connectedNodeIds
          .map { it.trim().take(64) }
          .filter { it.isNotEmpty() }
          .distinct()
          .take(20)

      val docRef = firestore.collection(COLLECTION_COVERAGE_NODES).document(uid)
      docPath = docRef.path
      val existing = docRef.get().await()

      if (existing.exists()) {
        val updateMap =
          mapOf(
            "meshNodeId" to safeMeshId,
            "displayName" to safeName,
            "visibility" to VISIBILITY_PUBLIC,
            "latitude" to safeLat,
            "longitude" to safeLon,
            "localRadiusMeters" to safeRadius,
            "bridgeNodesCount" to safeBridges,
            "maxHopCount" to safeHops,
            "coverageAreaKm2" to safeArea,
            "longRangePhy" to entry.supportsLongRangePhy,
            "connectedNodeIds" to safeLinks,
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        docRef.update(updateMap).await()
      } else {
        val createMap =
          mapOf(
            "ownerUid" to uid,
            "meshNodeId" to safeMeshId,
            "displayName" to safeName,
            "visibility" to VISIBILITY_PUBLIC,
            "latitude" to safeLat,
            "longitude" to safeLon,
            "localRadiusMeters" to safeRadius,
            "bridgeNodesCount" to safeBridges,
            "maxHopCount" to safeHops,
            "coverageAreaKm2" to safeArea,
            "longRangePhy" to entry.supportsLongRangePhy,
            "connectedNodeIds" to safeLinks,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        docRef.set(createMap).await()
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, docPath)
      Result.failure(e)
    }
  }

  suspend fun fetchPublicCoverageNodes(localNodeId: String): Result<List<CoverageRankingEntry>> {
    val firestore = db ?: return Result.failure(IllegalStateException("Firestore no disponible."))
    val path = COLLECTION_COVERAGE_NODES
    return try {
      val uid = currentSignedInUid()
      val snapshot =
        firestore
          .collection(COLLECTION_COVERAGE_NODES)
          .whereEqualTo("visibility", VISIBILITY_PUBLIC)
          .limit(200)
          .get()
          .await()
      val entries =
        snapshot.documents.mapNotNull { doc ->
          doc.toCoverageRankingEntry(localNodeId, uid)
        }
      Result.success(entries)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.LIST, path)
      Result.failure(e)
    }
  }

  fun observePublicCoverageNodes(localNodeId: String): Flow<Result<List<CoverageRankingEntry>>> {
    val firestore = db
      ?: return kotlinx.coroutines.flow.flowOf(
        Result.failure(IllegalStateException("Firestore no disponible."))
      )
    val path = COLLECTION_COVERAGE_NODES
    return firestore
      .collection(COLLECTION_COVERAGE_NODES)
      .whereEqualTo("visibility", VISIBILITY_PUBLIC)
      .limit(200)
      .snapshots()
      .map { snap ->
        val uid = currentSignedInUid()
        Result.success(
          snap.documents.mapNotNull { doc -> doc.toCoverageRankingEntry(localNodeId, uid) }
        )
      }
      .catch { error ->
        val firestoreError =
          generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val root = firestoreError ?: (error as? Exception)
        if (root != null) {
          handleFirestoreError(root, OperationType.LIST, path)
        }
        emit(Result.failure(firestoreError ?: error))
      }
  }

  suspend fun deleteOwnCoverageNode(): Result<Unit> {
    val firestore = db ?: return Result.failure(IllegalStateException("Firestore no disponible."))
    var docPath = COLLECTION_COVERAGE_NODES
    return try {
      val uid = requireUserId()
      val docRef = firestore.collection(COLLECTION_COVERAGE_NODES).document(uid)
      docPath = docRef.path
      docRef.delete().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, docPath)
      Result.failure(e)
    }
  }

  private fun DocumentSnapshot.toCoverageRankingEntry(
    localNodeId: String,
    currentUid: String?,
  ): CoverageRankingEntry? {
    val doc =
      runCatching {
        toObject(CoverageNodeDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
      }.getOrNull() ?: return null
    val effectiveNodeId = doc.meshNodeId.ifBlank { doc.id.ifBlank { id } }
    if (effectiveNodeId.isBlank()) return null
    val isOwnDoc =
      (!currentUid.isNullOrBlank() && doc.ownerUid == currentUid) || effectiveNodeId == localNodeId
    val updatedMs = doc.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
    return CoverageRankingEntry(
      nodeId = effectiveNodeId,
      displayName = doc.displayName.ifBlank { effectiveNodeId.take(8) },
      hasLocation = doc.latitude != 0.0 || doc.longitude != 0.0,
      latitude = doc.latitude,
      longitude = doc.longitude,
      localRadiusMeters = doc.localRadiusMeters,
      bridgeNodesCount = doc.bridgeNodesCount,
      maxHopCount = doc.maxHopCount,
      coverageAreaKm2 = doc.coverageAreaKm2,
      supportsLongRangePhy = doc.longRangePhy,
      isLocal = isOwnDoc,
      lastUpdatedMs = updatedMs,
      source = if (isOwnDoc) CoverageSource.LOCAL else CoverageSource.GLOBAL,
      connectedNodeIds = doc.connectedNodeIds,
    )
  }

  companion object {
    const val COLLECTION_COVERAGE_NODES = "coverage_nodes"
    const val VISIBILITY_PUBLIC = "PUBLIC"
  }
}
