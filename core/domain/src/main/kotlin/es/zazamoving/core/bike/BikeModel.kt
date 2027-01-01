package es.zazamoving.core.bike

import es.zazamoving.core.streets.StreetGraph

/**
 * El modelo de bici de CoMaps / Organic Maps (libs/routing_common/bicycle_model.cpp
 * y libs/routing/edge_estimator.cpp, Apache-2.0; ver assets/licences), con
 * las reglas para España: sin autovías (trunk) y calles peatonales a paso de
 * bici (8 km/h), aceras para bajarse (2 km/h).
 *
 * Cada vía tiene dos velocidades: la de "preferencia" (weight), que decide
 * por dónde ir, y la real (eta), que da la hora. El carril bici tiene la
 * preferencia más alta (21) y una avenida la más baja (10), aunque en realidad
 * vayan igual de rápido (17-18): por eso la ruta busca el carril bici aunque
 * dé algo de vuelta. Una calle con carril pintado o bicycle=yes vale el 90 %
 * del carril bici.
 */
object BikeModel {
    /** km/h de preferencia y reales, dentro de ciudad (Zaragoza entera lo es). */
    data class Speed(val weight: Double, val eta: Double)

    private val dismount = Speed(2.0, 4.0)
    private val onFootway = Speed(8.0, 10.0)

    /** Velocidades por tipo de vía (bicycle_model.cpp, kDefaultSpeeds, in city; España: NormalPedestrianSpeed). */
    private val speeds: Map<String, Speed> = mapOf(
        "trunk" to Speed(7.0, 17.0),
        "trunk_link" to Speed(6.0, 17.0),
        "primary" to Speed(10.0, 17.0),
        "primary_link" to Speed(8.0, 17.0),
        "secondary" to Speed(13.0, 17.0),
        "secondary_link" to Speed(11.0, 17.0),
        "tertiary" to Speed(14.0, 17.0),
        "tertiary_link" to Speed(13.0, 17.0),
        "unclassified" to Speed(13.0, 17.0),
        "residential" to Speed(12.0, 14.0),
        "service" to Speed(13.0, 15.0),
        "road" to Speed(11.0, 15.0),
        "track" to Speed(8.0, 12.0),
        "path" to Speed(6.0, 10.0),
        "bridleway" to Speed(4.0, 10.0),
        "cycleway" to Speed(21.0, 18.0),
        "living_street" to Speed(12.0, 10.0),
        "steps" to Speed(1.0, 1.0),
        "pedestrian" to onFootway,
        "footway" to dismount,
        "pier" to onFootway,
    )

    /** España (NoTrunk): ni autovías ni sus enlaces; bridleway tampoco (kDefaultOptions). */
    private val forbidden = setOf("trunk", "trunk_link", "bridleway")

    /** bicycle=yes, carril en la calzada…: 0,9 × carril bici. */
    private val yesBicycle = Speed(21.0 * 0.9, 18.0 * 0.9)

    /** Pistas y sendas: de tierra salvo que digan lo contrario. */
    private val unpavedByDefault = setOf("track", "path", "bridleway")
    private const val UNKNOWN_SURFACE = 0
    private const val PAVED_GOOD = 1
    private const val PAVED_BAD = 2

    /** Factor por firme (kBicycleSurface); se queda el menor. */
    private val surfaceFactor = doubleArrayOf(1.0, 1.0, 0.8, 0.9, 0.3)
    private const val NO_CYCLEWAY_FACTOR = 0.95
    private const val UNTAGGED_TRAIL_WEIGHT = 0.6

    /** La preferencia más alta posible, para la estimación de A*. */
    const val MAX_WEIGHT_KMH = 21.0

    /** Velocidad en una vía, o null si en bici no se puede ir por ella. */
    fun speed(highway: String, flags: Int, surface: Int): Speed? {
        if (highway in forbidden || flags and StreetGraph.PRIVATE != 0) return null
        var speed = speeds[highway] ?: return null
        // Cambio respecto a CoMaps: en una pista o senda sin asfaltar, bicycle=yes
        // sólo dice que se puede ir en bici, no que haya carril. Si sube a casi
        // carril bici, las pistas de tierra de los pinares de Venecia ganan al
        // carril bici del Canal para ir a Puerto Venecia.
        val unpavedTrail = highway in unpavedByDefault && surface != PAVED_GOOD && surface != PAVED_BAD
        if (flags and StreetGraph.YES_BICYCLE != 0 && !unpavedTrail) {
            speed = Speed(maxOf(speed.weight, yesBicycle.weight), maxOf(speed.eta, yesBicycle.eta))
        }
        var factor = surfaceFactor.getOrElse(surface) { 1.0 }
        // Cambio respecto a CoMaps: una pista sin firme etiquetado es, en la
        // práctica, de tierra (en Zaragoza, la de los pinares, los sotos, la
        // huerta). Se prefiere sólo si no hay otra cosa; la hora no cambia.
        val weightFactor = if (unpavedTrail && surface == UNKNOWN_SURFACE) UNTAGGED_TRAIL_WEIGHT else 1.0
        if (flags and StreetGraph.NO_CYCLEWAY != 0) factor = minOf(factor, NO_CYCLEWAY_FACTOR)
        return Speed(speed.weight * factor * weightFactor, speed.eta * factor)
    }

    /** Sentido único para bici (BicycleModel::IsOneWay). */
    fun isOneWay(flags: Int): Boolean = when {
        flags and StreetGraph.ONEDIR_BICYCLE != 0 -> true
        flags and StreetGraph.BIDIR_BICYCLE != 0 -> false
        else -> flags and StreetGraph.ONEWAY != 0
    }

    /** Media de la tabla de giros para bici de CoMaps: la de las vías que no están en ella (carril bici, aceras…). */
    private const val DEFAULT_TURN_PENALTY = 0.0728

    /** Segundos por grado al girar de una vía a otra (edge_estimator.cpp, kTurnPenaltyMatrix, VehicleType::Bicycle). */
    private val turnPenalties: Map<String, Double> = mapOf(
        "LIVING_STREET>LIVING_STREET" to 0.07,
        "LIVING_STREET>PRIMARY" to 0.09,
        "LIVING_STREET>PRIMARY_LINK" to 0.09,
        "LIVING_STREET>RESIDENTIAL" to 0.07,
        "LIVING_STREET>SECONDARY" to 0.08,
        "LIVING_STREET>SECONDARY_LINK" to 0.08,
        "LIVING_STREET>SERVICE" to 0.07,
        "LIVING_STREET>TERTIARY" to 0.07,
        "LIVING_STREET>TERTIARY_LINK" to 0.07,
        "LIVING_STREET>TRUNK" to 0.09,
        "LIVING_STREET>TRUNK_LINK" to 0.09,
        "LIVING_STREET>UNCLASSIFIED" to 0.07,
        "PRIMARY>LIVING_STREET" to 0.11,
        "PRIMARY>PRIMARY" to 0.06,
        "PRIMARY>PRIMARY_LINK" to 0.06,
        "PRIMARY>RESIDENTIAL" to 0.1,
        "PRIMARY>SECONDARY" to 0.07,
        "PRIMARY>SECONDARY_LINK" to 0.07,
        "PRIMARY>SERVICE" to 0.1,
        "PRIMARY>TERTIARY" to 0.08,
        "PRIMARY>TERTIARY_LINK" to 0.07,
        "PRIMARY>TRUNK" to 0.04,
        "PRIMARY>TRUNK_LINK" to 0.04,
        "PRIMARY>UNCLASSIFIED" to 0.1,
        "PRIMARY_LINK>LIVING_STREET" to 0.1,
        "PRIMARY_LINK>PRIMARY" to 0.06,
        "PRIMARY_LINK>PRIMARY_LINK" to 0.06,
        "PRIMARY_LINK>RESIDENTIAL" to 0.1,
        "PRIMARY_LINK>SECONDARY" to 0.06,
        "PRIMARY_LINK>SECONDARY_LINK" to 0.06,
        "PRIMARY_LINK>SERVICE" to 0.09,
        "PRIMARY_LINK>TERTIARY" to 0.08,
        "PRIMARY_LINK>TERTIARY_LINK" to 0.08,
        "PRIMARY_LINK>TRUNK" to 0.07,
        "PRIMARY_LINK>TRUNK_LINK" to 0.07,
        "PRIMARY_LINK>UNCLASSIFIED" to 0.1,
        "RESIDENTIAL>LIVING_STREET" to 0.07,
        "RESIDENTIAL>PRIMARY" to 0.09,
        "RESIDENTIAL>PRIMARY_LINK" to 0.09,
        "RESIDENTIAL>RESIDENTIAL" to 0.08,
        "RESIDENTIAL>SECONDARY" to 0.08,
        "RESIDENTIAL>SECONDARY_LINK" to 0.08,
        "RESIDENTIAL>SERVICE" to 0.07,
        "RESIDENTIAL>TERTIARY" to 0.07,
        "RESIDENTIAL>TERTIARY_LINK" to 0.07,
        "RESIDENTIAL>TRUNK" to 0.09,
        "RESIDENTIAL>TRUNK_LINK" to 0.09,
        "RESIDENTIAL>UNCLASSIFIED" to 0.07,
        "SECONDARY>LIVING_STREET" to 0.1,
        "SECONDARY>PRIMARY" to 0.07,
        "SECONDARY>PRIMARY_LINK" to 0.07,
        "SECONDARY>RESIDENTIAL" to 0.1,
        "SECONDARY>SECONDARY" to 0.08,
        "SECONDARY>SECONDARY_LINK" to 0.08,
        "SECONDARY>SERVICE" to 0.08,
        "SECONDARY>TERTIARY" to 0.07,
        "SECONDARY>TERTIARY_LINK" to 0.07,
        "SECONDARY>TRUNK" to 0.07,
        "SECONDARY>TRUNK_LINK" to 0.06,
        "SECONDARY>UNCLASSIFIED" to 0.08,
        "SECONDARY_LINK>LIVING_STREET" to 0.07,
        "SECONDARY_LINK>PRIMARY" to 0.07,
        "SECONDARY_LINK>PRIMARY_LINK" to 0.07,
        "SECONDARY_LINK>RESIDENTIAL" to 0.07,
        "SECONDARY_LINK>SECONDARY" to 0.05,
        "SECONDARY_LINK>SECONDARY_LINK" to 0.05,
        "SECONDARY_LINK>SERVICE" to 0.06,
        "SECONDARY_LINK>TERTIARY" to 0.05,
        "SECONDARY_LINK>TERTIARY_LINK" to 0.05,
        "SECONDARY_LINK>TRUNK" to 0.08,
        "SECONDARY_LINK>TRUNK_LINK" to 0.08,
        "SECONDARY_LINK>UNCLASSIFIED" to 0.06,
        "SERVICE>LIVING_STREET" to 0.07,
        "SERVICE>PRIMARY" to 0.09,
        "SERVICE>PRIMARY_LINK" to 0.09,
        "SERVICE>RESIDENTIAL" to 0.07,
        "SERVICE>SECONDARY" to 0.07,
        "SERVICE>SECONDARY_LINK" to 0.07,
        "SERVICE>SERVICE" to 0.07,
        "SERVICE>TERTIARY" to 0.07,
        "SERVICE>TERTIARY_LINK" to 0.07,
        "SERVICE>TRUNK" to 0.07,
        "SERVICE>TRUNK_LINK" to 0.07,
        "SERVICE>UNCLASSIFIED" to 0.07,
        "TERTIARY>LIVING_STREET" to 0.08,
        "TERTIARY>PRIMARY" to 0.07,
        "TERTIARY>PRIMARY_LINK" to 0.07,
        "TERTIARY>RESIDENTIAL" to 0.08,
        "TERTIARY>SECONDARY" to 0.07,
        "TERTIARY>SECONDARY_LINK" to 0.07,
        "TERTIARY>SERVICE" to 0.07,
        "TERTIARY>TERTIARY" to 0.07,
        "TERTIARY>TERTIARY_LINK" to 0.07,
        "TERTIARY>TRUNK" to 0.07,
        "TERTIARY>TRUNK_LINK" to 0.07,
        "TERTIARY>UNCLASSIFIED" to 0.08,
        "TERTIARY_LINK>LIVING_STREET" to 0.07,
        "TERTIARY_LINK>PRIMARY" to 0.07,
        "TERTIARY_LINK>PRIMARY_LINK" to 0.07,
        "TERTIARY_LINK>RESIDENTIAL" to 0.07,
        "TERTIARY_LINK>SECONDARY" to 0.07,
        "TERTIARY_LINK>SECONDARY_LINK" to 0.07,
        "TERTIARY_LINK>SERVICE" to 0.07,
        "TERTIARY_LINK>TERTIARY" to 0.07,
        "TERTIARY_LINK>TERTIARY_LINK" to 0.07,
        "TERTIARY_LINK>TRUNK" to 0.07,
        "TERTIARY_LINK>TRUNK_LINK" to 0.07,
        "TERTIARY_LINK>UNCLASSIFIED" to 0.07,
        "TRUNK>LIVING_STREET" to 0.1,
        "TRUNK>PRIMARY" to 0.05,
        "TRUNK>PRIMARY_LINK" to 0.03,
        "TRUNK>RESIDENTIAL" to 0.09,
        "TRUNK>SECONDARY" to 0.08,
        "TRUNK>SECONDARY_LINK" to 0.08,
        "TRUNK>SERVICE" to 0.08,
        "TRUNK>TERTIARY" to 0.08,
        "TRUNK>TERTIARY_LINK" to 0.08,
        "TRUNK>TRUNK" to 0.01,
        "TRUNK>TRUNK_LINK" to 0.01,
        "TRUNK>UNCLASSIFIED" to 0.08,
        "TRUNK_LINK>LIVING_STREET" to 0.11,
        "TRUNK_LINK>PRIMARY" to 0.04,
        "TRUNK_LINK>PRIMARY_LINK" to 0.04,
        "TRUNK_LINK>RESIDENTIAL" to 0.1,
        "TRUNK_LINK>SECONDARY" to 0.04,
        "TRUNK_LINK>SECONDARY_LINK" to 0.04,
        "TRUNK_LINK>SERVICE" to 0.07,
        "TRUNK_LINK>TERTIARY" to 0.06,
        "TRUNK_LINK>TERTIARY_LINK" to 0.06,
        "TRUNK_LINK>TRUNK" to 0.07,
        "TRUNK_LINK>TRUNK_LINK" to 0.02,
        "TRUNK_LINK>UNCLASSIFIED" to 0.1,
        "UNCLASSIFIED>LIVING_STREET" to 0.07,
        "UNCLASSIFIED>PRIMARY" to 0.09,
        "UNCLASSIFIED>PRIMARY_LINK" to 0.09,
        "UNCLASSIFIED>RESIDENTIAL" to 0.07,
        "UNCLASSIFIED>SECONDARY" to 0.08,
        "UNCLASSIFIED>SECONDARY_LINK" to 0.08,
        "UNCLASSIFIED>SERVICE" to 0.08,
        "UNCLASSIFIED>TERTIARY" to 0.07,
        "UNCLASSIFIED>TERTIARY_LINK" to 0.07,
        "UNCLASSIFIED>TRUNK" to 0.09,
        "UNCLASSIFIED>TRUNK_LINK" to 0.09,
        "UNCLASSIFIED>UNCLASSIFIED" to 0.08,
    )

    /**
     * Segundos que cuesta girar [angleDegrees] (positivo = a la izquierda) de
     * una vía a otra. Girar a la izquierda cruza el tráfico: cuenta el doble.
     */
    fun turnPenalty(fromHighway: String, toHighway: String, angleDegrees: Double): Double {
        val perDegree = turnPenalties["${fromHighway.uppercase()}>${toHighway.uppercase()}"] ?: DEFAULT_TURN_PENALTY
        val crossesTraffic = angleDegrees > 0
        return kotlin.math.abs(angleDegrees) * perDegree * (if (crossesTraffic) 2.0 else 1.0)
    }
}
