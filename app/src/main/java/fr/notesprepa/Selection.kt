package fr.notesprepa

import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import androidx.ink.strokes.Stroke

/**
 * Ce que le lasso a attrapé (V4.1a).
 * - [traits] : les traits sélectionnés (ils sont toujours dans la page) ;
 * - [cadre] : le rectangle qui les entoure, en mm ;
 * - [transfo] : le déplacement / agrandissement en cours (pendant qu'on les fait glisser),
 *   appliqué pour de vrai aux traits quand on lâche (voir EditeurActivity).
 * Pour qu'on voie ce qui est sélectionné, chaque trait est doublé d'un liseré cyan
 * (le même trait, un peu plus épais, dessiné dessous), comme dans Samsung Notes.
 */
class Selection(val traits: List<Trait>, epaisseurLisereMm: Float) {

    companion object {
        val CYAN = Color.rgb(0, 190, 225)
    }

    /** Pour savoir très vite si un trait est sélectionné (il ne faut pas le dessiner deux fois). */
    val ensemble: Set<Trait> = traits.toHashSet()

    val cadre = RectF(
        traits.minOf { it.gauche }, traits.minOf { it.haut },
        traits.maxOf { it.droite }, traits.maxOf { it.bas },
    )

    val transfo = Matrix()

    /** Les liserés cyan (calculés une seule fois). */
    val liseres: List<Stroke> = traits.map { t ->
        val pinceau = t.stroke.brush
        Stroke(
            pinceau.copyWithColorIntArgb(CYAN, size = pinceau.size + epaisseurLisereMm),
            t.stroke.inputs,
        )
    }

    /** Le cadre tel qu'il est en ce moment (avec le déplacement en cours), en mm. */
    fun cadreActuel(): RectF = RectF(cadre).also { transfo.mapRect(it) }
}
