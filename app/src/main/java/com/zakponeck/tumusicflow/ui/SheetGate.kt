package com.zakponeck.tumusicflow.ui

/**
 * Compuerta de hojas/diálogos: mientras una hoja se está cerrando (su
 * animación de salida sigue corriendo), ninguna acción encadenada ni
 * apertura nueva se ejecuta; queda en cola y sale en orden cuando el
 * cierre termina. Antes la acción corría en el siguiente frame, con la
 * hoja anterior aún saliendo, y abrir la siguiente encima era la causa
 * de cierres al tocar menús en cadena o muy rápido.
 *
 * Lógica pura sin Android para poder probarla en JVM; SheetMenu y los
 * diálogos solo le avisan «empieza a cerrar» / «ya cerró» y ejecutan lo
 * que devuelve [alTerminarCierre].
 */
class SheetGate {
    private var cerrando = 0
    private val cola = ArrayDeque<() -> Unit>()

    /** ¿Hay alguna hoja/diálogo en pleno cierre? */
    val estaCerrando: Boolean get() = cerrando > 0

    /** Acciones esperando a que termine el cierre (para pruebas/diagnóstico). */
    val enCola: Int get() = cola.size

    /**
     * Pide ejecutar [accion] (abrir otra hoja, navegar, mostrar diálogo).
     * Si nada se está cerrando, devuelve true y el llamador la ejecuta ya;
     * si hay un cierre en curso, la encola y devuelve false.
     */
    fun pedir(accion: () -> Unit): Boolean {
        if (cerrando == 0) return true
        cola.addLast(accion)
        return false
    }

    /**
     * Una hoja/diálogo empieza a cerrarse. [accionAlCerrar] es lo que el
     * usuario tocó dentro de ella: no corre hasta que el cierre termine.
     */
    fun empiezaCierre(accionAlCerrar: (() -> Unit)? = null) {
        cerrando++
        if (accionAlCerrar != null) cola.addLast(accionAlCerrar)
    }

    /**
     * El cierre terminó (animación de salida acabada). Devuelve las
     * acciones encoladas en orden para ejecutarlas ahora, o lista vacía
     * si todavía queda otro cierre en curso.
     */
    fun alTerminarCierre(): List<() -> Unit> {
        if (cerrando > 0) cerrando--
        if (cerrando > 0) return emptyList()
        val listas = cola.toList()
        cola.clear()
        return listas
    }

    /** Olvida lo encolado (p. ej. la actividad se destruyó). */
    fun limpiar() {
        cerrando = 0
        cola.clear()
    }
}

/** Compuerta única de la app: todas las hojas y diálogos comparten cola. */
object CompuertaHojas {
    val gate = SheetGate()

    /** Duración de la animación de salida de la hoja (sheet_out.xml) + margen. */
    const val CIERRE_MS = 220L

    /** Salida de un diálogo clásico (animación por defecto más corta). */
    const val CIERRE_DIALOGO_MS = 180L
}
