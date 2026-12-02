package fr.notesprepa

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.view.View
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer

/**
 * La feuille : un fond blanc à petits carreaux (5 × 5 mm) et les traits terminés de la [page].
 * Le surligneur est dessiné en premier, pour passer sous l'encre.
 * (Les traits en train d'être écrits sont dessinés par une autre vue, posée par-dessus.)
 */
class PageView(context: Context, private val page: Page) : View(context) {

    private val rendu = CanvasStrokeRenderer.create()
    private val identite = Matrix()

    private val crayonGrille = Paint().apply {
        color = Color.rgb(200, 215, 235)
        strokeWidth = 1f
    }

    // Le cercle qui montre où est la gomme.
    private val crayonGomme = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(1.5f).toFloat()
        color = Color.argb(160, 90, 90, 90)
    }
    private var gommeVisible = false
    private var gommeX = 0f
    private var gommeY = 0f
    private var gommeRayon = 0f

    private val pasGrille: Float = context.calculerPixelsParMm() * 5f

    init {
        setBackgroundColor(Color.WHITE)
    }

    fun montrerGomme(x: Float, y: Float, rayon: Float) {
        gommeVisible = true
        gommeX = x
        gommeY = y
        gommeRayon = rayon
        invalidate()
    }

    fun cacherGomme() {
        gommeVisible = false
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

        val traits = page.traits
        for (t in traits) if (t.outil == Outil.SURLIGNEUR) rendu.draw(canvas, t.stroke, identite)
        for (t in traits) if (t.outil != Outil.SURLIGNEUR) rendu.draw(canvas, t.stroke, identite)

        if (gommeVisible) canvas.drawCircle(gommeX, gommeY, gommeRayon, crayonGomme)
    }
}
