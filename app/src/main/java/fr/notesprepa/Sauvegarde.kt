package fr.notesprepa

import androidx.ink.brush.Brush
import androidx.ink.storage.decode
import androidx.ink.storage.encode
import androidx.ink.strokes.Stroke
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
 * Format du fichier (version 2) :
 * - « NPRE » (pour reconnaître nos fichiers), le numéro de version, le nombre de pixels par mm de l'écran ;
 * - le fond : motif, espacement (mm), couleur (depuis la version 2 ; avant : petits carreaux blancs) ;
 * - le nombre de traits, puis pour chaque trait : l'outil, la couleur, l'épaisseur, la précision,
 *   l'ordre d'écriture, et les points du trait (codés par la bibliothèque d'encre).
 *
 * Pour ne jamais perdre la page si la tablette s'éteint pendant l'écriture :
 * on écrit d'abord dans un fichier temporaire, puis on remplace l'ancien,
 * dont on garde une copie de secours (« .bak »).
 */
object Sauvegarde {

    private const val MAGIE = 0x4E505245 // « NPRE »
    private const val VERSION = 2

    /** Ce qu'on relit dans un fichier : les traits et le fond. */
    class Contenu(val traits: List<Trait>, val fond: Fond)

    @Throws(IOException::class)
    fun ecrire(fichier: File, traits: List<Trait>, fond: Fond, pixelsParMm: Float) {
        val temporaire = File(fichier.path + ".tmp")
        val fluxFichier = FileOutputStream(temporaire)
        DataOutputStream(BufferedOutputStream(fluxFichier)).use { sortie ->
            sortie.writeInt(MAGIE)
            sortie.writeInt(VERSION)
            sortie.writeFloat(pixelsParMm)
            sortie.writeInt(fond.modele.code)
            sortie.writeFloat(fond.espacementMm)
            sortie.writeInt(fond.couleur)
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
            entree.readFloat() // pixels par mm de l'écran qui a écrit (servira pour le téléphone)
            val fond = if (version >= 2) {
                Fond(Modele.depuisCode(entree.readInt()), entree.readFloat(), entree.readInt())
            } else Fond()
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
                traits.add(Trait(Stroke(pinceau, points), outil, ordre))
            }
            Contenu(traits, fond)
        }
    }
}
