package com.kidguard.app.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        LockedAppEntity::class,
        IntruderLogEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class AppLockDatabase : RoomDatabase() {
    abstract fun lockedAppDao(): LockedAppDao
    abstract fun intruderLogDao(): IntruderLogDao

    companion object {
        const val DATABASE_NAME = "vaultguard_applock.db"
    }
}
