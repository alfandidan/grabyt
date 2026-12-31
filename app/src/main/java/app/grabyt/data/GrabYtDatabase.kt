package app.grabyt.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [DownloadItemEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class GrabYtDatabase : RoomDatabase() {
    abstract fun downloadItemDao(): DownloadItemDao

    companion object {
        private const val DB_NAME = "grabyt.db"

        @Volatile
        private var instance: GrabYtDatabase? = null

        fun get(context: Context): GrabYtDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    GrabYtDatabase::class.java,
                    DB_NAME,
                )
                    // Version 1 has no migrations yet. Future versions must add explicit
                    // Migration objects here; destructive fallback is not enabled.
                    .build()
                    .also { instance = it }
            }
    }
}
