package fr.notesprepa

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** Une case de couleur ronde (dans la barre ou dans les panneaux). */
class CaseCouleur(context: Context) : View(context) {

    var couleur: Int = Color.BLACK
        set(valeur) { field = valeur; invalidate() }

    var choisie: Boolean = false
        set(valeur) { field = valeur; invalidate() }

    /** Case « aucune » : blanche, barrée d'un trait rouge. */
    var barree: Boolean = false
        set(valeur) { field = valeur; invalidate() }

    private val pinceau = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val rayon = minOf(width, height) / 2f - context.dp(7f)
        // Anneau autour de la case choisie.
        if (choisie) {
            pinceau.style = Paint.Style.STROKE
            pinceau.strokeWidth = context.dp(2f).toFloat()
            pinceau.color = Color.rgb(60, 60, 60)
            canvas.drawCircle(cx, cy, rayon + context.dp(4f), pinceau)
        }
        pinceau.style = Paint.Style.FILL
        pinceau.color = couleur or 0xFF000000.toInt() // toujours opaque à l'affichage
        canvas.drawCircle(cx, cy, rayon, pinceau)
        // Un fin contour pour voir les couleurs très claires (blanc, jaune pâle…).
        pinceau.style = Paint.Style.STROKE
        pinceau.strokeWidth = 1f
        pinceau.color = Color.rgb(200, 200, 200)
        canvas.drawCircle(cx, cy, rayon, pinceau)
        if (barree) {
            pinceau.strokeWidth = context.dp(2f).toFloat()
            pinceau.color = Color.rgb(220, 50, 50)
            val d = rayon * 0.7f
            canvas.drawLine(cx - d, cy + d, cx + d, cy - d, pinceau)
        }
    }
}

/** Une case d'épaisseur préréglée : un trait plus ou moins épais. */
class CaseEpaisseur(context: Context) : View(context) {

    var mm: Float = 0.3f
        set(valeur) { field = valeur; invalidate() }

    var choisie: Boolean = false
        set(valeur) { field = valeur; invalidate() }

    private val pinceau = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val fond = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(214, 228, 255) }
    private val cadre = RectF()

    override fun onDraw(canvas: Canvas) {
        if (choisie) {
            val marge = context.dp(4f).toFloat()
            cadre.set(marge, marge, width - marge, height - marge)
            val coin = context.dp(10f).toFloat()
            canvas.drawRoundRect(cadre, coin, coin, fond)
        }
        // L'épaisseur dessinée grandit avec l'épaisseur réelle (entre 1,5 et 10 dp).
        pinceau.strokeWidth = (mm * 2.5f).coerceIn(1.5f, 10f) * resources.displayMetrics.density
        pinceau.color = Color.rgb(40, 40, 40)
        val marge = context.dp(12f).toFloat()
        canvas.drawLine(marge, height / 2f, width - marge, height / 2f, pinceau)
    }
}
