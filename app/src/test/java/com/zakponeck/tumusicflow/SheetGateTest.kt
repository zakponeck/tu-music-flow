package com.zakponeck.tumusicflow

import com.zakponeck.tumusicflow.ui.SheetGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regresión v1.44.5: ninguna hoja/diálogo abre mientras otro se cierra. */
class SheetGateTest {

    @Test fun sinCierreLaAccionCorreYa() {
        val gate = SheetGate()
        assertTrue(gate.pedir { })
        assertEquals(0, gate.enCola)
    }

    @Test fun accionDeLaHojaEsperaAlFinDelCierre() {
        val gate = SheetGate()
        val orden = mutableListOf<String>()
        gate.empiezaCierre { orden += "siguiente hoja" }
        // Mientras cierra, nada más puede abrir: queda en cola.
        assertFalse(gate.pedir { orden += "otra apertura" })
        assertEquals(emptyList<String>(), orden)
        val listas = gate.alTerminarCierre()
        listas.forEach { it() }
        assertEquals(listOf("siguiente hoja", "otra apertura"), orden)
        assertFalse(gate.estaCerrando)
    }

    @Test fun dosCierresALaVezNoSueltanHastaElUltimo() {
        val gate = SheetGate()
        val orden = mutableListOf<String>()
        gate.empiezaCierre { orden += "a" }
        gate.empiezaCierre { orden += "b" }
        assertTrue(gate.alTerminarCierre().isEmpty())
        assertEquals(emptyList<String>(), orden)
        gate.alTerminarCierre().forEach { it() }
        assertEquals(listOf("a", "b"), orden)
    }

    @Test fun cierreSinAccionTambienBloqueaAperturas() {
        val gate = SheetGate()
        gate.empiezaCierre() // cierre por fuera/asa/Atrás
        assertTrue(gate.estaCerrando)
        assertFalse(gate.pedir { })
        assertEquals(1, gate.enCola)
        gate.alTerminarCierre()
        assertTrue(gate.pedir { })
    }

    @Test fun limpiarOlvidaLaCola() {
        val gate = SheetGate()
        gate.empiezaCierre { }
        gate.limpiar()
        assertFalse(gate.estaCerrando)
        assertEquals(0, gate.enCola)
        assertTrue(gate.pedir { })
    }
}
