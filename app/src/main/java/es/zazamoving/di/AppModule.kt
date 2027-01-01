package es.zazamoving.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import es.zazamoving.BuildConfig
import es.zazamoving.core.common.AppInfo
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun appInfo() = AppInfo(
        versionName = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        contact = BuildConfig.CONTACT,
        updatesRepo = BuildConfig.UPDATES_REPO,
        whatsNew = BuildConfig.WHATS_NEW,
        whatsNewHistory = BuildConfig.WHATS_NEW_HISTORY,
    )
}
