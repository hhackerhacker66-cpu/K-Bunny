package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SavedPrinterEntity::class,
        PrintJobEntity::class,
        SavedProjectEntity::class,
        PrintPresetEntity::class,
        AutoPrintOrderEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class GopiPrintDatabase : RoomDatabase() {
    abstract fun savedPrinterDao(): SavedPrinterDao
    abstract fun printHistoryDao(): PrintHistoryDao
    abstract fun savedProjectDao(): SavedProjectDao
    abstract fun printPresetDao(): PrintPresetDao
    abstract fun autoPrintOrderDao(): AutoPrintOrderDao

    companion object {
        @Volatile
        private var INSTANCE: GopiPrintDatabase? = null

        fun getInstance(context: Context): GopiPrintDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    GopiPrintDatabase::class.java,
                    "gopi_print_studio.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
