package com.mohamedmontaser.splitease.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [GroupEntity::class, PersonEntity::class, ExpenseEntity::class, ExpenseSplitEntity::class],
    version = 1,
    exportSchema = false
)
abstract class SplitEaseDatabase : RoomDatabase() {
    abstract fun groupDao(): GroupDao
    abstract fun personDao(): PersonDao
    abstract fun expenseDao(): ExpenseDao

    companion object {
        @Volatile
        private var INSTANCE: SplitEaseDatabase? = null

        fun getInstance(context: Context): SplitEaseDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SplitEaseDatabase::class.java,
                    "splitease.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
