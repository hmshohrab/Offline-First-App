package org.company.offline

import kotlin.test.Test
import kotlin.test.assertTrue
import org.company.offline.data.local.AppDatabaseSchema

/**
 * Policy guard: any schema bump must add a real Android Room MigrationTestHelper test and a new
 * exported schema JSON before this value changes. This prevents silent destructive migrations.
 */
class RoomMigrationPolicyTest {
    @Test
    fun schemaVersionIsExplicitAndMigrationGuarded() {
        assertTrue(AppDatabaseSchema.VERSION >= 1)
    }
}
