package fr.notesprepa

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** Le motif imprimé sur la feuille. Le code (0, 1…) est celui écrit dans le fichier. */
enum class Modele(val code: Int, val nom: String) {
    VIERGE(0, "Vierge"),
    CARREAUX(1, "Carreaux"),
    LIGNES(2, "Lignes"),
    POINTS(3, "Points");

    companion object {
        fun depuisCode(code: Int): Modele = entries.firstOrNull { it.code == code } ?: CARREAUX
    }
}

/**
 * Le fond de la page : son motif, l'écart entre les carreaux (ou lignes, ou points), sa couleur.
 * Par défaut : petits carreaux de 5 mm sur fond blanc.
 */
data class Fond(
    val modele: Modele = Modele.CARREAUX,
    val espacementMm: Float = 5f,
    val couleur: Int = Color.WHITE,
) {
    /** Fond foncé : l'encre noire sera affichée en clair pour rester lisible. */
    val estSombre: Boolean get() = luminance(couleur) < 0.4f

    /** Couleur du quadrillage : discrète, mais toujours visible quelle que soit la couleur du fond. */
    val couleurMotif: Int
        get() = if (estSombre) melanger(couleur, Color.WHITE, 0.22f)
        else melanger(couleur, Color.rgb(70, 110, 170), 0.25f)
}

/** Couleurs de papier prêtes à l'emploi (panneau 📄 et création d'une note). */
val COULEURS_PAPIER = listOf(
    Color.WHITE,                // blanc
    Color.rgb(251, 247, 233),   // papier jaune (comme Goodnotes)
    Color.rgb(236, 236, 236),   // gris clair (comme Samsung Notes)
    Color.rgb(246, 228, 214),   // beige
    Color.rgb(246, 222, 224),   // rose pâle
    Color.rgb(209, 224, 229),   // bleu-gris
    Color.rgb(43, 47, 51),      // ardoise
    Color.BLACK,                // noir
)

/** Couleurs de couverture (comme les carnets de Goodnotes). 0 = pas de couverture. */
val COULEURS_COUVERTURE = listOf(
    Color.rgb(229, 57, 53),     // rouge
    Color.rgb(251, 140, 0),     // orange
    Color.rgb(253, 216, 53),    // jaune
    Color.rgb(67, 160, 71),     // vert
    Color.rgb(30, 136, 229),    // bleu
    Color.rgb(57, 73, 171),     // bleu nuit
    Color.rgb(142, 36, 170),    // violet
    Color.rgb(216, 27, 96),     // rose
    Color.rgb(109, 76, 65),     // marron
    Color.rgb(84, 110, 122),    // gris-bleu
)

/** Clarté d'une couleur, de 0 (noir) à 1 (blanc). */
fun luminance(c: Int): Float =
    (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f

/** Mélange les couleurs a et b (t = 0 : tout a ; t = 1 : tout b). */
fun melanger(a: Int, b: Int, t: Float): Int = Color.rgb(
    (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
    (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
    (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
)

/**
 * La couleur dans laquelle on affiche une encre : sur un fond sombre,
 * une encre très foncée (noir, gris foncé…) est montrée en blanc cassé, comme dans Samsung Notes.
 * La vraie couleur reste celle enregistrée : si on repasse sur un fond clair, elle redevient noire.
 */
fun couleurAffichee(couleur: Int, fondSombre: Boolean): Int {
    if (!fondSombre || luminance(couleur) >= 0.25f) return couleur
    return (couleur and 0xFF000000.toInt()) or 0x00EBEBEB
}

/**
 * Dessine le motif du fond (grille, lignes ou points) sur la feuille.
 * - [feuille] : le rectangle de la feuille à l'écran (il bouge avec le zoom et le défilement) ;
 * - [visible] : la partie de l'écran à dessiner (on ne dessine pas ce qui est hors de l'écran) ;
 * - [pas] : l'écart entre deux lignes, en pixels d'écran.
 */
fun dessinerMotif(canvas: Canvas, fond: Fond, feuille: RectF, visible: RectF, pas: Float, pinceau: Paint) {
    if (pas < 2f) return
    // Partie de la feuille réellement à l'écran.
    val gauche = maxOf(feuille.left, visible.left)
    val haut = maxOf(feuille.top, visible.top)
    val droite = minOf(feuille.right, visible.right)
    val bas = minOf(feuille.bottom, visible.bottom)
    if (gauche >= droite || haut >= bas) return

    // Première ligne visible : la k-ième après le bord de la feuille (k ≥ 1).
    fun premiere(bord: Float, debut: Float): Float =
        bord + pas * maxOf(1f, Math.ceil(((debut - bord) / pas).toDouble()).toFloat())

    pinceau.color = fond.couleurMotif
    pinceau.style = Paint.Style.FILL
    when (fond.modele) {
        Modele.VIERGE -> {}
        Modele.CARREAUX -> {
            pinceau.strokeWidth = 1f
            var x = premiere(feuille.left, gauche)
            while (x < droite) { canvas.drawLine(x, haut, x, bas, pinceau); x += pas }
            var y = premiere(feuille.top, haut)
            while (y < bas) { canvas.drawLine(gauche, y, droite, y, pinceau); y += pas }
        }
        Modele.LIGNES -> {
            pinceau.strokeWidth = 1f
            var y = premiere(feuille.top, haut)
            while (y < bas) { canvas.drawLine(gauche, y, droite, y, pinceau); y += pas }
        }
        Modele.POINTS -> {
            val rayon = maxOf(1.2f, pas * 0.05f)
            var y = premiere(feuille.top, haut)
            while (y < bas) {
                var x = premiere(feuille.left, gauche)
                while (x < droite) { canvas.drawCircle(x, y, rayon, pinceau); x += pas }
                y += pas
            }
        }
    }
}

/** Petite vignette d'un modèle de page (pour le panneau « Page »). */
class VignetteModele(context: Context, val modele: Modele) : View(context) {

    var couleurFond: Int = Color.WHITE
        set(v) { field = v; invalidate() }
    var choisie = false
        set(v) { field = v; invalidate() }

    private val pinceau = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cadre = RectF()

    override fun onDraw(canvas: Canvas) {
        val marge = context.dp(4f).toFloat()
        cadre.set(marge, marge, width - marge, height - marge)
        val fond = Fond(modele, 5f, couleurFond)
        canvas.save()
        canvas.clipRect(cadre)
        canvas.drawColor(couleurFond)
        dessinerMotif(canvas, fond, cadre, cadre, cadre.width() / 8f, pinceau)
        canvas.restore()
        pinceau.style = Paint.Style.STROKE
        pinceau.strokeWidth = context.dp(if (choisie) 3f else 1f).toFloat()
        pinceau.color = if (choisie) Color.rgb(30, 100, 230) else Color.rgb(200, 200, 200)
        canvas.drawRoundRect(cadre, marge, marge, pinceau)
        pinceau.style = Paint.Style.FILL
    }
}
