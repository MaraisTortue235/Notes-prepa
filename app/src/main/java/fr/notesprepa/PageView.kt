package fr.notesprepa

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.view.View
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke

/**
 * La feuille : un fond blanc à petits carreaux (5 × 5 mm)
 * et les traits déjà terminés.
 * (Les traits en train d'être écrits sont dessinés par une autre vue, posée par-dessus.)
 */
class PageView(context: Context) : View(context) {

    private val traits = ArrayList<Stroke>()
    private val rendu = CanvasStrokeRenderer.create()
    private val identite = Matrix()

    private val crayonGrille = Paint().apply {
        color = Color.rgb(200, 215, 235)
        strokeWidth = 1f
    }

    // 5 mm en pixels, d'après la densité réelle de l'écran (points par pouce ; 1 pouce = 25,4 mm).
    private val pasGrille: Float = run {
        val dpi = resources.displayMetrics.xdpi.takeIf { it > 100f }
            ?: resources.displayMetrics.densityDpi.toFloat()
        dpi / 25.4f * 5f
    }

    init {
        setBackgroundColor(Color.WHITE)
    }

    fun ajouterTraits(nouveaux: Collection<Stroke>) {
        traits.addAll(nouveaux)
        invalidate() // redemande un dessin de la vue
    }

    fun toutEffacer() {
        traits.clear()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val largeur = width.toFloat()
        val hauteur = height.toFloat()

        var x = pasGrille
        while (x < largeur) {
            canvas.drawLine(x, 0f, x, hauteur, crayonGrille)
            x += pasGrille
        }
        var y = pasGrille
        while (y < hauteur) {
            canvas.drawLine(0f, y, largeur, y, crayonGrille)
            y += pasGrille
        }

        for (trait in traits) {
            rendu.draw(canvas, trait, identite)
        }
    }
}
