package fr.notesprepa

import android.graphics.Matrix
import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * V4.2a — Formes auto-redressées.
 *
 * On trace une forme à main levée puis on garde le stylet immobile 0,5 s :
 * [reconnaitreForme] regarde les points du trait (en mm) et, s'il reconnaît une forme,
 * renvoie une [Forme] bien droite (droite, flèche, cercle, ellipse, rectangle, triangle,
 * polygone, arc, ligne brisée ou courbe lissée). Sinon il renvoie null et le trait reste tel quel.
 *
 * Tant que le stylet reste posé, la forme suit le stylet ([Forme.matricePour]) :
 * on l'agrandit et on la tourne autour de son « ancre » (le début pour une forme ouverte,
 * le centre pour une forme fermée).
 */
enum class TypeForme(val ferme: Boolean, val estDroite: Boolean = false) {
    DROITE(false, true), FLECHE(false, true), CERCLE(true), ELLIPSE(true), RECTANGLE(true),
    TRIANGLE(true), POLYGONE(true), ARC(false), BRISEE(false), COURBE(false)
}

/**
 * Une forme redressée : ses points (x0, y0, x1, y1… en mm, assez serrés pour que le lasso
 * et la gomme la trouvent), son ancre, et [refX], [refY] = la position du stylet au moment du redressement.
 */
class Forme(
    val type: TypeForme,
    val points: FloatArray,
    val ancreX: Float,
    val ancreY: Float,
    val refX: Float,
    val refY: Float,
    /** Pour une droite ou une flèche : la direction de la hampe (en radians). */
    val direction: Float = 0f,
) {
    /** La transformation à appliquer quand le stylet est en (x, y) mm : agrandir + tourner autour de l'ancre. */
    fun matricePour(x: Float, y: Float): Matrix {
        val m = Matrix()
        val rx = refX - ancreX
        val ry = refY - ancreY
        val lr = hypot(rx, ry)
        val qx = x - ancreX
        val qy = y - ancreY
        val lq = hypot(qx, qy)
        if (lr < 0.5f || lq < 0.2f) return m
        val echelle = (lq / lr).coerceIn(0.05f, 20f)
        var angle = angleNormal(atan2(qy, qx) - atan2(ry, rx))
        if (type.estDroite) {
            // Aimant : la droite se met horizontale ou verticale à moins de 3°.
            val dir = direction + angle
            val quart = (PI / 2).toFloat()
            val cale = (dir / quart).roundToInt() * quart
            if (abs(angleNormal(dir - cale)) < radians(3f)) angle += angleNormal(cale - dir)
        } else if (abs(angle) < radians(6f)) {
            angle = 0f // un petit mouvement de la main ne fait pas tourner la forme
        }
        m.setScale(echelle, echelle, ancreX, ancreY)
        m.postRotate(degres(angle), ancreX, ancreY)
        return m
    }

    /**
     * Le trait de la forme, avec le pinceau [pinceau] et la transformation [m] (null = aucune).
     * [pression] : la pression moyenne du trait d'origine (0–1), pour garder la même épaisseur.
     */
    fun trait(pinceau: Brush, m: Matrix?, pression: Float): Stroke {
        val pts = points.copyOf()
        m?.mapPoints(pts)
        val lot = MutableStrokeInputBatch()
        var temps = 0f
        for (i in 0 until pts.size / 2) {
            if (i > 0) temps += hypot(pts[2 * i] - pts[2 * i - 2], pts[2 * i + 1] - pts[2 * i - 1]) * 3f
            lot.add(
                InputToolType.STYLUS, pts[2 * i], pts[2 * i + 1], temps.toLong(),
                0.1f, pression.coerceIn(0.05f, 1f), StrokeInput.NO_TILT, StrokeInput.NO_ORIENTATION,
            )
        }
        return Stroke(pinceau, lot)
    }
}

// ======================= Reconnaissance =======================

private class P(val x: Float, val y: Float)

private fun d(a: P, b: P) = hypot(b.x - a.x, b.y - a.y)
private fun radians(deg: Float) = (deg * PI / 180.0).toFloat()
private fun degres(rad: Float) = (rad * 180.0 / PI).toFloat()

/** Ramène un angle entre -π et π. */
private fun angleNormal(a: Float): Float {
    var r = a
    val tour = (2 * PI).toFloat()
    while (r > PI) r -= tour
    while (r < -PI) r += tour
    return r
}

private fun distSegment(p: P, a: P, b: P): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val l2 = dx * dx + dy * dy
    val t = if (l2 == 0f) 0f else (((p.x - a.x) * dx + (p.y - a.y) * dy) / l2).coerceIn(0f, 1f)
    return hypot(p.x - a.x - t * dx, p.y - a.y - t * dy)
}

/** Angle (en degrés) au sommet b du chemin a → b → c (180 = tout droit). */
private fun angleEn(a: P, b: P, c: P): Float {
    val ux = a.x - b.x; val uy = a.y - b.y
    val vx = c.x - b.x; val vy = c.y - b.y
    val n = hypot(ux, uy) * hypot(vx, vy)
    if (n == 0f) return 180f
    return degres(acos(((ux * vx + uy * vy) / n).coerceIn(-1f, 1f)))
}

/** Des points régulièrement espacés de [pas] mm le long du trait. */
private fun reechantillonner(pts: List<P>, pas: Float): List<P> {
    val out = ArrayList<P>()
    out.add(pts[0])
    var acc = 0f
    var px = pts[0].x
    var py = pts[0].y
    for (i in 1 until pts.size) {
        val x = pts[i].x
        val y = pts[i].y
        var l = hypot(x - px, y - py)
        while (acc + l >= pas && l > 0f) {
            val t = (pas - acc) / l
            px += t * (x - px)
            py += t * (y - py)
            out.add(P(px, py))
            l = hypot(x - px, y - py)
            acc = 0f
        }
        acc += l
        px = x
        py = y
    }
    if (d(out.last(), pts.last()) > pas * 0.3f) out.add(pts.last())
    return out
}

/** Simplification de Ramer-Douglas-Peucker : les indices des « coins » à [eps] mm près. */
private fun rdp(pts: List<P>, eps: Float): List<Int> {
    val garde = BooleanArray(pts.size)
    garde[0] = true
    garde[pts.size - 1] = true
    val pile = ArrayDeque<Pair<Int, Int>>()
    pile.add(0 to pts.size - 1)
    while (pile.isNotEmpty()) {
        val (i, j) = pile.removeLast()
        var mieux = -1f
        var k = -1
        for (m in i + 1 until j) {
            val dist = distSegment(pts[m], pts[i], pts[j])
            if (dist > mieux) { mieux = dist; k = m }
        }
        if (mieux > eps) {
            garde[k] = true
            pile.add(i to k)
            pile.add(k to j)
        }
    }
    return pts.indices.filter { garde[it] }
}

/** Le cercle le plus proche des points (méthode de Kåsa) : (cx, cy, r), ou null. */
private fun cercleProche(pts: List<P>): FloatArray? {
    val n = pts.size
    var mx = 0.0; var my = 0.0
    for (p in pts) { mx += p.x; my += p.y }
    mx /= n; my /= n
    var suu = 0.0; var svv = 0.0; var suv = 0.0
    var suuu = 0.0; var svvv = 0.0; var suvv = 0.0; var svuu = 0.0
    for (p in pts) {
        val u = p.x - mx
        val v = p.y - my
        suu += u * u; svv += v * v; suv += u * v
        suuu += u * u * u; svvv += v * v * v; suvv += u * v * v; svuu += v * u * u
    }
    val det = suu * svv - suv * suv
    if (abs(det) < 1e-9) return null
    val b1 = 0.5 * (suuu + suvv)
    val b2 = 0.5 * (svvv + svuu)
    val uc = (b1 * svv - b2 * suv) / det
    val vc = (suu * b2 - suv * b1) / det
    val r = sqrt(uc * uc + vc * vc + (suu + svv) / n)
    return floatArrayOf((mx + uc).toFloat(), (my + vc).toFloat(), r.toFloat())
}

/** Les points [xy] (x0, y0, x1, y1… en mm) forment-ils une forme ? */
fun reconnaitreForme(xy: FloatArray): Forme? {
    val nb = xy.size / 2
    if (nb < 2) return null
    val brut = List(nb) { P(xy[2 * it], xy[2 * it + 1]) }
    var longueur = 0f
    for (i in 1 until nb) longueur += d(brut[i - 1], brut[i])
    val diag = hypot(brut.maxOf { it.x } - brut.minOf { it.x }, brut.maxOf { it.y } - brut.minOf { it.y })
    if (longueur < 4f || diag < 3f) return null

    var pts = reechantillonner(brut, max(0.3f, longueur / 150f))
    val a = pts.first()
    val b = pts.last()
    val refX = brut.last().x
    val refY = brut.last().y
    val corde = d(a, b)

    // ---- Droite
    val ecart = pts.maxOf { distSegment(it, a, b) }
    if (corde > 0.6f * longueur && ecart < max(0.06f * corde, 0.8f)) {
        val fin = caler(a, b)
        return ouverte(TypeForme.DROITE, listOf(a, fin), refX, refY, atan2(fin.y - a.y, fin.x - a.x))
    }

    // ---- Formes fermées (la fin revient près du début)
    if (corde < max(0.2f * diag, 2f) && longueur > 2.5f * corde) {
        // On coupe ce qui dépasse : le point de la fin le plus proche du départ.
        val debut = (pts.size * 0.7f).toInt()
        var k = pts.size - 1
        var mieux = Float.MAX_VALUE
        for (i in debut until pts.size) {
            val dist = d(pts[i], a)
            if (dist < mieux) { mieux = dist; k = i }
        }
        pts = pts.subList(0, k + 1)
        return fermee(pts, diag, refX, refY)
    }

    // ---- Flèche : une hampe, puis une ou deux barbes qui repartent en arrière
    val sommets = rdp(pts, max(0.8f, 0.05f * diag)).map { pts[it] }
    if (sommets.size in 3..5) {
        val v0 = sommets[0]
        val v1 = sommets[1]
        val hampe = d(v0, v1)
        val reste = sommets.subList(2, sommets.size)
        if (hampe > 0.33f * longueur && reste.all { d(it, v1) < 0.5f * hampe }) {
            val barbes = reste.filter { d(it, v1) > 0.08f * hampe }
            if (barbes.isNotEmpty() && barbes.all { angleEn(v0, v1, it) < 75f }) {
                return fleche(v0, v1, barbes.map { d(it, v1) }.average().toFloat(), refX, refY)
            }
        }
    }

    // ---- Arc de cercle
    val c = cercleProche(pts)
    if (c != null) {
        val (cx, cy, r) = Triple(c[0], c[1], c[2])
        var somme = 0f
        var pire = 0f
        for (p in pts) {
            val e = abs(hypot(p.x - cx, p.y - cy) - r)
            somme += e * e
            pire = max(pire, e)
        }
        val moyen = sqrt(somme / pts.size)
        if (moyen < 0.04f * r && pire < 0.1f * r && r < 4f * corde) return arc(pts, cx, cy, r, refX, refY)
    }

    // ---- Ligne brisée (axes, zigzag…) : des segments bien droits et de vrais coins
    if (sommets.size in 3..7) {
        val angles = (1 until sommets.size - 1).map { angleEn(sommets[it - 1], sommets[it], sommets[it + 1]) }
        var total = 0f
        for (i in 1 until sommets.size) total += d(sommets[i - 1], sommets[i])
        val seg = total / (sommets.size - 1)
        var somme = 0f
        for (p in pts) {
            var m = Float.MAX_VALUE
            for (i in 1 until sommets.size) m = min(m, distSegment(p, sommets[i - 1], sommets[i]))
            somme += m * m
        }
        if (angles.all { it < 135f } && sqrt(somme / pts.size) < 0.03f * seg) {
            return ouverte(TypeForme.BRISEE, calerLigne(sommets), refX, refY)
        }
    }

    // ---- Courbe lissée : pas de coin et pas trop de tours (sinon c'est de l'écriture)
    val fins = rdp(pts, max(0.3f, 0.015f * diag)).map { pts[it] }
    var tours = 0f
    var coin = false
    for (i in 1 until fins.size - 1) {
        if (angleEn(fins[i - 1], fins[i], fins[i + 1]) < 115f) coin = true
        val a1 = atan2(fins[i].y - fins[i - 1].y, fins[i].x - fins[i - 1].x)
        val a2 = atan2(fins[i + 1].y - fins[i].y, fins[i + 1].x - fins[i].x)
        tours += abs(angleNormal(a2 - a1))
    }
    if (!coin && degres(tours) < 400f) return courbe(pts, longueur, refX, refY)
    return null
}

/** Formes fermées : ellipse (ou cercle) si ça colle bien, sinon un polygone à 3–8 coins. */
private fun fermee(pts: List<P>, diag: Float, refX: Float, refY: Float): Forme? {
    val n = pts.size
    var cx = 0f; var cy = 0f
    for (p in pts) { cx += p.x; cy += p.y }
    cx /= n; cy /= n
    var sxx = 0f; var syy = 0f; var sxy = 0f
    for (p in pts) {
        sxx += (p.x - cx) * (p.x - cx); syy += (p.y - cy) * (p.y - cy); sxy += (p.x - cx) * (p.y - cy)
    }
    // Les axes de l'ellipse : les directions où les points s'étalent le plus / le moins.
    var phi = 0.5f * atan2(2 * sxy, sxx - syy)
    val co = cos(phi); val si = sin(phi)
    val us = FloatArray(n) { (pts[it].x - cx) * co + (pts[it].y - cy) * si }
    val vs = FloatArray(n) { -(pts[it].x - cx) * si + (pts[it].y - cy) * co }
    val cu = (us.max() + us.min()) / 2
    val cv = (vs.max() + vs.min()) / 2
    val ea = (us.max() - us.min()) / 2
    val eb = (vs.max() - vs.min()) / 2
    var erreur = Float.MAX_VALUE
    if (ea > 0f && eb > 0f) {
        var s = 0f
        for (i in 0 until n) {
            val e = hypot((us[i] - cu) / ea, (vs[i] - cv) / eb) - 1f
            s += e * e
        }
        erreur = sqrt(s / n)
    }
    if (erreur < 0.06f) {
        val ox = cx + cu * co - cv * si
        val oy = cy + cu * si + cv * co
        if (min(ea, eb) / max(ea, eb) > 0.85f) {
            val r = (ea + eb) / 2
            return Forme(TypeForme.CERCLE, ellipsePoints(ox, oy, r, r, 0f), ox, oy, refX, refY)
        }
        // Axes presque horizontaux / verticaux : on les cale (à moins de 8°).
        val quart = (PI / 2).toFloat()
        val cale = (phi / quart).roundToInt() * quart
        if (abs(angleNormal(phi - cale)) < radians(8f)) phi = cale
        return Forme(TypeForme.ELLIPSE, ellipsePoints(ox, oy, ea, eb, phi), ox, oy, refX, refY)
    }

    // Polygone : les coins du tracé, sans les coins « plats » ni les coins trop proches.
    val som = rdp(pts, max(0.8f, 0.06f * diag)).map { pts[it] }.toMutableList()
    if (som.size >= 2 && d(som.last(), som.first()) < 0.15f * diag) som.removeAt(som.size - 1)
    var change = true
    while (change && som.size >= 3) {
        change = false
        for (i in som.indices) {
            val avant = som[(i - 1 + som.size) % som.size]
            val apres = som[(i + 1) % som.size]
            if (angleEn(avant, som[i], apres) > 155f || d(som[i], avant) < 0.12f * diag) {
                som.removeAt(i)
                change = true
                break
            }
        }
    }
    val k = som.size
    if (k !in 3..8) return null
    var pire = 0f
    for (p in pts) {
        var m = Float.MAX_VALUE
        for (i in 0 until k) m = min(m, distSegment(p, som[(i - 1 + k) % k], som[i]))
        pire = max(pire, m)
    }
    if (pire > 0.08f * diag) return null
    var ox = 0f; var oy = 0f
    for (p in som) { ox += p.x; oy += p.y }
    ox /= k; oy /= k
    if (k == 4 && (0 until 4).all { abs(angleEn(som[(it + 3) % 4], som[it], som[(it + 1) % 4]) - 90f) < 18f }) {
        return rectangle(som, refX, refY)
    }
    val type = if (k == 3) TypeForme.TRIANGLE else TypeForme.POLYGONE
    return Forme(type, densifier(som + som[0]), ox, oy, refX, refY)
}

/** Un rectangle bien droit à partir de 4 coins à peu près à angle droit. */
private fun rectangle(som: List<P>, refX: Float, refY: Float): Forme {
    // Direction moyenne des côtés (à 90° près), calée sur l'horizontale à moins de 6°.
    var sx = 0f; var sy = 0f
    for (i in 0 until 4) {
        val a = som[i]; val b = som[(i + 1) % 4]
        val t = 4 * atan2(b.y - a.y, b.x - a.x)
        val l = d(a, b)
        sx += l * cos(t); sy += l * sin(t)
    }
    var theta = atan2(sy, sx) / 4
    if (abs(theta) < radians(6f)) theta = 0f
    val co = cos(theta); val si = sin(theta)
    val us = som.map { it.x * co + it.y * si }.sorted()
    val vs = som.map { -it.x * si + it.y * co }.sorted()
    val u0 = (us[0] + us[1]) / 2; val u1 = (us[2] + us[3]) / 2
    val v0 = (vs[0] + vs[1]) / 2; val v1 = (vs[2] + vs[3]) / 2
    fun pt(u: Float, v: Float) = P(u * co - v * si, u * si + v * co)
    val coins = listOf(pt(u0, v0), pt(u1, v0), pt(u1, v1), pt(u0, v1))
    // On commence par le coin le plus proche du début du tracé.
    val premier = coins.indices.minBy { d(coins[it], som[0]) }
    val ordre = List(4) { coins[(premier + it) % 4] }
    val centre = pt((u0 + u1) / 2, (v0 + v1) / 2)
    return Forme(TypeForme.RECTANGLE, densifier(ordre + ordre[0]), centre.x, centre.y, refX, refY)
}

private fun ellipsePoints(ox: Float, oy: Float, a: Float, b: Float, phi: Float): FloatArray {
    val n = max(48, min(240, (2 * PI * max(a, b) / 0.7f).toInt()))
    val co = cos(phi); val si = sin(phi)
    val out = FloatArray(2 * (n + 1))
    for (i in 0..n) {
        val t = (2 * PI * i / n).toFloat()
        val u = a * cos(t); val v = b * sin(t)
        out[2 * i] = ox + u * co - v * si
        out[2 * i + 1] = oy + u * si + v * co
    }
    return out
}

private fun arc(pts: List<P>, cx: Float, cy: Float, r: Float, refX: Float, refY: Float): Forme {
    // L'angle parcouru, dans le sens du tracé.
    var balaye = 0f
    var avant = atan2(pts[0].y - cy, pts[0].x - cx)
    val depart = avant
    for (i in 1 until pts.size) {
        val ang = atan2(pts[i].y - cy, pts[i].x - cx)
        balaye += angleNormal(ang - avant)
        avant = ang
    }
    val n = max(8, min(240, (abs(balaye) * r / 0.7f).toInt()))
    val out = ArrayList<P>()
    for (i in 0..n) {
        val t = depart + balaye * i / n
        out.add(P(cx + r * cos(t), cy + r * sin(t)))
    }
    return Forme(TypeForme.ARC, aplatir(out), out[0].x, out[0].y, refX, refY)
}

private fun fleche(a: P, b0: P, barbe: Float, refX: Float, refY: Float): Forme {
    val b = caler(a, b0)
    val hampe = d(a, b)
    val l = barbe.coerceIn(max(1.5f, 0.12f * hampe), 0.35f * hampe)
    val dir = atan2(a.y - b.y, a.x - b.x) // de la pointe vers le début
    val ouv = radians(28f)
    val c1 = P(b.x + l * cos(dir + ouv), b.y + l * sin(dir + ouv))
    val c2 = P(b.x + l * cos(dir - ouv), b.y + l * sin(dir - ouv))
    return ouverte(TypeForme.FLECHE, listOf(a, b, c1, b, c2), refX, refY, atan2(b.y - a.y, b.x - a.x))
}

private fun courbe(pts: List<P>, longueur: Float, refX: Float, refY: Float): Forme {
    // Moyenne glissante (2 fois), les deux bouts restent à leur place.
    var cour = pts
    val pas = longueur / max(1, pts.size - 1)
    val demi = max(2, (max(3f, longueur / 12f) / pas / 2).toInt())
    repeat(2) {
        cour = List(cour.size) { i ->
            val w = min(demi, min(i, cour.size - 1 - i))
            var sx = 0f; var sy = 0f
            for (j in i - w..i + w) { sx += cour[j].x; sy += cour[j].y }
            P(sx / (2 * w + 1), sy / (2 * w + 1))
        }
    }
    return Forme(TypeForme.COURBE, aplatir(cour), cour[0].x, cour[0].y, refX, refY)
}

/** Forme ouverte faite de segments : son ancre est le début. */
private fun ouverte(type: TypeForme, sommets: List<P>, refX: Float, refY: Float, direction: Float = 0f) =
    Forme(type, densifier(sommets), sommets[0].x, sommets[0].y, refX, refY, direction)

/** Si a → b est presque horizontal ou vertical (moins de 4°), on le cale. */
private fun caler(a: P, b: P): P {
    val ang = atan2(b.y - a.y, b.x - a.x)
    val quart = (PI / 2).toFloat()
    val cale = (ang / quart).roundToInt() * quart
    if (abs(angleNormal(ang - cale)) >= radians(4f)) return b
    val l = d(a, b)
    return P(a.x + l * cos(cale), a.y + l * sin(cale))
}

/** Ligne brisée : chaque segment presque horizontal ou vertical est calé (les suivants suivent). */
private fun calerLigne(sommets: List<P>): List<P> {
    val out = ArrayList<P>()
    out.add(sommets[0])
    for (i in 1 until sommets.size) {
        val dx = sommets[i].x - sommets[i - 1].x
        val dy = sommets[i].y - sommets[i - 1].y
        out.add(caler(out.last(), P(out.last().x + dx, out.last().y + dy)))
    }
    return out
}

/** Des points tous les 1 mm environ le long des segments (pour que le lasso et la gomme trouvent la forme). */
private fun densifier(sommets: List<P>): FloatArray {
    val out = ArrayList<P>()
    out.add(sommets[0])
    for (i in 1 until sommets.size) {
        val a = sommets[i - 1]; val b = sommets[i]
        val n = max(1, d(a, b).toInt())
        for (k in 1..n) out.add(P(a.x + (b.x - a.x) * k / n, a.y + (b.y - a.y) * k / n))
    }
    return aplatir(out)
}

private fun aplatir(pts: List<P>): FloatArray {
    val out = FloatArray(2 * pts.size)
    for (i in pts.indices) { out[2 * i] = pts[i].x; out[2 * i + 1] = pts[i].y }
    return out
}
