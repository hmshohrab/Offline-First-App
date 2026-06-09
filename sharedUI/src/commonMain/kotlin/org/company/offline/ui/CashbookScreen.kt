package org.company.offline.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import org.company.offline.data.local.CashbookDashboard
import org.company.offline.di.AppContainer
import org.company.offline.domain.ConflictReviewRow
import org.company.offline.domain.Entry
import org.company.offline.domain.EntryType
import org.company.offline.storelike.DataOrigin
import org.company.offline.storelike.StoreReadResponse

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CashbookScreen(container: AppContainer = remember { AppContainer() }) {
    val bookUid = "book-main"
    val dashboard by container.dashboard.observeDashboard(bookUid).collectAsState(initial = null)
    var storeStatus by remember { mutableStateOf("Local DB observing") }
    var syncStatus by remember { mutableStateOf("Not synced yet") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(bookUid) {
        container.initialize()
        container.entries.streamEntries(bookUid).collect { response ->
            storeStatus = when (response) {
                StoreReadResponse.Loading -> "Store: loading local/fresh data"
                is StoreReadResponse.Data -> "Store: ${response.value.size} entries from ${response.origin.label()}"
                is StoreReadResponse.Error -> "Store error from ${response.origin}: ${response.throwable.message}"
                StoreReadResponse.NoNewData -> "Store: local data is already available"
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Offline-first Cashbook") },
                actions = {
                    AssistChip(onClick = {}, label = { Text(storeStatus) })
                }
            )
        }
    ) { padding ->
        val state = dashboard
        if (state == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { SummaryCard(state) }
                item {
                    ActionPanel(
                        syncStatus = syncStatus,
                        online = container.remoteApi.online,
                        onToggleNetwork = { container.remoteApi.online = !container.remoteApi.online },
                        onAddExpense = {
                            scope.launch { container.entries.addExpense(bookUid, 250, "Tea and snacks") }
                        },
                        onAddIncome = {
                            scope.launch { container.entries.addIncome(bookUid, 1000, "Cash in") }
                        },
                        onRefresh = {
                            scope.launch {
                                container.entries.freshEntries(bookUid).take(4).collect { response ->
                                    storeStatus = when (response) {
                                        StoreReadResponse.Loading -> "Store: forced refresh started"
                                        is StoreReadResponse.Data -> "Store: refreshed from ${response.origin.label()}"
                                        is StoreReadResponse.Error -> "Refresh failed: ${response.throwable.message}"
                                        StoreReadResponse.NoNewData -> "Refresh: no new data"
                                    }
                                }
                            }
                        },
                        onSync = {
                            scope.launch {
                                val result = container.syncEngine.syncPendingOnce()
                                syncStatus = "Sync total=${result.total}, applied=${result.applied}, failed=${result.failed}, conflicts=${result.conflicts}, rebased=${result.rebased}"
                            }
                        },
                    )
                }
                if (state.conflicts.isNotEmpty()) {
                    item {
                        ConflictReviewPanel(
                            conflicts = state.conflicts,
                            onRetryLocal = { id -> scope.launch { container.database.resolveConflictKeepLocal(id) } },
                            onAcceptServer = { id -> scope.launch { container.database.resolveConflictUseServer(id) } },
                        )
                    }
                }

                item {
                    Text("Entries", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                items(state.entries, key = { it.uid }) { entry ->
                    EntryRow(
                        entry = entry,
                        onDelete = { scope.launch { container.entries.deleteEntry(entry.uid) } },
                    )
                }
                item { ArchitectureNotes() }
            }
        }
    }
}

@Composable
private fun SummaryCard(state: CashbookDashboard) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(state.book?.name ?: "Cashbook", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Metric("Balance", state.balance)
                Metric("Income", state.income)
                Metric("Expense", state.expense)
            }
            Text("Outbox pending=${state.syncSummary.pending}, failed=${state.syncSummary.failed}, conflict=${state.syncSummary.conflict}")
        }
    }
}

@Composable
private fun Metric(label: String, amount: Long) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text("৳$amount", fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ActionPanel(
    syncStatus: String,
    online: Boolean,
    onToggleNetwork: () -> Unit,
    onAddExpense: () -> Unit,
    onAddIncome: () -> Unit,
    onRefresh: () -> Unit,
    onSync: () -> Unit,
) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Store-like read + outbox write demo", fontWeight = FontWeight.Bold)
            Text("Network: ${if (online) "online" else "offline"}")
            Text(syncStatus)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAddExpense) { Text("+ Expense") }
                Button(onClick = onAddIncome) { Text("+ Income") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onRefresh) { Text("Fresh read") }
                OutlinedButton(onClick = onSync) { Text("Sync outbox") }
                OutlinedButton(onClick = onToggleNetwork) { Text("Toggle net") }
            }
        }
    }
}

@Composable
private fun ConflictReviewPanel(
    conflicts: List<ConflictReviewRow>,
    onRetryLocal: (Long) -> Unit,
    onAcceptServer: (Long) -> Unit,
) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Conflict review", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
            conflicts.forEach { conflict ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${conflict.entityType}/${conflict.entityUid} • ${conflict.operation}")
                    Text(conflict.reason ?: "Needs manual review", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onRetryLocal(conflict.changeId) }) { Text("Retry local") }
                        OutlinedButton(onClick = { onAcceptServer(conflict.changeId) }) { Text("Accept server") }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun EntryRow(entry: Entry, onDelete: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(entry.note.ifBlank { entry.type.name }, fontWeight = FontWeight.Bold)
                Text("${entry.type.name.lowercase()} • v${entry.version}", style = MaterialTheme.typography.bodySmall)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = (if (entry.type == EntryType.INCOME) "+" else "-") + "৳${entry.amount}",
                    fontWeight = FontWeight.Bold,
                )
                TextButton(onClick = onDelete) { Text("Delete") }
            }
        }
    }
}

@Composable
private fun ArchitectureNotes() {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Architecture implemented", fontWeight = FontWeight.Bold)
            Text("• UI observes local database Flow first.")
            Text("• Store-like layer controls memory cache, SourceOfTruth read/write, and fetcher refresh.")
            Text("• Writes go local-first and enqueue change_logs/outbox.")
            Text("• SyncEngine pushes pending changes and marks synced/failed/conflict/rebased.")
            Text("• Real Ktor remote API, auth refresh contract, and platform scheduler wrappers are scaffolded.")
            Text("• In-memory sample server models multi-entity sync, idempotency, and version conflicts.")
        }
    }
}

private fun DataOrigin.label(): String = when (this) {
    DataOrigin.MEMORY -> "memory cache"
    DataOrigin.SOURCE_OF_TRUTH -> "local SourceOfTruth"
    DataOrigin.FETCHER -> "remote fetcher"
}
