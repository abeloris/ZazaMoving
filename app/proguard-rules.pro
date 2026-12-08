# kotlinx.serialization vive en :core y genera sus serializadores en tiempo de
# compilación; las reglas que trae la propia librería bastan.

# PitchUnlock (mapa): inclinación por encima de 60° llamando al motor de
# MapLibre por reflexión. Sin esto, R8 renombra el campo y los métodos y el
# mapa se queda en 60° (sin fallar).
-keepclassmembers class org.maplibre.android.maps.MapLibreMap {
    org.maplibre.android.maps.NativeMap nativeMapView;
}
-keepclassmembers interface org.maplibre.android.maps.NativeMap {
    void setMaxPitch(double);
    void setPitch(double, long);
}
