package es.zazamoving.data.local

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): StopDatabase =
        Room.databaseBuilder(context, StopDatabase::class.java, "stops.db")
            // Es una caché: con otro esquema se borra y se vuelve a descargar.
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides
    fun stopDao(database: StopDatabase): StopDao = database.stopDao()
}
