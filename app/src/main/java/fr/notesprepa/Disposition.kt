package fr.notesprepa

import android.graphics.RectF

/** Le type d'une note. Le code (0, 1…) est celui écrit dans le fichier. */
enum class TypeNote(val code: Int, val nom: String) {
    PAGES_A4(0, "Pages A4"),
    CONTINU(1, "Défilement continu");

    companion object {
        fun depuisCode(code: Int): TypeNote = entries.firstOrNull { it.code == code } ?: PAGES_A4
    }
}

/**
 * Où se trouvent les feuilles de la note, en mm (x vers la droite, y vers le bas).
 * - Pages A4 : des feuilles de 21 × 29,7 cm empilées, séparées par un petit espace gris.
 *   Il y a toujours une page vide après la dernière page écrite : dès qu'on écrit dessus, une autre apparaît.
 * - Défilement continu : une seule bande de 21 cm de large, qui s'allonge sous le dernier trait.
 *   Sous le dernier trait, on laisse au moins [placeEnBas] mm (au moins un écran, choisi par PageView),
 *   pour pouvoir remonter ce qu'on vient d'écrire tout en haut de l'écran.
 */
object Disposition {
    const val LARGEUR_A4 = 210f
    const val HAUTEUR_A4 = 297f
    const val ECART = 8f                  // espace entre deux pages
    const val PAS = HAUTEUR_A4 + ECART    // du haut d'une page au haut de la suivante
    const val PLACE_MINI = 150f // bande continue : place libre minimale sous le dernier trait

    /** Nombre de pages A4 : la dernière page écrite, plus une page vide. */
    fun nombreDePages(page: Page): Int {
        var derniere = -1
        for (t in page.traits) {
            val centre = (t.haut + t.bas) / 2f
            derniere = maxOf(derniere, Math.floor((centre / PAS).toDouble()).toInt())
        }
        return maxOf(1, derniere + 2)
    }

    private fun hauteurContinu(page: Page, placeEnBas: Float): Float =
        maxOf(HAUTEUR_A4, (page.traits.maxOfOrNull { it.bas } ?: 0f) + maxOf(PLACE_MINI, placeEnBas))

    /** Hauteur totale de la note, en mm. */
    fun hauteur(page: Page, placeEnBas: Float): Float = when (page.type) {
        TypeNote.PAGES_A4 -> {
            val n = nombreDePages(page)
            n * HAUTEUR_A4 + (n - 1) * ECART
        }
        TypeNote.CONTINU -> hauteurContinu(page, placeEnBas)
    }

    /** Les feuilles de la note (rectangles en mm) : une par page A4, ou une seule longue bande. */
    fun feuilles(page: Page, placeEnBas: Float): List<RectF> = when (page.type) {
        TypeNote.PAGES_A4 -> List(nombreDePages(page)) { k ->
            RectF(0f, k * PAS, LARGEUR_A4, k * PAS + HAUTEUR_A4)
        }
        TypeNote.CONTINU -> listOf(RectF(0f, 0f, LARGEUR_A4, hauteurContinu(page, placeEnBas)))
    }
}
