package org.company.offline.data.repository

import kotlinx.coroutines.flow.Flow
import org.company.offline.data.local.CashbookDashboard
import org.company.offline.data.local.ObservableCashbookDatabase

class DashboardRepository(private val database: ObservableCashbookDatabase) {
    fun observeDashboard(bookUid: String): Flow<CashbookDashboard> = database.observeDashboard(bookUid)
}
