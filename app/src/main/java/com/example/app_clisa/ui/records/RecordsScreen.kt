package com.example.app_clisa.ui.records

import com.example.app_clisa.data.PerformanceMetrics

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.app_clisa.ui.registration.RegisterIcon
import com.example.app_clisa.ui.registration.RegistrationBanner
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.text.NumberFormat
import java.util.Locale
import com.example.app_clisa.data.*
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Job
import androidx.compose.ui.platform.testTag

private val White = Color(0xFFF1F5FF)
private val Muted = Color(0xFFABC7EC)
private val Blue = Color(0xFF0061FF)
private val Background = Color(0xFF020E21)
private val Border = Color(0xFF07568B)
private val locale = Locale.forLanguageTag("es-PE")
private val zone = ZoneId.of("America/Lima")

internal data class ExitRecord(
    val id: String, val product: String, val code: String, val quantity: Long,
    val registeredBy: String, val receiver: String, val destination: String,
    val unitCode: String, val time: Instant?, val payment: String?, val observations: String?,
    val formalization: FormalizationState = FormalizationState.UNVERIFIED, val confirmable: Boolean = false,
) {
    val day: String get() = time?.atZone(zone)?.toLocalDate()?.toString().orEmpty()
    fun date(pattern: String): String = time?.atZone(zone)?.format(DateTimeFormatter.ofPattern(pattern, locale)) ?: "Fecha no disponible"
    fun matches(query: String): Boolean = listOf(product, code, unitCode, registeredBy, receiver, destination).any { it.contains(query.trim(), true) }
}

@Composable
fun RecordsScreen(onBack: () -> Unit, authenticated: Boolean, role: String? = null) {
    val context = LocalContext.current
    val view = LocalView.current
    SideEffect { PerformanceMetrics.panelComposed("records", view) }
    DisposableEffect(view) {
        val controller = (context as? Activity)?.let { WindowCompat.getInsetsController(it.window, view) }
        val oldStatus = controller?.isAppearanceLightStatusBars
        val oldNavigation = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            oldStatus?.let { controller.isAppearanceLightStatusBars = it }
            oldNavigation?.let { controller.isAppearanceLightNavigationBars = it }
        }
    }
    val db = remember { FirebaseFirestore.getInstance() }
    var pages by remember { mutableStateOf(emptyList<RecordsPage>()) }
    var pageIndex by remember { mutableIntStateOf(0) }
    var totalCandidates by remember { mutableStateOf<Long?>(null) }
    var countedFilterKey by remember { mutableStateOf("") }
    var receiverOptions by remember { mutableStateOf(emptyList<String>()) }
    var loading by remember { mutableStateOf(false) }
    var confirmed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableStateOf(0) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val dateFilterSaver = remember {
        androidx.compose.runtime.saveable.Saver<RecordDateFilter, List<String>>(
            save = { listOf(it.period.name, it.start?.toString().orEmpty(), it.end?.toString().orEmpty()) },
            restore = { saved -> RecordDateFilter(RecordPeriod.valueOf(saved[0]), saved[1].ifBlank { null }?.let(java.time.LocalDate::parse), saved[2].ifBlank { null }?.let(java.time.LocalDate::parse)) }
        )
    }
    var dateFilter by rememberSaveable(stateSaver = dateFilterSaver) { mutableStateOf(RecordDateFilter()) }
    var receiver by rememberSaveable { mutableStateOf("") }
    var newestFirst by rememberSaveable { mutableStateOf(true) }
    var dateDialogOpen by remember { mutableStateOf(false) }
    var receiverDialogOpen by remember { mutableStateOf(false) }
    var pageMenuOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var confirmation by remember { mutableStateOf<ExitRecord?>(null) }
    var formalizing by remember { mutableStateOf(false) }
    var formalizationError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(authenticated, role) { if (!authenticated || !TransferFormalization.authorized(role)) confirmation = null }
    val page = pages.getOrNull(pageIndex)
    val records = page?.records.orEmpty()
    var refreshJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(records, confirmation?.id, formalizing) {
        val id = confirmation?.id
        if (!formalizing && id != null && records.find { it.id == id }?.formalization == FormalizationState.COMPLETED) confirmation = null
    }
    fun confirmFormalization() {
        val target = confirmation ?: return
        if (formalizing || !TransferFormalization.authorized(role) || !target.confirmable) return
        val actor = FirebaseAuth.getInstance().currentUser?.uid ?: return
        formalizing = true; formalizationError = null
        scope.launch {
            try {
                FirestoreTransferFormalization().confirm(target.id)
                check(FirebaseAuth.getInstance().currentUser?.uid == actor) { "La sesión cambió. Vuelve a abrir el historial." }
                // Only a server-acknowledged transaction (or already-completed server read) changes the badge.
                pages = pages.map { loaded -> loaded.copy(records = loaded.records.map {
                    if (it.id == target.id) it.copy(formalization = FormalizationState.COMPLETED, confirmable = false) else it
                }) }
                confirmation = null
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                formalizationError = when {
                    e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                        "Tu cuenta no tiene permiso para confirmar este traspaso o la función aún no está habilitada."
                    e is FirebaseFirestoreException -> "No se pudo confirmar el resultado. Revisa tu conexión antes de reintentar."
                    else -> e.message ?: "No se pudo completar la confirmación."
                }
            } finally { formalizing = false }
        }
    }
    val pageWatchKey = page?.watchedStarts?.map { it?.id ?: "@first" }.orEmpty()
    DisposableEffect(authenticated, dateFilter, receiver, query, pageIndex, page?.ascending, page?.startCursor?.id, pageWatchKey) {
        val watchedPage = pages.getOrNull(pageIndex)
        if (!authenticated || watchedPage == null) return@DisposableEffect onDispose { }
        val watchedPageIndex = pageIndex
        var active = true
        val firstEvents = MutableList(watchedPage.watchedStarts.size) { true }
        val subscriptions = watchedPage.watchedStarts.mapIndexed { index, startAfter ->
            val registration = recordPageListenerQuery(db, dateFilter, receiver, watchedPage.ascending, startAfter)
                .addSnapshotListener { _, failure ->
                    if (failure != null) {
                        error = when ((failure as? FirebaseFirestoreException)?.code) {
                            FirebaseFirestoreException.Code.PERMISSION_DENIED -> "Tu cuenta no tiene permiso para consultar los registros."
                            FirebaseFirestoreException.Code.FAILED_PRECONDITION -> "Firestore requiere un índice para esta combinación de filtros."
                            else -> "No se pudo actualizar el historial. Revisa tu conexión."
                        }
                    } else if (firstEvents[index]) firstEvents[index] = false
                    else {
                        refreshJob?.cancel()
                        refreshJob = scope.launch {
                            delay(120)
                            try {
                                val updated = fetchRecordsPage(db, dateFilter, receiver, query, watchedPage.startCursor,
                                    watchedPage.ascending, watchedPage.firstIndex)
                                if (active && pageIndex == watchedPageIndex && updated.startCursor?.id == watchedPage.startCursor?.id) {
                                    pages = pages.mapIndexed { pageNumber, saved -> if (pageNumber == watchedPageIndex) updated else saved }
                                    totalCandidates = runCatching { countRecordCandidates(db, dateFilter, receiver) }.getOrNull()
                                    error = null
                                }
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { if (active) error = "No se pudo actualizar el historial. Revisa tu conexión." }
                        }
                    }
                }
            registration to PerformanceMetrics.listenerOpened("records", "watched_page")
        }
        onDispose {
            active = false
            subscriptions.forEach { (registration, metrics) -> registration.remove(); metrics?.close() }
            refreshJob?.cancel()
        }
    }
    LaunchedEffect(authenticated, retry, dateFilter, receiver) {
        val filterKey = "$dateFilter|$receiver"
        countedFilterKey = ""
        totalCandidates = null
        if (authenticated) {
            try { totalCandidates = countRecordCandidates(db, dateFilter, receiver) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { totalCandidates = null }
            finally { countedFilterKey = filterKey }
        }
    }
    LaunchedEffect(authenticated) {
        if (!authenticated) { receiverOptions = emptyList(); return@LaunchedEffect }
        runCatching {
            val documents = PerformanceMetrics.measure("records", "receiver_options_query") {
                db.collection("receptores").whereEqualTo("tiendaId", "toqen").get().inventoryAwait().documents
            }
            PerformanceMetrics.measureLocal("records", "receiver_options_mapping_sort") {
                documents.mapNotNull { it.getString("nombre")?.trim()?.takeIf(String::isNotEmpty) }.distinct().sorted()
            }
        }.onSuccess { receiverOptions = it }
    }
    LaunchedEffect(authenticated, retry, query, dateFilter, receiver, newestFirst) {
        pages = emptyList(); pageIndex = 0; confirmed = false; error = null
        if (!authenticated) return@LaunchedEffect
        loading = true
        val firstPageSpan = PerformanceMetrics.begin("records", "initial_first_page_load")
        var firstPageSucceeded = false
        try {
            PerformanceMetrics.measure("records", "initial_result_delay") { delay(250) }
            val filterKey = "$dateFilter|$receiver"
            if (!newestFirst) snapshotFlow { countedFilterKey }.first { it == filterKey }
            val firstIndex = if (newestFirst) 0 else maxOf(0, (totalCandidates ?: 0L).toInt() - RECORDS_PER_PAGE)
            val first = fetchRecordsPage(db, dateFilter, receiver, query, null, ascending = !newestFirst, firstIndex = firstIndex)
            pages = listOf(first)
            confirmed = true
            PerformanceMetrics.contentReady("records", "first_records_page")
            firstPageSucceeded = true
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            error = when ((e as? FirebaseFirestoreException)?.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED -> "Tu cuenta no tiene permiso para consultar los registros."
                FirebaseFirestoreException.Code.FAILED_PRECONDITION -> "Firestore requiere un índice para esta combinación de filtros."
                else -> "No se pudo actualizar el historial. Revisa tu conexión."
            }
        } finally { loading = false; firstPageSpan.end(firstPageSucceeded) }
    }
    fun loadAdjacentPage() {
        val current = pages.getOrNull(pageIndex) ?: return
        if (!current.hasMore || loading) return
        loading = true
        scope.launch {
            try {
                val next = fetchRecordsPage(db, dateFilter, receiver, query, current.cursor, current.ascending, current.firstIndex)
                val nextIndex = if (current.ascending) maxOf(0, current.firstIndex - next.records.size)
                    else current.firstIndex + current.records.size
                pages = pages.take(pageIndex + 1) + next.copy(firstIndex = nextIndex)
                pageIndex++
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                error = when ((e as? FirebaseFirestoreException)?.code) {
                    FirebaseFirestoreException.Code.PERMISSION_DENIED -> "Tu cuenta no tiene permiso para consultar los registros."
                    FirebaseFirestoreException.Code.FAILED_PRECONDITION -> "Firestore requiere un índice para esta combinación de filtros."
                    else -> "No se pudo actualizar el historial. Revisa tu conexión."
                }
            } finally { loading = false }
        }
    }
    fun showMoreRecent() {
        if (page == null) return
        if (page.ascending) {
            if (page.hasMore) loadAdjacentPage()
        } else if (pageIndex > 0) pageIndex--
    }
    fun showMoreOlder() {
        if (page == null) return
        if (page.ascending) { if (pageIndex > 0) pageIndex-- }
        else if (page.hasMore) loadAdjacentPage()
    }
    fun leave() { if (selectedId != null) selectedId = null else onBack() }
    BackHandler { leave() }
    MaterialTheme(colorScheme = darkColorScheme(primary = Blue, onPrimary = White, surface = Color(0xFF031A34), onSurface = White,
        onSurfaceVariant = Muted, outline = Border, secondary = Muted)) {
        Surface(Modifier.fillMaxSize(), color = Background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                Box(Modifier.fillMaxWidth()) {
                    RegistrationBanner(Modifier.matchParentSize(), showScanner = false)
                    Column {
                        Row(Modifier.fillMaxWidth().heightIn(min = if (selectedId == null) 62.dp else 56.dp).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { leave() }, modifier = Modifier.size(if (selectedId == null) 56.dp else 48.dp)) { RegisterIcon("back", White, "Volver") }
                            Text(if (selectedId == null) "Lista de registros" else "Detalle de registro", color = White,
                                style = if (selectedId == null) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold)
                        }
                        if (selectedId == null) {
                            Text("Historial de salidas registradas", color = Muted, style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(start = 16.dp, end = 66.dp, top = 4.dp, bottom = 10.dp))
                        }
                    }
                }
                if (!authenticated) {
                    EmptyMessage("Inicia sesión para consultar tus registros reales.")
                } else {
                    error?.let { message ->
                        Text(message, color = Muted, modifier = Modifier.padding(horizontal = 16.dp))
                        TextButton(onClick = { retry++ }) { Text("Reintentar") }
                    }
                    if ((!confirmed || loading) && error == null) Text(if (loading && records.isNotEmpty()) "Actualizando registros…" else "Conectando con Firestore…", color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                    if (selectedId != null) {
                        val record = records.find { it.id == selectedId }
                        if (record != null) RecordDetail(record)
                        else EmptyMessage(if (confirmed) "El registro no está disponible." else "Cargando registro…")
                    } else {
                        OutlinedTextField(query, { query = it }, placeholder = { Text("Buscar por código, producto o usuario…", style = MaterialTheme.typography.bodySmall) },
                            leadingIcon = { RegisterIcon("search", Muted, null) }, singleLine = true, shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp), textStyle = MaterialTheme.typography.bodyMedium)
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { dateDialogOpen = true }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, if (dateFilter.period == RecordPeriod.ALL) Border else Blue),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = White)) {
                                RegisterIcon("calendar", if (dateFilter.period == RecordPeriod.ALL) Muted else Color(0xFF009EFF), null, 18.dp)
                                val displayedPeriod = if (dateFilter.period == RecordPeriod.CUSTOM) {
                                    val formatter = DateTimeFormatter.ofPattern("dd/MM")
                                    "${dateFilter.start?.format(formatter)}–${dateFilter.end?.format(formatter)}"
                                } else dateFilter.period.label
                                Spacer(Modifier.width(5.dp)); Text(displayedPeriod, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                RegisterIcon("down", White, null, 12.dp)
                            }
                            OutlinedButton(onClick = { receiverDialogOpen = true }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, if (receiver.isEmpty()) Border else Blue),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = White)) {
                                RegisterIcon("user", if (receiver.isEmpty()) Muted else Color(0xFF009EFF), null, 18.dp)
                                Spacer(Modifier.width(5.dp)); Text(receiver.ifBlank { "Receptor" }, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                RegisterIcon("down", White, null, 12.dp)
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 6.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                            Box {
                                TextButton(onClick = { pageMenuOpen = true }, enabled = page != null) {
                                    val firstShown = if (records.isEmpty()) 0 else (page?.firstIndex ?: 0) + 1
                                    val lastShown = (page?.firstIndex ?: 0) + records.size
                                    val total = totalCandidates?.let {
                                        val formatted = NumberFormat.getIntegerInstance(locale).format(it)
                                        if (query.isNotBlank()) "~$formatted aprox." else formatted
                                    } ?: "…"
                                    Text("$firstShown-$lastShown de $total", color = White, style = MaterialTheme.typography.bodySmall)
                                }
                                DropdownMenu(expanded = pageMenuOpen, onDismissRequest = { pageMenuOpen = false }) {
                                    DropdownMenuItem(text = { Text("Más recientes") }, onClick = { pageMenuOpen = false; if (!newestFirst) newestFirst = true })
                                    DropdownMenuItem(text = { Text("Más antiguos") }, onClick = { pageMenuOpen = false; if (newestFirst) newestFirst = false })
                                }
                            }
                            IconButton(onClick = ::showMoreRecent, enabled = page != null && (if (page!!.ascending) page.hasMore else pageIndex > 0)) {
                                RegisterIcon("back", White, "Registros más recientes")
                            }
                            IconButton(onClick = ::showMoreOlder, enabled = page != null && (if (page!!.ascending) pageIndex > 0 else page.hasMore)) {
                                RegisterIcon("right", White, "Registros más antiguos")
                            }
                        }
                        if (records.isEmpty() && confirmed && !loading && error == null) EmptyMessage(if ((totalCandidates ?: 0L) == 0L) "Aún no hay salidas registradas.\nCuando guardes una salida, aparecerá aquí." else "No hay registros que coincidan con la búsqueda o los filtros.")
                        else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(records, key = { it.id }) { record -> RecordCard(record,
                                canConfirm = TransferFormalization.authorized(role) && record.confirmable && !formalizing,
                                onFormalize = { confirmation = record; formalizationError = null }, onClick = { selectedId = record.id }) }
                        }
                    }
                }
            }
            confirmation?.let { target -> FormalizationDialog(target.product, target.code, formalizing, formalizationError,
                onCancel = { if (!formalizing) { confirmation = null; formalizationError = null } }, onConfirm = ::confirmFormalization) }
            if (dateDialogOpen) RecordDateFilterDialog(dateFilter, onDismiss = { dateDialogOpen = false }) {
                dateFilter = it; dateDialogOpen = false
            }
            if (receiverDialogOpen) RecordReceiverFilterDialog(receiver, receiverOptions, onDismiss = { receiverDialogOpen = false }) {
                receiver = it; receiverDialogOpen = false
            }
        }
    }
}

@Composable
private fun EmptyMessage(message: String) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp), contentAlignment = Alignment.Center) {
        Text(message, color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun RecordCard(record: ExitRecord, canConfirm: Boolean, onFormalize: () -> Unit, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.testTag("record-${record.id}"), shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, Border), color = Color.Transparent) {
        BoxWithConstraints(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Color(0xFF04203B), Color(0xFF02132B)))).padding(12.dp)) {
            val compact = maxWidth < 320.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.2f
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (compact) Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.End) {
                    FormalizationBadge(record.formalization, canConfirm, record.id, onFormalize)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ProductPlaceholder()
                    Column(Modifier.weight(1f)) {
                        Text(record.product, color = White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text("Código: ${record.code}", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    if (!compact) Column(Modifier.align(Alignment.Top), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        FormalizationBadge(record.formalization, canConfirm, record.id, onFormalize)
                        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            QuantityBadge("${record.quantity} un.")
                            RegisterIcon("right", Muted, null, 16.dp)
                        }
                    }
                }
                if (compact) Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.End,verticalAlignment = Alignment.CenterVertically) {
                    QuantityBadge("${record.quantity} un.")
                    Spacer(Modifier.width(8.dp)); RegisterIcon("right", Muted, null, 16.dp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        InfoLine("calendar", record.date("d MMM yyyy  HH:mm"))
                        InfoLine("user", "Registrado por: ${record.registeredBy}")
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        InfoLine("user", "Receptor: ${record.receiver}")
                        InfoLine("store", "Tienda: ${record.destination}")
                    }
                }
            }
        }
    }
}

@Composable
private fun ProductPlaceholder() {
    Box(Modifier.size(56.dp).background(Color(0xFF0B315B), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
        RegisterIcon("product", White, null, 32.dp)
    }
}

@Composable
private fun QuantityBadge(text: String) {
    Surface(shape = RoundedCornerShape(10.dp), color = Color(0xFF0050C9)) { Text(text, color = White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) }
}

@Composable
private fun InfoLine(icon: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        RegisterIcon(icon, White, null, 20.dp)
        Text(text, color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun DetailCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = Color(0xFF031A34), border = BorderStroke(1.dp, Border)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecordDetail(record: ExitRecord) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DetailCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ProductPlaceholder()
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(record.product, color = White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    QuantityBadge("${record.quantity} unidades")
                    Text("Código: ${record.code}", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        DetailCard {
            DetailRow("calendar", "Fecha y hora", record.date("d 'de' MMMM 'de' yyyy  HH:mm"))
            DetailRow("user", "Registrado por", record.registeredBy)
            DetailRow("user", "Receptor (usuario)", record.receiver)
            DetailRow("store", "Tienda de destino", record.destination)
            DetailRow("payment", "Estado de pago", record.payment ?: "No registrado")
        }
        DetailCard { DetailRow("product", "Cantidad total", "${record.quantity} unidades", divider = false) }
        DetailCard {
            Text("Códigos de los productos", color = Muted, style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (record.unitCode.isNotBlank()) QuantityBadge(record.unitCode) else Text("No registrados", color = Muted)
            }
        }
        DetailCard {
            InfoLine("barcode", "Información adicional")
            Text("Observaciones", color = Muted, style = MaterialTheme.typography.bodySmall)
            Text(record.observations?.takeIf { it.isNotBlank() } ?: "Sin observaciones registradas.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun DetailRow(icon: String, label: String, value: String, divider: Boolean = true) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RegisterIcon(icon, White, null, 24.dp)
        Text(label, color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Text(value, color = White, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1.3f))
    }
    if (divider) HorizontalDivider(color = Border.copy(alpha = .35f))
}
