package fr.notesprepa

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.view.View
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer

/**
 * La feuille : le fond de la [page] (couleur + carreaux, lignes ou points) et ses traits terminés.
 * Le surligneur est dessiné en premier, pour passer sous l'encre.
 * (Les traits en train d'être écrits sont dessinés par une autre vue, posée par-dessus.)
 */
class PageView(context: Context, private val page: Page) : View(context) {

    private val rendu = CanvasStrokeRenderer.create()
    private val identite = Matrix()

    private val crayonMotif = Paint(Paint.ANTI_ALIAS_FLAG)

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

    private val pixelsParMm: Float = context.calculerPixelsParMm()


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
        val fond = page.fond
        canvas.drawColor(fond.couleur)
        dessinerMotif(canvas, fond, width.toFloat(), height.toFloat(), fond.espacementMm * pixelsParMm, crayonMotif)

        val sombre = fond.estSombre
        val traits = page.traits
        for (t in traits) if (t.outil == Outil.SURLIGNEUR) rendu.draw(canvas, t.stroke, identite)
        for (t in traits) if (t.outil != Outil.SURLIGNEUR) rendu.draw(canvas, t.strokePour(sombre), identite)

        if (gommeVisible) canvas.drawCircle(gommeX, gommeY, gommeRayon, crayonGomme)
    }
}
