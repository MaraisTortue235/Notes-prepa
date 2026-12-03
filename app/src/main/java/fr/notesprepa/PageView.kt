package fr.notesprepa

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderNode
import android.os.Build
import android.view.View
import android.widget.OverScroller
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer

/**
 * La note à l'écran : ses feuilles (pages A4 ou bande continue, voir [Disposition]),
 * leur fond (couleur + carreaux, lignes ou points) et les traits terminés.
 * Le surligneur est dessiné en premier, pour passer sous l'encre.
 * (Les traits en train d'être écrits sont dessinés par une autre vue, posée par-dessus.)
 *
 * Les traits sont rangés en millimètres (« coordonnées de la note »).
 * Une « caméra » décide comment la note apparaît à l'écran :
 * - [zoom] : 1 = taille réelle (100 %), 0,5 = 50 %, 10 = 1 000 % ;
 * - [decalageX], [decalageY] : où se trouve le coin haut-gauche de la note à l'écran, en pixels.
 */
class PageView(context: Context, private val page: Page) : View(context) {

    private val rendu = CanvasStrokeRenderer.create()
    private val crayonMotif = Paint(Paint.ANTI_ALIAS_FLAG)
    private val crayonBord = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = Color.rgb(185, 185, 185)
    }
    private val couleurAutour = Color.rgb(222, 222, 222) // le « bureau » gris autour des feuilles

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

    /** Petite marge grise au-dessus de la première page et sous la dernière. */
    private val marge: Float = context.dp(16f).toFloat()

    /** Où reprendre la lecture à l'ouverture : la hauteur (en mm) de la note en haut de l'écran. */
    var positionDepartMm = 0f
    private var cameraPrete = false

    /** Le zoom pour lequel une feuille de 21 cm remplit exactement la largeur de l'écran. */
    val zoomPleineLargeur: Float
        get() = if (width == 0) 1f else width / (Disposition.LARGEUR_A4 * pixelsParMm)

    /** La hauteur (en mm) de la note qui se trouve en haut de l'écran (sous la petite marge). */
    val hautVisibleMm: Float get() = (marge - decalageY) / (pixelsParMm * zoom)

    /** Défilement continu : place libre sous le dernier trait = la hauteur de l'écran (en mm). */
    private val placeEnBasMm: Float get() = if (height == 0) 0f else height / (pixelsParMm * zoom)

    /** Note → écran : multiplier par (pixels par mm × zoom), puis décaler. */
    private val feuilleVersEcran = Matrix()
    /** Écran → note : le chemin inverse (pour savoir où le stylet touche la note). */
    private val ecranVersFeuille = Matrix()
    private val point = FloatArray(2)

    /** Copie de la matrice écran → note (à donner à la bibliothèque d'encre au début d'un trait). */
    fun matriceEcranVersFeuille(): Matrix = Matrix(ecranVersFeuille)

    /** Convertit un point de l'écran (pixels) en point de la note (mm). */
    fun versFeuille(x: Float, y: Float): FloatArray {
        point[0] = x
        point[1] = y
        ecranVersFeuille.mapPoints(point)
        return floatArrayOf(point[0], point[1])
    }

    /** Le point (x, y) de l'écran est-il sur une feuille (et pas dans le gris autour) ? */
    fun surUneFeuille(x: Float, y: Float): Boolean {
        val p = versFeuille(x, y)
        return Disposition.feuilles(page, placeEnBasMm).any { it.contains(p[0], p[1]) }
    }

    /** Change la caméra (le zoom est borné, et la note ne peut pas partir trop loin). */
    fun regler(nouveauZoom: Float, dx: Float, dy: Float) {
        zoom = nouveauZoom.coerceIn(ZOOM_MIN, ZOOM_MAX)
        decalageX = dx
        decalageY = dy
        borner()
        invalidate()
    }

    /** À appeler quand le contenu change (une page de plus, type de note changé…). */
    fun contenuChange() {
        borner()
        invalidate()
    }

    /** Les positions permises pour le coin de la note : [minX, maxX, minY, maxY]. */
    private fun limites(): FloatArray {
        val echelle = pixelsParMm * zoom
        val l = Disposition.LARGEUR_A4 * echelle
        val h = Disposition.hauteur(page, placeEnBasMm) * echelle
        val r = FloatArray(4)
        // Plus étroite que l'écran : centrée. Plus large : on ne dépasse pas ses bords.
        if (l <= width) { r[0] = (width - l) / 2f; r[1] = r[0] } else { r[0] = width - l; r[1] = 0f }
        // Plus courte que l'écran : collée en haut (rien ne saute quand une page s'ajoute).
        // Plus longue : on s'arrête un peu après le haut et le bas.
        if (h + 2 * marge <= height) { r[2] = marge; r[3] = marge } else { r[2] = height - h - marge; r[3] = marge }
        return r
    }

    private fun borner() {
        if (width == 0 || height == 0) return
        val r = limites()
        decalageX = decalageX.coerceIn(r[0], r[1])
        decalageY = decalageY.coerceIn(r[2], r[3])
        val echelle = pixelsParMm * zoom
        feuilleVersEcran.setScale(echelle, echelle)
        feuilleVersEcran.postTranslate(decalageX, decalageY)
        feuilleVersEcran.invert(ecranVersFeuille)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!cameraPrete) {
            // Ouverture : la page en pleine largeur, à l'endroit où on s'était arrêté.
            cameraPrete = true
            zoom = zoomPleineLargeur.coerceIn(ZOOM_MIN, ZOOM_MAX)
            decalageY = marge - positionDepartMm * pixelsParMm * zoom
        } else if (oldw > 0) {
            // La tablette a tourné : on garde le même endroit en haut de l'écran,
            // et on reste en pleine largeur si on y était.
            val haut = (marge - decalageY) / (pixelsParMm * zoom)
            val ancienneLargeur = oldw / (Disposition.LARGEUR_A4 * pixelsParMm)
            if (Math.abs(zoom - ancienneLargeur) < 0.01f * ancienneLargeur) {
                zoom = zoomPleineLargeur.coerceIn(ZOOM_MIN, ZOOM_MAX)
            }
            decalageY = marge - haut * pixelsParMm * zoom
        }
        borner()
    }

    // ---------- Élan : la note continue de glisser après un mouvement rapide du doigt ----------
    private val elan = OverScroller(context)
    private val pasElan = object : Runnable {
        override fun run() {
            if (!elan.computeScrollOffset()) return
            decalageX = elan.currX.toFloat()
            decalageY = elan.currY.toFloat()
            borner()
            invalidate()
            postOnAnimation(this)
        }
    }

    /** Lance la note avec une vitesse (pixels par seconde). */
    fun lancer(vx: Float, vy: Float) {
        val r = limites()
        elan.fling(
            decalageX.toInt(), decalageY.toInt(), vx.toInt(), vy.toInt(),
            r[0].toInt(), r[1].toInt(), r[2].toInt(), r[3].toInt(),
        )
        removeCallbacks(pasElan)
        postOnAnimation(pasElan)
    }

    fun arreterElan() {
        elan.forceFinished(true)
        removeCallbacks(pasElan)
    }

    // ---------- Gomme ----------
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
        n.setClipToBounds(false) // la note dépasse de l'écran : on garde tout
        val c = n.beginRecording()
        c.concat(feuilleVersEcran)
        dessinerTraits(c, null)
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

    /**
     * Dessine les traits (surligneur dessous).
     * [zone] (en mm) : ne dessiner que les traits qui la touchent (null = tous).
     */
    private fun dessinerTraits(canvas: Canvas, zone: RectF?) {
        val sombre = page.fond.estSombre
        val traits = page.traits
        for (passe in 0..1) {
            for (t in traits) {
                if ((t.outil == Outil.SURLIGNEUR) != (passe == 0)) continue
                if (zone != null && !t.croise(zone.left, zone.top, zone.right, zone.bottom)) continue
                rendu.draw(canvas, if (passe == 0) t.stroke else t.strokePour(sombre), feuilleVersEcran)
            }
        }
    }

    private val ecran = RectF()
    private val visibleMm = RectF()
    private val zoneMm = RectF()
    private val feuilleEcran = RectF()
    private val cheminFeuilles = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val fond = page.fond
        canvas.drawColor(couleurAutour)
        ecran.set(0f, 0f, width.toFloat(), height.toFloat())
        ecranVersFeuille.mapRect(visibleMm, ecran) // la partie de la note visible, en mm

        val n = noeud
        val rapide = apercu && n != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            canvas.isHardwareAccelerated
        if (rapide) cheminFeuilles.reset()

        for (f in Disposition.feuilles(page, placeEnBasMm)) {
            if (!zoneMm.setIntersect(f, visibleMm)) continue // feuille hors de l'écran
            feuilleVersEcran.mapRect(feuilleEcran, f)
            canvas.save()
            canvas.clipRect(feuilleEcran) // rien ne dépasse de la feuille
            canvas.drawColor(fond.couleur)
            dessinerMotif(canvas, fond, feuilleEcran, ecran, fond.espacementMm * pixelsParMm * zoom, crayonMotif)
            if (!rapide) {
                canvas.concat(feuilleVersEcran)
                dessinerTraits(canvas, zoneMm) // seulement les traits visibles sur cette feuille
            }
            canvas.restore()
            canvas.drawRect(feuilleEcran, crayonBord)
            if (rapide) cheminFeuilles.addRect(feuilleEcran, Path.Direction.CW)
        }

        if (rapide && n != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Aperçu : le dessin figé, agrandi de (zoom actuel / zoom au moment où on l'a figé).
            canvas.save()
            canvas.clipPath(cheminFeuilles)
            canvas.translate(decalageX, decalageY)
            canvas.scale(zoom / zoomNoeud, zoom / zoomNoeud)
            canvas.translate(-dxNoeud, -dyNoeud)
            canvas.drawRenderNode(n)
            canvas.restore()
        }

        if (gommeVisible) canvas.drawCircle(gommeX, gommeY, gommeRayon, crayonGomme)
    }
}
