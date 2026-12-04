package fr.notesprepa

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer

/**
 * Les aperçus des notes pour l'écran d'accueil : la première page (ou le haut de la bande continue),
 * format A4, avec son fond et ses traits.
 */
object Vignettes {

    /** Largeur de l'aperçu, en pixels (la hauteur suit le format A4). */
    private const val LARGEUR = 360

    private val rendu by lazy { CanvasStrokeRenderer.create() }

    fun dessiner(traits: List<Trait>, fond: Fond): Bitmap {
        val hauteur = Math.round(LARGEUR * Disposition.HAUTEUR_A4 / Disposition.LARGEUR_A4)
        val image = Bitmap.createBitmap(LARGEUR, hauteur, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val echelle = LARGEUR / Disposition.LARGEUR_A4 // pixels par mm
        val cadre = RectF(0f, 0f, LARGEUR.toFloat(), hauteur.toFloat())

        canvas.drawColor(fond.couleur)
        dessinerMotif(canvas, fond, cadre, cadre, fond.espacementMm * echelle, Paint(Paint.ANTI_ALIAS_FLAG))

        val versImage = Matrix().apply { setScale(echelle, echelle) }
        val sombre = fond.estSombre
        for (passe in 0..1) { // le surligneur d'abord, pour qu'il passe sous l'encre
            for (t in traits) {
                if ((t.outil == Outil.SURLIGNEUR) != (passe == 0)) continue
                if (!t.croise(0f, 0f, Disposition.LARGEUR_A4, Disposition.HAUTEUR_A4)) continue
                rendu.draw(canvas, if (passe == 0) t.stroke else t.strokePour(sombre), versImage)
            }
        }
        return image
    }
}
