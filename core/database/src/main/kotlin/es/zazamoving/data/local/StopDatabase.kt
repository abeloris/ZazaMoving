package es.zazamoving.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Caché local de paradas. Al cambiar StopEntity se sube [version]: como es una
 * caché, la base se borra y se vuelve a descargar (ver DatabaseModule).
 */
@Database(entities = [StopEntity::class], version = 2, exportSchema = false)
abstract class StopDatabase : RoomDatabase() {
    abstract fun stopDao(): StopDao
}
