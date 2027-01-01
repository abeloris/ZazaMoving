package es.zazamoving.core.ui.places

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import es.zazamoving.core.places.SavedPlace
import es.zazamoving.core.ui.R
import es.zazamoving.core.designsystem.R as DR

/**
 * Iconos para las ubicaciones guardadas y sus carpetas, en el orden del
 * selector: básicos, deporte, ocio y el resto por temas. [key] es lo que se
 * guarda en DataStore: no cambiarlo. Salvo los básicos, son de Material Icons
 * (Apache 2.0), convertidos de sus SVG (paquete npm @material-design-icons/svg).
 */
enum class PlaceIcon(val key: String, @DrawableRes val drawable: Int, @StringRes val label: Int) {
    BOOKMARK(SavedPlace.DEFAULT_ICON, DR.drawable.ic_bookmark, R.string.icon_bookmark),
    HOME("home", DR.drawable.ic_place_home, R.string.icon_home),
    WORK("work", DR.drawable.ic_place_work, R.string.icon_work),
    SCHOOL("school", DR.drawable.ic_place_school, R.string.icon_school),
    SHOPPING("shopping", DR.drawable.ic_place_shopping, R.string.icon_shopping),
    RESTAURANT("restaurant", DR.drawable.ic_place_restaurant, R.string.icon_restaurant),
    FITNESS("fitness", DR.drawable.ic_place_fitness, R.string.icon_fitness),
    HEART("heart", DR.drawable.ic_place_heart, R.string.icon_heart),
    HOSPITAL("hospital", DR.drawable.ic_place_hospital, R.string.icon_hospital),
    STAR("star", DR.drawable.ic_star, R.string.icon_star),

    // Deporte
    SOCCER("sports_soccer", DR.drawable.ic_place_sports_soccer, R.string.icon_sports_soccer),
    BASKETBALL("sports_basketball", DR.drawable.ic_place_sports_basketball, R.string.icon_sports_basketball),
    TENNIS("sports_tennis", DR.drawable.ic_place_sports_tennis, R.string.icon_sports_tennis),
    VOLLEYBALL("sports_volleyball", DR.drawable.ic_place_sports_volleyball, R.string.icon_sports_volleyball),
    HANDBALL("sports_handball", DR.drawable.ic_place_sports_handball, R.string.icon_sports_handball),
    RUN("directions_run", DR.drawable.ic_place_directions_run, R.string.icon_directions_run),
    CYCLING("pedal_bike", DR.drawable.ic_place_pedal_bike, R.string.icon_pedal_bike),
    HIKING("hiking", DR.drawable.ic_place_hiking, R.string.icon_hiking),
    SKATE("skateboarding", DR.drawable.ic_place_skateboarding, R.string.icon_skateboarding),
    GYMNASTICS("sports_gymnastics", DR.drawable.ic_place_sports_gymnastics, R.string.icon_sports_gymnastics),
    STADIUM("stadium", DR.drawable.ic_place_stadium, R.string.icon_stadium),

    // Ocio
    PARK("park", DR.drawable.ic_place_park, R.string.icon_park),
    CAFE("local_cafe", DR.drawable.ic_place_local_cafe, R.string.icon_local_cafe),
    BAR("local_bar", DR.drawable.ic_place_local_bar, R.string.icon_local_bar),
    PIZZA("local_pizza", DR.drawable.ic_place_local_pizza, R.string.icon_local_pizza),
    NIGHTLIFE("nightlife", DR.drawable.ic_place_nightlife, R.string.icon_nightlife),
    MOVIE("movie", DR.drawable.ic_place_movie, R.string.icon_movie),
    THEATER("theater_comedy", DR.drawable.ic_place_theater_comedy, R.string.icon_theater_comedy),
    MUSIC("music_note", DR.drawable.ic_place_music_note, R.string.icon_music_note),
    MUSEUM("museum", DR.drawable.ic_place_museum, R.string.icon_museum),
    BOOK("menu_book", DR.drawable.ic_place_menu_book, R.string.icon_menu_book),
    GAMES("sports_esports", DR.drawable.ic_place_sports_esports, R.string.icon_sports_esports),
    CELEBRATION("celebration", DR.drawable.ic_place_celebration, R.string.icon_celebration),
    FESTIVAL("festival", DR.drawable.ic_place_festival, R.string.icon_festival),
    ATTRACTIONS("attractions", DR.drawable.ic_place_attractions, R.string.icon_attractions),
    CASINO("casino", DR.drawable.ic_place_casino, R.string.icon_casino),
    BEACH("beach_access", DR.drawable.ic_place_beach_access, R.string.icon_beach_access),

    // Casa y personas
    HOUSE("house", DR.drawable.ic_place_house, R.string.icon_house),
    APARTMENT("apartment", DR.drawable.ic_place_apartment, R.string.icon_apartment),
    COTTAGE("cottage", DR.drawable.ic_place_cottage, R.string.icon_cottage),
    CABIN("cabin", DR.drawable.ic_place_cabin, R.string.icon_cabin),
    FAMILY_RESTROOM("family_restroom", DR.drawable.ic_place_family_restroom, R.string.icon_family_restroom),
    PERSON("person", DR.drawable.ic_place_person, R.string.icon_person),
    GROUPS("groups", DR.drawable.ic_place_groups, R.string.icon_groups),
    ELDERLY("elderly", DR.drawable.ic_place_elderly, R.string.icon_elderly),
    CHILD_CARE("child_care", DR.drawable.ic_place_child_care, R.string.icon_child_care),
    CHILD_FRIENDLY("child_friendly", DR.drawable.ic_place_child_friendly, R.string.icon_child_friendly),
    PETS("pets", DR.drawable.ic_place_pets, R.string.icon_pets),
    VOLUNTEER_ACTIVISM("volunteer_activism", DR.drawable.ic_place_volunteer_activism, R.string.icon_volunteer_activism),

    // Trabajo y estudio
    BUSINESS("business", DR.drawable.ic_place_business, R.string.icon_business),
    BUSINESS_CENTER("business_center", DR.drawable.ic_place_business_center, R.string.icon_business_center),
    COMPUTER("computer", DR.drawable.ic_place_computer, R.string.icon_computer),
    CODE("code", DR.drawable.ic_place_code, R.string.icon_code),
    SCIENCE("science", DR.drawable.ic_place_science, R.string.icon_science),
    LOCAL_LIBRARY("local_library", DR.drawable.ic_place_local_library, R.string.icon_local_library),
    DRAW("draw", DR.drawable.ic_place_draw, R.string.icon_draw),
    ENGINEERING("engineering", DR.drawable.ic_place_engineering, R.string.icon_engineering),
    CONSTRUCTION("construction", DR.drawable.ic_place_construction, R.string.icon_construction),
    FACTORY("factory", DR.drawable.ic_place_factory, R.string.icon_factory),
    AGRICULTURE("agriculture", DR.drawable.ic_place_agriculture, R.string.icon_agriculture),

    // Servicios
    ACCOUNT_BALANCE("account_balance", DR.drawable.ic_place_account_balance, R.string.icon_account_balance),
    LOCAL_ATM("local_atm", DR.drawable.ic_place_local_atm, R.string.icon_local_atm),
    LOCAL_POST_OFFICE("local_post_office", DR.drawable.ic_place_local_post_office, R.string.icon_local_post_office),
    LOCAL_POLICE("local_police", DR.drawable.ic_place_local_police, R.string.icon_local_police),
    LOCAL_FIRE_DEPARTMENT("local_fire_department", DR.drawable.ic_place_local_fire_department, R.string.icon_local_fire_department),
    GAVEL("gavel", DR.drawable.ic_place_gavel, R.string.icon_gavel),
    LOCAL_LAUNDRY_SERVICE("local_laundry_service", DR.drawable.ic_place_local_laundry_service, R.string.icon_local_laundry_service),
    CONTENT_CUT("content_cut", DR.drawable.ic_place_content_cut, R.string.icon_content_cut),
    BUILD("build", DR.drawable.ic_place_build, R.string.icon_build),
    LOCAL_GAS_STATION("local_gas_station", DR.drawable.ic_place_local_gas_station, R.string.icon_local_gas_station),
    LOCAL_PARKING("local_parking", DR.drawable.ic_place_local_parking, R.string.icon_local_parking),
    EV_STATION("ev_station", DR.drawable.ic_place_ev_station, R.string.icon_ev_station),
    WC("wc", DR.drawable.ic_place_wc, R.string.icon_wc),
    WIFI("wifi", DR.drawable.ic_place_wifi, R.string.icon_wifi),
    CHURCH("church", DR.drawable.ic_place_church, R.string.icon_church),
    MOSQUE("mosque", DR.drawable.ic_place_mosque, R.string.icon_mosque),
    SYNAGOGUE("synagogue", DR.drawable.ic_place_synagogue, R.string.icon_synagogue),

    // Transporte
    DIRECTIONS_BUS("directions_bus", DR.drawable.ic_place_directions_bus, R.string.icon_directions_bus),
    TRAM("tram", DR.drawable.ic_place_tram, R.string.icon_tram),
    TRAIN("train", DR.drawable.ic_place_train, R.string.icon_train),
    SUBWAY("subway", DR.drawable.ic_place_subway, R.string.icon_subway),
    LOCAL_TAXI("local_taxi", DR.drawable.ic_place_local_taxi, R.string.icon_local_taxi),
    DIRECTIONS_CAR("directions_car", DR.drawable.ic_place_directions_car, R.string.icon_directions_car),
    TWO_WHEELER("two_wheeler", DR.drawable.ic_place_two_wheeler, R.string.icon_two_wheeler),
    ELECTRIC_SCOOTER("electric_scooter", DR.drawable.ic_place_electric_scooter, R.string.icon_electric_scooter),
    DIRECTIONS_WALK("directions_walk", DR.drawable.ic_place_directions_walk, R.string.icon_directions_walk),
    FLIGHT("flight", DR.drawable.ic_place_flight, R.string.icon_flight),
    DIRECTIONS_BOAT("directions_boat", DR.drawable.ic_place_directions_boat, R.string.icon_directions_boat),

    // Comida y compras
    LOCAL_GROCERY_STORE("local_grocery_store", DR.drawable.ic_place_local_grocery_store, R.string.icon_local_grocery_store),
    STOREFRONT("storefront", DR.drawable.ic_place_storefront, R.string.icon_storefront),
    LOCAL_MALL("local_mall", DR.drawable.ic_place_local_mall, R.string.icon_local_mall),
    CHECKROOM("checkroom", DR.drawable.ic_place_checkroom, R.string.icon_checkroom),
    BAKERY_DINING("bakery_dining", DR.drawable.ic_place_bakery_dining, R.string.icon_bakery_dining),
    LUNCH_DINING("lunch_dining", DR.drawable.ic_place_lunch_dining, R.string.icon_lunch_dining),
    FASTFOOD("fastfood", DR.drawable.ic_place_fastfood, R.string.icon_fastfood),
    RAMEN_DINING("ramen_dining", DR.drawable.ic_place_ramen_dining, R.string.icon_ramen_dining),
    KEBAB_DINING("kebab_dining", DR.drawable.ic_place_kebab_dining, R.string.icon_kebab_dining),
    ICECREAM("icecream", DR.drawable.ic_place_icecream, R.string.icon_icecream),
    CAKE("cake", DR.drawable.ic_place_cake, R.string.icon_cake),
    EGG("egg", DR.drawable.ic_place_egg, R.string.icon_egg),
    WINE_BAR("wine_bar", DR.drawable.ic_place_wine_bar, R.string.icon_wine_bar),
    SPORTS_BAR("sports_bar", DR.drawable.ic_place_sports_bar, R.string.icon_sports_bar),
    LIQUOR("liquor", DR.drawable.ic_place_liquor, R.string.icon_liquor),

    // Salud
    MEDICAL_SERVICES("medical_services", DR.drawable.ic_place_medical_services, R.string.icon_medical_services),
    LOCAL_PHARMACY("local_pharmacy", DR.drawable.ic_place_local_pharmacy, R.string.icon_local_pharmacy),
    VACCINES("vaccines", DR.drawable.ic_place_vaccines, R.string.icon_vaccines),
    HEALING("healing", DR.drawable.ic_place_healing, R.string.icon_healing),
    PSYCHOLOGY("psychology", DR.drawable.ic_place_psychology, R.string.icon_psychology),
    SPA("spa", DR.drawable.ic_place_spa, R.string.icon_spa),
    SELF_IMPROVEMENT("self_improvement", DR.drawable.ic_place_self_improvement, R.string.icon_self_improvement),

    // Más deporte
    POOL("pool", DR.drawable.ic_place_pool, R.string.icon_pool),
    SPORTS_MARTIAL_ARTS("sports_martial_arts", DR.drawable.ic_place_sports_martial_arts, R.string.icon_sports_martial_arts),
    SPORTS_GOLF("sports_golf", DR.drawable.ic_place_sports_golf, R.string.icon_sports_golf),
    SPORTS_MOTORSPORTS("sports_motorsports", DR.drawable.ic_place_sports_motorsports, R.string.icon_sports_motorsports),
    SPORTS_RUGBY("sports_rugby", DR.drawable.ic_place_sports_rugby, R.string.icon_sports_rugby),
    SPORTS_BASEBALL("sports_baseball", DR.drawable.ic_place_sports_baseball, R.string.icon_sports_baseball),
    ICE_SKATING("ice_skating", DR.drawable.ic_place_ice_skating, R.string.icon_ice_skating),
    DOWNHILL_SKIING("downhill_skiing", DR.drawable.ic_place_downhill_skiing, R.string.icon_downhill_skiing),
    KAYAKING("kayaking", DR.drawable.ic_place_kayaking, R.string.icon_kayaking),
    SURFING("surfing", DR.drawable.ic_place_surfing, R.string.icon_surfing),
    ROWING("rowing", DR.drawable.ic_place_rowing, R.string.icon_rowing),
    EMOJI_EVENTS("emoji_events", DR.drawable.ic_place_emoji_events, R.string.icon_emoji_events),

    // Naturaleza
    FOREST("forest", DR.drawable.ic_place_forest, R.string.icon_forest),
    NATURE_PEOPLE("nature_people", DR.drawable.ic_place_nature_people, R.string.icon_nature_people),
    LOCAL_FLORIST("local_florist", DR.drawable.ic_place_local_florist, R.string.icon_local_florist),
    YARD("yard", DR.drawable.ic_place_yard, R.string.icon_yard),
    WATER("water", DR.drawable.ic_place_water, R.string.icon_water),
    TERRAIN("terrain", DR.drawable.ic_place_terrain, R.string.icon_terrain),
    LANDSCAPE("landscape", DR.drawable.ic_place_landscape, R.string.icon_landscape),
    WB_SUNNY("wb_sunny", DR.drawable.ic_place_wb_sunny, R.string.icon_wb_sunny),

    // Más ocio
    PHOTO_CAMERA("photo_camera", DR.drawable.ic_place_photo_camera, R.string.icon_photo_camera),
    PALETTE("palette", DR.drawable.ic_place_palette, R.string.icon_palette),
    PIANO("piano", DR.drawable.ic_place_piano, R.string.icon_piano),
    MIC("mic", DR.drawable.ic_place_mic, R.string.icon_mic),
    HEADPHONES("headphones", DR.drawable.ic_place_headphones, R.string.icon_headphones),
    THEATERS("theaters", DR.drawable.ic_place_theaters, R.string.icon_theaters),
    LOCAL_ACTIVITY("local_activity", DR.drawable.ic_place_local_activity, R.string.icon_local_activity),
    TOYS("toys", DR.drawable.ic_place_toys, R.string.icon_toys),
    CASTLE("castle", DR.drawable.ic_place_castle, R.string.icon_castle),
    TEMPLE_BUDDHIST("temple_buddhist", DR.drawable.ic_place_temple_buddhist, R.string.icon_temple_buddhist),

    // Otros
    FLAG("flag", DR.drawable.ic_place_flag, R.string.icon_flag),
    PUSH_PIN("push_pin", DR.drawable.ic_place_push_pin, R.string.icon_push_pin),
    PLACE("place", DR.drawable.ic_place_place, R.string.icon_place),
    LIGHTBULB("lightbulb", DR.drawable.ic_place_lightbulb, R.string.icon_lightbulb),
    SAVINGS("savings", DR.drawable.ic_place_savings, R.string.icon_savings),
    DIAMOND("diamond", DR.drawable.ic_place_diamond, R.string.icon_diamond),
    BOLT("bolt", DR.drawable.ic_place_bolt, R.string.icon_bolt),
    PUBLIC("public", DR.drawable.ic_place_public, R.string.icon_public),
    ;

    companion object {
        fun of(key: String): PlaceIcon = entries.firstOrNull { it.key == key } ?: BOOKMARK

        /** Icono de una carpeta: el elegido, o el de carpeta si no hay. */
        @DrawableRes
        fun folderDrawable(key: String?): Int =
            entries.firstOrNull { it.key == key }?.drawable ?: DR.drawable.ic_folder

        /** Apartados del selector: título y primer icono de cada uno (van en el orden del enum). */
        val sections: List<Pair<Int, PlaceIcon>> = listOf(
            R.string.icons_basic to BOOKMARK,
            R.string.icons_sport to SOCCER,
            R.string.icons_leisure to PARK,
            R.string.icons_home to HOUSE,
            R.string.icons_work to BUSINESS,
            R.string.icons_services to ACCOUNT_BALANCE,
            R.string.icons_transport to DIRECTIONS_BUS,
            R.string.icons_food to LOCAL_GROCERY_STORE,
            R.string.icons_health to MEDICAL_SERVICES,
            R.string.icons_more_sport to POOL,
            R.string.icons_nature to FOREST,
            R.string.icons_more_leisure to PHOTO_CAMERA,
            R.string.icons_other to FLAG,
        )
    }
}
