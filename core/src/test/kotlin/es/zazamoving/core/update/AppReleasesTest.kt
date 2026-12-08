package es.zazamoving.core.update

import es.zazamoving.core.Fixtures
import es.zazamoving.core.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppReleasesTest {

    private fun parsed(json: String): AppRelease? = (AppReleases.parse(json) as Outcome.Success).value

    @Test
    fun `lee la version, las novedades y el APK`() {
        val release = parsed(Fixtures.text("github_release.json"))!!
        assertEquals("1.0.6", release.version)
        assertEquals(listOf("Avisos de actualización.", "Arreglos en el mapa."), release.notes)
        assertEquals("https://github.com/ejemplo/ZazaMoving/releases/download/v1.0.6/ZazaMoving-1.0.6.apk", release.apkUrl)
        assertEquals(26_214_400L, release.apkBytes)
    }

    @Test
    fun `sin APK, borrador o prerelease no hay nada que instalar`() {
        assertNull(parsed("""{"tag_name":"v1.0.6","assets":[{"name":"notas.txt","browser_download_url":"https://x/notas.txt"}]}"""))
        assertNull(parsed("""{"tag_name":"v1.0.6","draft":true,"assets":[{"name":"a.apk","browser_download_url":"https://x/a.apk"}]}"""))
        assertNull(parsed("""{"tag_name":"v1.0.6","prerelease":true,"assets":[{"name":"a.apk","browser_download_url":"https://x/a.apk"}]}"""))
        assertNull(parsed("""{"tag_name":"prueba","assets":[{"name":"a.apk","browser_download_url":"https://x/a.apk"}]}"""))
        assertNull(parsed("""{"tag_name":"v1.0.6","assets":[{"name":"a.apk","browser_download_url":"http://x/a.apk"}]}"""))
    }

    @Test
    fun `una respuesta que no es JSON es un fallo`() {
        assertTrue(AppReleases.parse("<html>") is Outcome.Failure)
    }

    @Test
    fun `compara versiones por numeros`() {
        assertTrue(AppReleases.isNewer("1.0.6", "1.0.5"))
        assertTrue(AppReleases.isNewer("v1.0.10", "1.0.9"))
        assertTrue(AppReleases.isNewer("1.1", "1.0.9"))
        assertTrue(AppReleases.isNewer("1.0.6", "1.0.5-pruebas"))
        assertFalse(AppReleases.isNewer("1.0.5", "1.0.5"))
        assertFalse(AppReleases.isNewer("1.0.5", "1.0.5.0"))
        assertFalse(AppReleases.isNewer("1.0.4", "1.0.5"))
        assertFalse(AppReleases.isNewer("raro", "1.0.5"))
    }

    @Test
    fun `solo acepta owner barra repo`() {
        assertTrue(AppReleases.isValidRepo("usuario/ZazaMoving"))
        assertFalse(AppReleases.isValidRepo(""))
        assertFalse(AppReleases.isValidRepo("https://github.com/usuario/ZazaMoving"))
        assertFalse(AppReleases.isValidRepo("usuario/ZazaMoving/releases"))
    }
}
