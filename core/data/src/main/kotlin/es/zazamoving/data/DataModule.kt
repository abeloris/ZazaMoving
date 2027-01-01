package es.zazamoving.data

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import es.zazamoving.core.common.AppInfo
import es.zazamoving.core.transport.TramStop
import es.zazamoving.data.local.StopDao
import es.zazamoving.data.location.DeviceHeading
import es.zazamoving.data.location.DeviceLocation
import es.zazamoving.data.network.JourneyRemoteSource
import es.zazamoving.data.network.SharedLocationResolver
import es.zazamoving.data.network.ZaragozaRemoteSource
import java.io.File
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun updater(@ApplicationContext context: Context, client: OkHttpClient, preferences: AppPreferences, info: AppInfo) =
        AppUpdater(context, client, preferences, info)

    @Provides
    @Singleton
    fun stops(zaragoza: ZaragozaRemoteSource, dao: StopDao, preferences: AppPreferences) =
        StopRepository(zaragoza, dao, preferences)

    @Provides
    @Singleton
    fun arrivals(zaragoza: ZaragozaRemoteSource, stops: StopRepository) =
        ArrivalsRepository(zaragoza, tramStopIds = { stops.stops.first().filterIsInstance<TramStop>().map { it.key.apiId } })

    @Provides
    @Singleton
    fun alerts(@ApplicationContext context: Context, zaragoza: ZaragozaRemoteSource, stops: StopRepository) =
        AlertsRepository(zaragoza, stops, File(context.filesDir, "alerts.json"))

    @Provides
    @Singleton
    fun location(@ApplicationContext context: Context) = DeviceLocation(context)

    @Provides
    @Singleton
    fun heading(@ApplicationContext context: Context) = DeviceHeading(context)

    @Provides
    @Singleton
    fun journeys(client: OkHttpClient, offline: OfflineData, arrivals: ArrivalsRepository, stops: StopRepository) =
        JourneyRemoteSource(client, offline::busNetwork, offline::streets, arrivals, stops::recentBiziStations)

    @Provides
    @Singleton
    fun pois(client: OkHttpClient) = PoiRepository(client)

    @Provides
    @Singleton
    fun sharedLocations(client: OkHttpClient, journeys: JourneyRemoteSource) = SharedLocationResolver(client, journeys)

    @Provides
    @Singleton
    fun lineRoutes(offline: OfflineData, zaragoza: ZaragozaRemoteSource) = LineRouteRepository(offline::busNetwork, zaragoza)
}
