package es.zazamoving.data.network

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import es.zazamoving.core.common.AppInfo
import java.io.File
import javax.inject.Singleton
import okhttp3.Cache
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    // Caché HTTP pequeña: sólo guarda lo que el servidor permite (el RSS de Avanza, con ETag).
    private const val HTTP_CACHE_BYTES = 4L * 1024 * 1024

    @Provides
    @Singleton
    fun httpClient(@ApplicationContext context: Context, info: AppInfo): OkHttpClient =
        zazaHttpClient(info.userAgent, Cache(File(context.cacheDir, "http"), HTTP_CACHE_BYTES))

    @Provides
    @Singleton
    fun zaragoza(client: OkHttpClient): ZaragozaRemoteSource = ZaragozaRemoteSource(client)
}
