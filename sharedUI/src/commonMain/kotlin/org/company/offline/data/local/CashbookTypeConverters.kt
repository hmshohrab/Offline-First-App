package org.company.offline.data.local

import androidx.room3.TypeConverter
import org.company.offline.domain.ChangeOperation
import org.company.offline.domain.ChangeStatus
import org.company.offline.domain.EntityType
import org.company.offline.domain.EntryType

class CashbookTypeConverters {
    @TypeConverter
    fun entryTypeToString(value: EntryType): String = value.name

    @TypeConverter
    fun stringToEntryType(value: String): EntryType = EntryType.valueOf(value)

    @TypeConverter
    fun entityTypeToString(value: EntityType): String = value.name

    @TypeConverter
    fun stringToEntityType(value: String): EntityType = EntityType.valueOf(value)

    @TypeConverter
    fun changeOperationToString(value: ChangeOperation): String = value.name

    @TypeConverter
    fun stringToChangeOperation(value: String): ChangeOperation = ChangeOperation.valueOf(value)

    @TypeConverter
    fun changeStatusToString(value: ChangeStatus): String = value.name

    @TypeConverter
    fun stringToChangeStatus(value: String): ChangeStatus = ChangeStatus.valueOf(value)
}
