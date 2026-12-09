package co.gapfinder.mobile.domain

import java.time.LocalDateTime

/**
 * Quién puede encontrar al estudiante como candidato de match (Sprint 4, Nicolás Godoy).
 * Los amigos siempre se ven; las opciones cambian lo que ven los demás estudiantes.
 * [wire] es el valor del backend (VisibilityEnum).
 */
enum class Visibility(val wire: String, val title: String, val detail: String) {
    Everyone(
        "EVERYONE",
        "Everyone",
        "Any student with a free gap at the same time can find you as a match.",
    ),
    Career(
        "CAREER",
        "My career and my friends",
        "Only students of your career and your friends can find you as a match.",
    ),
    Friends(
        "FRIENDS",
        "Only my friends",
        "Only your friends can find you. Other students won't see you as a match.",
    );

    companion object {
        /** Lo que no se reconoce (o null) es Everyone, que es lo que el backend asume sin ajuste. */
        fun parse(raw: String?): Visibility = entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) } ?: Everyone
    }
}

/** La visibilidad del estudiante, cuándo la cambió y si el cambio todavía no llega al backend. */
data class VisibilityState(
    val option: Visibility,
    /** Cuándo se hizo el cambio (null si nunca lo cambió: Everyone por defecto). */
    val changedAt: LocalDateTime?,
    /** true mientras el cambio esté guardado solo en el teléfono (sin red o esperando en la cola). */
    val pendingSync: Boolean = false,
)
