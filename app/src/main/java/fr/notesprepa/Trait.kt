package fr.notesprepa

import androidx.ink.brush.Brush
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.StockBrushes
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput

/** Les sortes de traits qu'on peut poser sur la page. Le code (0, 1…) est celui écrit dans le fichier. */
enum class Outil(val code: Int) {
    STYLO(0),
    SURLIGNEUR(1);

    /** La « famille » de pinceau de la bibliothèque d'encre qui correspond à cet outil. */
    val famille: BrushFamily
        get() = when (this) {
            STYLO -> FAMILLE_STYLO
            SURLIGNEUR -> FAMILLE_SURLIGNEUR
        }

    companion object {
        private val FAMILLE_STYLO by lazy { StockBrushes.pressurePen() }
        private val FAMILLE_SURLIGNEUR by lazy { StockBrushes.highlighter() }

        fun depuisCode(code: Int): Outil = entries.firstOrNull { it.code == code } ?: STYLO
    }
}

/**
 * Un trait posé sur la page. Ses points et son épaisseur sont en millimètres de la feuille (depuis la V3.1).
 * - [stroke] : le trait de la bibliothèque d'encre (sa forme, sa couleur, son épaisseur).
 * - [ordre] : sert à garder l'ordre d'écriture (utile pour annuler/rétablir).
 * On garde aussi la liste des points et un rectangle qui entoure le trait,
 * pour savoir vite si la gomme le touche.
 */
class Trait(val stroke: Stroke, val outil: Outil, val ordre: Double) {

    private val xs: FloatArray
    private val ys: FloatArray
    private val demiLargeur: Float = stroke.brush.size / 2f

    // Rectangle qui entoure le trait (épaisseur comprise), en mm.
    val gauche: Float
    val haut: Float
    val droite: Float
    val bas: Float

    init {
        val entrees = stroke.inputs
        val n = entrees.size
        xs = FloatArray(n)
        ys = FloatArray(n)
        val point = StrokeInput()
        var g = Float.MAX_VALUE
        var h = Float.MAX_VALUE
        var d = -Float.MAX_VALUE
        var b = -Float.MAX_VALUE
        for (i in 0 until n) {
            entrees.populate(i, point)
            xs[i] = point.x
            ys[i] = point.y
            g = minOf(g, point.x)
            h = minOf(h, point.y)
            d = maxOf(d, point.x)
            b = maxOf(b, point.y)
        }
        gauche = g - demiLargeur
        haut = h - demiLargeur
        droite = d + demiLargeur
        bas = b + demiLargeur
    }

    // Version « claire » du trait, pour un fond sombre (calculée seulement si besoin).
    private var strokeClair: Stroke? = null

    /** Le trait tel qu'il faut l'afficher : en clair si l'encre est foncée et le fond sombre. */
    fun strokePour(fondSombre: Boolean): Stroke {
        if (!fondSombre || outil != Outil.STYLO) return stroke
        val pinceau = stroke.brush
        val affichee = couleurAffichee(pinceau.colorIntArgb, true)
        if (affichee == pinceau.colorIntArgb) return stroke
        return strokeClair ?: Stroke(
            Brush.createWithColorIntArgb(pinceau.family, affichee, pinceau.size, pinceau.epsilon),
            stroke.inputs,
        ).also { strokeClair = it }
    }

    /**
     * Lasso : le trait est-il dans le polygone [poly] (x0, y0, x1, y1… en mm) ?
     * [partiel] = vrai : il suffit qu'un de ses points soit dedans ; faux : tous ses points doivent l'être.
     */
    fun dansPolygone(poly: FloatArray, partiel: Boolean): Boolean {
        val n = xs.size
        if (n == 0) return false
        for (i in 0 until n) {
            val dedans = pointDansPolygone(xs[i], ys[i], poly)
            if (partiel && dedans) return true
            if (!partiel && !dedans) return false
        }
        return !partiel
    }

    /**
     * Le même trait, déplacé et agrandi par la matrice [m] (en mm).
     * [facteur] : de combien multiplier l'épaisseur (1 = inchangée). Garde le même ordre d'écriture.
     */
    fun transformer(m: android.graphics.Matrix, facteur: Float, nouvelOrdre: Double = ordre): Trait {
        val entrees = stroke.inputs
        val point = StrokeInput()
        val xy = FloatArray(2)
        val lot = MutableStrokeInputBatch()
        for (i in 0 until entrees.size) {
            entrees.populate(i, point)
            xy[0] = point.x
            xy[1] = point.y
            m.mapPoints(xy)
            point.update(
                xy[0], xy[1], point.elapsedTimeMillis, point.toolType, point.strokeUnitLengthCm,
                point.pressure, point.tiltRadians, point.orientationRadians,
            )
            lot.add(point)
        }
        val pinceau = if (facteur == 1f) stroke.brush
        else stroke.brush.copy(size = (stroke.brush.size * facteur).coerceIn(0.02f, 200f))
        return Trait(Stroke(pinceau, lot), outil, nouvelOrdre)
    }

    /**
     * Le même trait avec une autre couleur et/ou une autre épaisseur (null = inchangée).
     * Le surligneur garde sa transparence ; l'épaisseur ne change que pour le stylo.
     */
    fun avecStyle(couleur: Int?, epaisseurMm: Float?): Trait {
        var pinceau = stroke.brush
        if (couleur != null) {
            val alpha = if (outil == Outil.SURLIGNEUR) pinceau.colorIntArgb ushr 24 else 255
            pinceau = pinceau.copyWithColorIntArgb((couleur and 0xFFFFFF) or (alpha shl 24))
        }
        if (epaisseurMm != null && outil == Outil.STYLO) pinceau = pinceau.copy(size = epaisseurMm)
        if (pinceau == stroke.brush) return this
        return Trait(Stroke(pinceau, stroke.inputs), outil, ordre)
    }

    /** Le rectangle qui entoure le trait croise-t-il le rectangle (g, h, d, b) ? (pour ne dessiner que le visible) */
    fun croise(g: Float, h: Float, d: Float, b: Float): Boolean =
        droite >= g && gauche <= d && bas >= h && haut <= b

    /** La gomme (un disque de centre (cx, cy) et de rayon [rayon]) touche-t-elle ce trait ? */
    fun estTouche(cx: Float, cy: Float, rayon: Float): Boolean {
        val n = xs.size
        if (n == 0) return false
        // Test rapide : si la gomme est loin du rectangle, inutile de regarder les points.
        if (cx < gauche - rayon || cx > droite + rayon || cy < haut - rayon || cy > bas + rayon) return false
        val seuil = rayon + demiLargeur
        val seuilCarre = seuil * seuil
        if (n == 1) return distanceCarree(cx, cy, xs[0], ys[0]) <= seuilCarre
        for (i in 0 until n - 1) {
            if (distanceCarreeSegment(cx, cy, xs[i], ys[i], xs[i + 1], ys[i + 1]) <= seuilCarre) return true
        }
        return false
    }

    /**
     * Gomme « zone » : enlève la partie du trait qui est sous la gomme.
     * Renvoie null si la gomme ne touche pas le trait,
     * sinon la liste des morceaux qui restent (vide si tout le trait disparaît).
     */
    fun decouper(cx: Float, cy: Float, rayon: Float): List<Trait>? {
        if (!estTouche(cx, cy, rayon)) return null
        val n = xs.size
        val seuil = rayon + demiLargeur
        val seuilCarre = seuil * seuil

        // On garde les points hors de la gomme, et on coupe le trait là où il passe sous la gomme.
        val morceaux = ArrayList<IntRange>()
        var debut = -1
        for (i in 0 until n) {
            val garde = distanceCarree(cx, cy, xs[i], ys[i]) > seuilCarre
            if (!garde) {
                if (debut >= 0) morceaux.add(debut until i)
                debut = -1
            } else if (debut < 0) {
                debut = i
            } else if (distanceCarreeSegment(cx, cy, xs[i - 1], ys[i - 1], xs[i], ys[i]) <= seuilCarre) {
                // Les deux points sont hors de la gomme, mais le segment entre eux passe dessous.
                morceaux.add(debut until i)
                debut = i
            }
        }
        if (debut >= 0) morceaux.add(debut until n)

        val entrees = stroke.inputs
        val point = StrokeInput()
        return morceaux
            .filter { it.last > it.first } // au moins 2 points, sinon il ne reste qu'une poussière
            .map { plage ->
                val lot = MutableStrokeInputBatch()
                for (i in plage) {
                    entrees.populate(i, point)
                    lot.add(point)
                }
                Trait(Stroke(stroke.brush, lot), outil, ordre)
            }
    }
}

/** Le point (x, y) est-il dans le polygone (x0, y0, x1, y1…) ? (on compte les bords traversés par une demi-droite) */
fun pointDansPolygone(x: Float, y: Float, poly: FloatArray): Boolean {
    val n = poly.size / 2
    if (n < 3) return false
    var dedans = false
    var j = n - 1
    for (i in 0 until n) {
        val xi = poly[2 * i]
        val yi = poly[2 * i + 1]
        val xj = poly[2 * j]
        val yj = poly[2 * j + 1]
        if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) dedans = !dedans
        j = i
    }
    return dedans
}

private fun distanceCarree(ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = bx - ax
    val dy = by - ay
    return dx * dx + dy * dy
}

/** Carré de la distance du point P au segment [AB]. */
private fun distanceCarreeSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = bx - ax
    val dy = by - ay
    val longueurCarree = dx * dx + dy * dy
    var t = if (longueurCarree > 0f) ((px - ax) * dx + (py - ay) * dy) / longueurCarree else 0f
    t = t.coerceIn(0f, 1f)
    return distanceCarree(px, py, ax + t * dx, ay + t * dy)
}
