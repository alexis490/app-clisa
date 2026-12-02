package com.example.app_clisa.ui.records

import com.example.app_clisa.data.TransferFormalization
import com.example.app_clisa.data.PerformanceMetrics
import com.example.app_clisa.data.inventoryAwait
import com.google.firebase.Timestamp
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Query.Direction
import java.time.ZoneId
import java.util.Date

internal const val RECORDS_PER_PAGE = 20
private const val SEARCH_SCAN_BATCHES = 5
private val LimaZone = ZoneId.of("America/Lima")

internal data class RecordsPage(
    val records: List<ExitRecord>,
    val cursor: DocumentSnapshot?,
    val hasMore: Boolean,
    val firstIndex: Int,
    val ascending: Boolean,
    val startCursor: DocumentSnapshot?,
    val watchedStarts: List<DocumentSnapshot?>,
)

private fun queryFor(db: FirebaseFirestore, filter: RecordDateFilter, receiver: String): Query {
    var query: Query = db.collection("registros")
        .whereEqualTo("tipo", "SALIDA")
        .whereEqualTo("estado", "COMPLETADO")
    if (receiver.isNotBlank()) query = query.whereEqualTo("recibidoPor", receiver)
    val bounds = filter.bounds()
    if (bounds != null) {
        val start = bounds.first.atStartOfDay(LimaZone).toInstant()
        val endExclusive = bounds.second.plusDays(1).atStartOfDay(LimaZone).toInstant()
        query = query.whereGreaterThanOrEqualTo("fechaHora", Timestamp(Date.from(start)))
            .whereLessThan("fechaHora", Timestamp(Date.from(endExclusive)))
    }
    return query
}

internal suspend fun countRecordCandidates(db: FirebaseFirestore, filter: RecordDateFilter, receiver: String): Long =
    PerformanceMetrics.measure("records", "total_candidates_count") {
        queryFor(db, filter, receiver).count().get(AggregateSource.SERVER).inventoryAwait().count
    }

internal suspend fun fetchRecordsPage(db: FirebaseFirestore, filter: RecordDateFilter, receiver: String,
    search: String, after: DocumentSnapshot?, ascending: Boolean, firstIndex: Int): RecordsPage {
    val direction = if (ascending) Direction.ASCENDING else Direction.DESCENDING
    val matches = mutableListOf<Pair<DocumentSnapshot, ExitRecord>>()
    var cursor = after
    var more = false
    val watchedStarts = mutableListOf<DocumentSnapshot?>()
    pageScan@ for (attempt in 0 until SEARCH_SCAN_BATCHES) {
        var query = queryFor(db, filter, receiver).orderBy("fechaHora", direction).limit((RECORDS_PER_PAGE + 1).toLong())
        if (cursor != null) query = query.startAfter(cursor)
        watchedStarts += cursor
        val snapshot = PerformanceMetrics.measure("records", "page_query_batch_${attempt + 1}") { query.get().inventoryAwait() }
        val docs = snapshot.documents
        if (docs.isEmpty()) {
            more = false
            break@pageScan
        }
        val before = matches.size
        val transformSpan = PerformanceMetrics.begin("records", "convert_filter_page_batch_${attempt + 1}")
        var transformSucceeded = false
        try {
            for (doc in docs) {
                val record = doc.toExitRecord() ?: continue
                if (search.isBlank() || record.matches(search)) matches += doc to record
                if (matches.size - before >= RECORDS_PER_PAGE) {
                    cursor = doc
                    more = doc != docs.last() || PerformanceMetrics.measure("records", "has_more_probe") {
                        queryFor(db, filter, receiver).orderBy("fechaHora", direction)
                            .startAfter(doc).limit(1).get().inventoryAwait().documents.isNotEmpty()
                    }
                    transformSucceeded = true
                    break@pageScan
                }
            }
            transformSucceeded = true
        } finally { transformSpan.end(transformSucceeded) }
        cursor = docs.last()
        more = docs.size > RECORDS_PER_PAGE
        if (matches.size >= RECORDS_PER_PAGE || !more) break@pageScan
    }
    val selected = matches.take(RECORDS_PER_PAGE)
    val visible = if (ascending) selected.asReversed().map { it.second } else selected.map { it.second }
    val actualCursor = if (selected.isEmpty()) cursor else if (selected.size >= RECORDS_PER_PAGE && search.isNotBlank()) selected.last().first else cursor
    return RecordsPage(visible, actualCursor, more, firstIndex, ascending, after, watchedStarts)
}

internal fun recordPageListenerQuery(db: FirebaseFirestore, filter: RecordDateFilter, receiver: String,
    ascending: Boolean, after: DocumentSnapshot?): Query {
    var query = queryFor(db, filter, receiver).orderBy("fechaHora", if (ascending) Direction.ASCENDING else Direction.DESCENDING)
        .limit((RECORDS_PER_PAGE + 1).toLong())
    if (after != null) query = query.startAfter(after)
    return query
}

private fun DocumentSnapshot.toExitRecord(): ExitRecord? {
    if (getString("tipo") != "SALIDA" || getString("estado") != "COMPLETADO") return null
    return ExitRecord(id, getString("nombreProducto") ?: "Producto sin nombre", getString("codigoProducto").orEmpty(),
        getLong("cantidad") ?: 0, getString("registradoPorNombre") ?: "No registrado", getString("recibidoPor") ?: "No registrado",
        getString("tiendaDestinoNombre") ?: "No registrada", getString("codigoExistencia").orEmpty(),
        getTimestamp("fechaHora")?.toDate()?.toInstant(), getString("estadoPago"), getString("observaciones"),
        TransferFormalization.state(data.orEmpty()), TransferFormalization.confirmable(data.orEmpty()))
}
