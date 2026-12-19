package markus.wieland.dvbfahrplan.core.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import markus.wieland.dvbfahrplan.core.model.LatLng
import markus.wieland.dvbfahrplan.core.model.SavedRoute
import markus.wieland.dvbfahrplan.core.model.Stop

/**
 * A remembered origin → destination pair. Both stops are stored as a snapshot, so a saved route
 * does not depend on the stops still being in the history table.
 */
@Entity(tableName = "saved_routes", primaryKeys = ["origin_id", "destination_id"])
data class SavedRouteEntity(
    @ColumnInfo(name = "origin_id") val originId: String,
    @ColumnInfo(name = "origin_name") val originName: String,
    @ColumnInfo(name = "origin_place") val originPlace: String,
    @ColumnInfo(name = "origin_lat") val originLat: Double?,
    @ColumnInfo(name = "origin_lng") val originLng: Double?,
    @ColumnInfo(name = "destination_id") val destinationId: String,
    @ColumnInfo(name = "destination_name") val destinationName: String,
    @ColumnInfo(name = "destination_place") val destinationPlace: String,
    @ColumnInfo(name = "destination_lat") val destinationLat: Double?,
    @ColumnInfo(name = "destination_lng") val destinationLng: Double?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** Position in the list, starting at 1. 0 for all of them = never sorted by hand, shown by age. */
    @ColumnInfo(name = "route_order", defaultValue = "0") val routeOrder: Int = 0,
) {
    fun toSavedRoute() = SavedRoute(
        origin = Stop(originId, originName, originPlace, location(originLat, originLng)),
        destination = Stop(destinationId, destinationName, destinationPlace, location(destinationLat, destinationLng)),
    )

    companion object {
        fun from(origin: Stop, destination: Stop, now: Long, order: Int) = SavedRouteEntity(
            originId = origin.id,
            originName = origin.name,
            originPlace = origin.place,
            originLat = origin.location?.lat,
            originLng = origin.location?.lng,
            destinationId = destination.id,
            destinationName = destination.name,
            destinationPlace = destination.place,
            destinationLat = destination.location?.lat,
            destinationLng = destination.location?.lng,
            createdAt = now,
            routeOrder = order,
        )

        private fun location(lat: Double?, lng: Double?) = if (lat != null && lng != null) LatLng(lat, lng) else null
    }
}

@Dao
interface SavedRouteDao {
    @Query("SELECT * FROM saved_routes ORDER BY route_order, created_at")
    fun all(): Flow<List<SavedRouteEntity>>

    @Query("SELECT COUNT(*) FROM saved_routes WHERE origin_id = :originId AND destination_id = :destinationId")
    suspend fun count(originId: String, destinationId: String): Int

    @Query("SELECT COALESCE(MAX(route_order), 0) FROM saved_routes")
    suspend fun lastOrder(): Int

    @Query("UPDATE saved_routes SET route_order = :order WHERE origin_id = :originId AND destination_id = :destinationId")
    suspend fun setOrder(originId: String, destinationId: String, order: Int)

    @Transaction
    suspend fun sort(routes: List<SavedRoute>) =
        routes.forEachIndexed { index, route -> setOrder(route.origin.id, route.destination.id, index + 1) }

    @Upsert
    suspend fun upsert(entity: SavedRouteEntity)

    @Query("DELETE FROM saved_routes WHERE origin_id = :originId AND destination_id = :destinationId")
    suspend fun delete(originId: String, destinationId: String)

    @Transaction
    suspend fun toggle(origin: Stop, destination: Stop, now: Long) {
        if (count(origin.id, destination.id) > 0) return delete(origin.id, destination.id)
        // A new route goes to the end, also of a hand-sorted list.
        val order = lastOrder().let { if (it == 0) 0 else it + 1 }
        upsert(SavedRouteEntity.from(origin, destination, now, order))
    }
}
