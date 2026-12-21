package com.arcane.localstream.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter

class Converters {
    @TypeConverter fun fromVisibility(v: Visibility): String = v.name
    @TypeConverter fun toVisibility(s: String): Visibility = Visibility.valueOf(s)

    @TypeConverter fun fromDownloadPolicy(v: DownloadPolicy): String = v.name
    @TypeConverter fun toDownloadPolicy(s: String): DownloadPolicy = DownloadPolicy.valueOf(s)

    @TypeConverter fun fromKeyPolicy(v: KeyPolicy): String = v.name
    @TypeConverter fun toKeyPolicy(s: String): KeyPolicy = KeyPolicy.valueOf(s)
}

@Database(
    entities = [
        ShareEntity::class,
        AccessRuleEntity::class,
        ApiKeyEntity::class,
        AuditLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
@androidx.room.TypeConverters(Converters::class)
abstract class LocalStreamDatabase : RoomDatabase() {
    abstract fun dao(): LocalStreamDao

    companion object {
        @Volatile
        private var INSTANCE: LocalStreamDatabase? = null

        fun getInstance(context: Context): LocalStreamDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LocalStreamDatabase::class.java,
                    "local_stream.db"
                ).build().also { INSTANCE = it }
            }
    }
}
