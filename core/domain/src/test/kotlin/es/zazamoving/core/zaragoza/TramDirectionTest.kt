package es.zazamoving.core.zaragoza

import es.zazamoving.core.transport.TramDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TramDirectionTest {
    @Test
    fun `impar hacia Mago de Oz, par hacia Avenida de la Academia`() {
        assertEquals(TramDirection.MAGO_DE_OZ, TramDirection.ofPlatform("101"))
        assertEquals(TramDirection.MAGO_DE_OZ, TramDirection.ofPlatform("1311"))
        assertEquals(TramDirection.AVENIDA_ACADEMIA, TramDirection.ofPlatform("1312"))
        assertEquals(TramDirection.AVENIDA_ACADEMIA, TramDirection.ofPlatform("2502"))
        assertNull(TramDirection.ofPlatform("abc"))
    }
}
