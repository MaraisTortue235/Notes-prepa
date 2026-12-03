package fr.notesprepa

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderNode
import android.os.Build
import android.view.View
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer

/**
 * La feuille : le fond de la [page] (couleur + carreaux, lignes ou points) et ses traits terminés.
 * Le surligneur est dessiné en premier, pour passer sous l'encre.
 * (Les traits en train d'être écrits sont dessinés par une autre vue, posée par-dessus.)
 *
 * Depuis la V3.1, les traits sont rangés en millimètres (« coordonnées de la feuille »).
 * Une « caméra » décide comment la feuille apparaît à l'écran :
 * - [zoom] : 1 = taille réelle (100 %), 0,5 = 50 %, 10 = 1 000 % ;
 * - [decalageX], [decalageY] : où se trouve le coin haut-gauche de la feuille à l'écran, en pixels.
 * Pour l'instant, la feuille a la taille de l'écran à 100 % (les pages A4 arrivent en V3.2).
 */
class PageView(context: Context, private val page: Page) : View(context) {

    private val rendu = CanvasStrokeRenderer.create()
    private val crayonMotif = Paint(Paint.ANTI_ALIAS_FLAG)
    private val crayonBord = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = Color.rgb(170, 170, 170)
    }
    private val couleurAutour = Color.rgb(214, 214, 214) // le « bureau » gris autour de la feuille

    // Le cercle qui montre où est la gomme (en pixels d'écran).
    private val crayonGomme = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(1.5f).toFloat()
        color = Color.argb(160, 90, 90, 90)
    }
    private var gommeVisible = false
    private var gommeX = 0f
    private var gommeY = 0f
    private var gommeRayon = 0f

    val pixelsParMm: Float = context.calculerPixelsParMm()

    // ---------- Caméra ----------
    var zoom = 1f
        private set
    var decalageX = 0f
        private set
    var decalageY = 0f
        private set

    companion object {
        const val ZOOM_MIN = 0.5f   // 50 %
        const val ZOOM_MAX = 10f    // 1 000 %
    }

    /** Feuille → écran : multiplier par (pixels par mm × zoom), puis décaler. */
    private val feuilleVersEcran = Matrix()
    /** Écran → feuille : le chemin inverse (pour savoir où le stylet touche la feuille). */
    private val ecranVersFeuille = Matrix()
    private val point = FloatArray(2)

    /** Taille de la feuille en mm : celle de l'écran à 100 %. */
    val largeurFeuilleMm: Float get() = width / pixelsParMm
    val hauteurFeuilleMm: Float get() = height / pixelsParMm

    /** Copie de la matrice écran → feuille (à donner à la bibliothèque d'encre au début d'un trait). */
    fun matriceEcranVersFeuille(): Matrix = Matrix(ecranVersFeuille)

    /** Convertit un point de l'écran (pixels) en point de la feuille (mm). */
    fun versFeuille(x: Float, y: Float): FloatArray {
        point[0] = x
        point[1] = y
        ecranVersFeuille.mapPoints(point)
        return floatArrayOf(point[0], point[1])
    }

    /** Le point (x, y) de l'écran est-il sur la feuille ? */
    fun surLaFeuille(x: Float, y: Float): Boolean =
        x >= decalageX && x <= decalageX + width * zoom && y >= decalageY && y <= decalageY + height * zoom

    /** Change la caméra (le zoom est borné, et la feuille ne peut pas sortir de l'écran). */
    fun regler(nouveauZoom: Float, dx: Float, dy: Float) {
        zoom = nouveauZoom.coerceIn(ZOOM_MIN, ZOOM_MAX)
        decalageX = dx
        decalageY = dy
        borner()
        invalidate()
    }

    /**
     * Garde la feuille à une place raisonnable :
     * - plus petite que l'écran (zoom < 100 %) : elle est centrée ;
     * - plus grande : on ne peut pas la faire défiler au-delà de ses bords.
     */
    private fun borner() {
        if (width == 0 || height == 0) return
        val l = width * zoom
        val h = height * zoom
        decalageX = if (l <= width) (width - l) / 2f else decalageX.coerceIn(width - l, 0f)
        decalageY = if (h <= height) (height - h) / 2f else decalageY.coerceIn(height - h, 0f)
        val echelle = pixelsParMm * zoom
        feuilleVersEcran.setScale(echelle, echelle)
        feuilleVersEcran.postTranslate(decalageX, decalageY)
        feuilleVersEcran.invert(ecranVersFeuille)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        borner()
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

    // ---------- Aperçu rapide pendant qu'on zoome ----------
    // Sous Android 14, la bibliothèque d'encre recalcule chaque trait dès que le zoom change :
    // trop lent pour suivre les doigts. Au début du pincement, on enregistre donc une fois
    // le dessin de tous les traits (un « RenderNode », rejoué très vite par la carte graphique),
    // puis on se contente de l'agrandir ou de le rétrécir. Les vrais traits reviennent au lâcher.
    private var apercu = false
    private var noeud: RenderNode? = null
    private var zoomNoeud = 1f
    private var dxNoeud = 0f
    private var dyNoeud = 0f

    /** Début d'un pincement : on fige le dessin des traits. */
    fun debutApercu() {
        if (apercu || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || width == 0) return
        val n = noeud ?: RenderNode("traits").also { noeud = it }
        n.setPosition(0, 0, width, height)
        n.setClipToBounds(false) // la feuille peut dépasser de l'écran : on garde tout
        val c = n.beginRecording()
        c.concat(feuilleVersEcran)
        dessinerTraits(c, false)
        n.endRecording()
        zoomNoeud = zoom
        dxNoeud = decalageX
        dyNoeud = decalageY
        apercu = true
    }

    /** Fin du pincement : on redessine les vrais traits, nets, au nouveau zoom. */
    fun finApercu() {
        if (!apercu) return
        apercu = false
        noeud?.discardDisplayList()
        invalidate()
    }

    /** Dessine les traits (surligneur dessous) ; [seulementVisibles] = sauter ceux hors de l'écran. */
    private fun dessinerTraits(canvas: Canvas, seulementVisibles: Boolean) {
        val coin1 = versFeuille(0f, 0f)
        val coin2 = versFeuille(width.toFloat(), height.toFloat())
        val sombre = page.fond.estSombre
        val traits = page.traits
        for (passe in 0..1) {
            for (t in traits) {
                if ((t.outil == Outil.SURLIGNEUR) != (passe == 0)) continue
                if (seulementVisibles && !t.croise(coin1[0], coin1[1], coin2[0], coin2[1])) continue
                rendu.draw(canvas, if (passe == 0) t.stroke else t.strokePour(sombre), feuilleVersEcran)
            }
        }
    }

    private val feuille = RectF()
    private val ecran = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val fond = page.fond
        canvas.drawColor(couleurAutour)

        feuille.set(decalageX, decalageY, decalageX + width * zoom, decalageY + height * zoom)
        ecran.set(0f, 0f, width.toFloat(), height.toFloat())

        canvas.save()
        canvas.clipRect(feuille) // rien ne dépasse de la feuille
        canvas.drawColor(fond.couleur)
        dessinerMotif(canvas, fond, feuille, ecran, fond.espacementMm * pixelsParMm * zoom, crayonMotif)

        val n = noeud
        if (apercu && n != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && canvas.isHardwareAccelerated) {
            // Aperçu : le dessin figé, agrandi de (zoom actuel / zoom au moment où on l'a figé).
            canvas.translate(decalageX, decalageY)
            canvas.scale(zoom / zoomNoeud, zoom / zoomNoeud)
            canvas.translate(-dxNoeud, -dyNoeud)
            canvas.drawRenderNode(n)
        } else {
            // Normal : on ne dessine que les traits visibles à l'écran.
            canvas.concat(feuilleVersEcran)
            dessinerTraits(canvas, true)
        }
        canvas.restore()

        if (zoom < 1f) canvas.drawRect(feuille, crayonBord)
        if (gommeVisible) canvas.drawCircle(gommeX, gommeY, gommeRayon, crayonGomme)
    }
}
