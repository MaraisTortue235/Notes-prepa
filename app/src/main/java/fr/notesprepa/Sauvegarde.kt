package fr.notesprepa

import androidx.ink.brush.Brush
import androidx.ink.storage.decode
import androidx.ink.storage.encode
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import androidx.ink.strokes.StrokeInputBatch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * Enregistre la page dans un fichier sur la tablette, et la relit.
 *
 * Format du fichier (version 3) :
 * - « NPRE » (pour reconnaître nos fichiers), le numéro de version, le nombre d'unités par mm ;
 *   depuis la version 3, les traits sont en mm, donc ce nombre vaut 1.
 *   (Versions 1 et 2 : les traits étaient en pixels de la tablette, et ce nombre était
 *   le nombre de pixels par mm ; on s'en sert pour convertir les anciennes pages en mm.)
 * - le fond : motif, espacement (mm), couleur (depuis la version 2 ; avant : petits carreaux blancs) ;
 * - le type de note : pages A4 ou défilement continu (depuis la version 4 ; avant : pages A4) ;
 * - le nombre de traits, puis pour chaque trait : l'outil, la couleur, l'épaisseur, la précision,
 *   l'ordre d'écriture, et les points du trait (codés par la bibliothèque d'encre).
 *
 * Pour ne jamais perdre la page si la tablette s'éteint pendant l'écriture :
 * on écrit d'abord dans un fichier temporaire, puis on remplace l'ancien,
 * dont on garde une copie de secours (« .bak »).
 */
object Sauvegarde {

    private const val MAGIE = 0x4E505245 // « NPRE »
    private const val VERSION = 4

    /** Ce qu'on relit dans un fichier : les traits, le fond, et si la page a été convertie en mm. */
    class Contenu(val traits: List<Trait>, val fond: Fond, val type: TypeNote, val converti: Boolean)

    @Throws(IOException::class)
    fun ecrire(fichier: File, traits: List<Trait>, fond: Fond, type: TypeNote) {
        val temporaire = File(fichier.path + ".tmp")
        val fluxFichier = FileOutputStream(temporaire)
        DataOutputStream(BufferedOutputStream(fluxFichier)).use { sortie ->
            sortie.writeInt(MAGIE)
            sortie.writeInt(VERSION)
            sortie.writeFloat(1f) // 1 unité = 1 mm
            sortie.writeInt(fond.modele.code)
            sortie.writeFloat(fond.espacementMm)
            sortie.writeInt(fond.couleur)
            sortie.writeInt(type.code)
            sortie.writeInt(traits.size)
            val tampon = ByteArrayOutputStream()
            for (t in traits) {
                val pinceau = t.stroke.brush
                sortie.writeByte(t.outil.code)
                sortie.writeInt(pinceau.colorIntArgb)
                sortie.writeFloat(pinceau.size)
                sortie.writeFloat(pinceau.epsilon)
                sortie.writeDouble(t.ordre)
                tampon.reset()
                t.stroke.inputs.encode(tampon)
                sortie.writeInt(tampon.size())
                tampon.writeTo(sortie)
            }
            sortie.flush()
            fluxFichier.fd.sync() // force l'écriture réelle sur la mémoire de la tablette
        }
        val secours = File(fichier.path + ".bak")
        if (fichier.exists()) {
            secours.delete()
            fichier.renameTo(secours)
        }
        if (!temporaire.renameTo(fichier)) throw IOException("Impossible de remplacer ${fichier.name}")
    }

    /** Relit la page. Renvoie null s'il n'y a pas encore de fichier. Lance une erreur si le fichier est abîmé. */
    @Throws(IOException::class)
    fun lire(fichier: File): Contenu? {
        if (!fichier.exists()) return null
        return DataInputStream(BufferedInputStream(FileInputStream(fichier))).use { entree ->
            if (entree.readInt() != MAGIE) throw IOException("Ce n'est pas un fichier de notes")
            val version = entree.readInt()
            if (version > VERSION) throw IOException("Fichier d'une version plus récente de l'app")
            val unitesParMm = entree.readFloat()
            // Anciennes pages (en pixels) : on divise par le nombre de pixels par mm pour passer en mm.
            val facteur = if (unitesParMm > 0f && unitesParMm != 1f) 1f / unitesParMm else 1f
            val fond = if (version >= 2) {
                Fond(Modele.depuisCode(entree.readInt()), entree.readFloat(), entree.readInt())
            } else Fond()
            val type = if (version >= 4) TypeNote.depuisCode(entree.readInt()) else TypeNote.PAGES_A4
            val nombre = entree.readInt()
            val traits = ArrayList<Trait>(nombre)
            repeat(nombre) {
                val outil = Outil.depuisCode(entree.readByte().toInt())
                val couleur = entree.readInt()
                val taille = entree.readFloat()
                val precision = entree.readFloat()
                val ordre = entree.readDouble()
                val octets = ByteArray(entree.readInt())
                entree.readFully(octets)
                val points = StrokeInputBatch.decode(ByteArrayInputStream(octets))
                val pinceau = Brush.createWithColorIntArgb(outil.famille, couleur, taille, precision)
                val stroke = Stroke(pinceau, points)
                traits.add(Trait(if (facteur != 1f) agrandir(stroke, facteur) else stroke, outil, ordre))
            }
            Contenu(traits, fond, type, facteur != 1f)
        }
    }

    /** Le même trait, avec ses points et son épaisseur multipliés par [facteur]. */
    private fun agrandir(stroke: Stroke, facteur: Float): Stroke {
        val entrees = stroke.inputs
        val lot = MutableStrokeInputBatch()
        val p = StrokeInput()
        for (i in 0 until entrees.size) {
            entrees.populate(i, p)
            // « Longueur d'une unité en cm » : 1 unité devient plus grande, donc ce nombre aussi.
            val unite = if (p.strokeUnitLengthCm > 0f) p.strokeUnitLengthCm / facteur else StrokeInput.NO_STROKE_UNIT_LENGTH
            lot.add(
                p.toolType, p.x * facteur, p.y * facteur, p.elapsedTimeMillis,
                unite, p.pressure, p.tiltRadians, p.orientationRadians,
            )
        }
        val b = stroke.brush
        val pinceau = Brush.createWithColorIntArgb(b.family, b.colorIntArgb, b.size * facteur, b.epsilon * facteur)
        return Stroke(pinceau, lot)
    }
}
