package es.zazamoving

import android.content.Context
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import es.zazamoving.data.AlertsRepository
import es.zazamoving.data.AppPreferences
import es.zazamoving.data.AppUpdater
import es.zazamoving.data.ArrivalsRepository
import es.zazamoving.data.ConnectionChecker
import es.zazamoving.data.LineRouteRepository
import es.zazamoving.data.PoiRepository
import es.zazamoving.data.StopRepository
import es.zazamoving.data.location.DeviceHeading
import es.zazamoving.data.location.DeviceLocation
import es.zazamoving.data.network.JourneyRemoteSource
import es.zazamoving.data.network.SharedLocationResolver
import es.zazamoving.data.stops.StopsBoard

/**
 * Acceso a las dependencias de Hilt desde lo que Hilt no crea (widget, receptores,
 * servicio). Las pantallas las reciben inyectadas.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface AppContainer {
    val preferences: AppPreferences
    val updater: AppUpdater
    val stopRepository: StopRepository
    val arrivalsRepository: ArrivalsRepository
    val alertsRepository: AlertsRepository
    val deviceLocation: DeviceLocation
    val deviceHeading: DeviceHeading
    val journeys: JourneyRemoteSource
    val pois: PoiRepository
    val sharedLocations: SharedLocationResolver
    val lineRoutes: LineRouteRepository
    val connections: ConnectionChecker
    val stopsBoard: StopsBoard
}

val Context.appContainer: AppContainer
    get() = EntryPointAccessors.fromApplication(applicationContext, AppContainer::class.java)
