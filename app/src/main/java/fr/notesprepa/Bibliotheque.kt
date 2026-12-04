package fr.notesprepa

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * La fiche d'une note dans la bibliothèque (ce qu'on montre sur l'écran d'accueil).
 * Le contenu (traits, fond, type) est dans le fichier de la note, pas ici.
 * - [couverture] : couleur de la couverture (0 = pas de couverture) ;
 * - [creee], [modifiee] : dates, en millisecondes ;
 * - [positionMm] : l'endroit où l'on s'est arrêté de lire (hauteur en mm en haut de l'écran).
 */
class FicheNote(
    val id: String,
    var titre: String,
    var couverture: Int,
    val creee: Long,
    var modifiee: Long,
    var positionMm: Float,
    /** Le dossier où est rangée la note (null = à la racine, « Mes notes »). */
    var dossier: String? = null,
)

/** Un dossier (ex. Maths, ou Maths → TD). [parent] = null pour un dossier de la racine. */
class FicheDossier(
    val id: String,
    var nom: String,
    var couleur: Int,
    var parent: String?,
    val cree: Long,
)

/**
 * Le seul endroit qui écrit sur la mémoire de la tablette, l'un après l'autre :
 * comme tout passe par la même file d'attente, on ne relit jamais une note
 * pendant que sa sauvegarde est encore en train de s'écrire.
 */
object Disque {
    val file = Executors.newSingleThreadExecutor()

    /** Fait [travail] dans la file d'attente et attend le résultat (après les écritures en cours). */
    fun <T> attendre(travail: () -> T): T = file.submit(Callable { travail() }).get()
}

/**
 * Toutes les notes de l'app.
 *
 * Rangement sur la tablette (dossier privé de l'app) :
 * - `bibliotheque.json` : les dossiers (nom, couleur, dossier parent) et les fiches des notes
 *   (titre, couverture, dates, endroit de lecture, dossier) ;
 * - `notes/<id>/note.notes` : le contenu d'une note (+ sa copie de secours `.bak`) ;
 * - `notes/<id>/vignette.png` : l'aperçu de sa première page ;
 * - `corbeille/<id>/` : les notes supprimées (gardées au cas où).
 *
 * Avant la V3.3, il n'y avait qu'une note (`page.notes`) : elle devient « Ma première note ».
 */
object Bibliotheque {

    private lateinit var dossierApp: File
    private val fiches = ArrayList<FicheNote>()
    private val dossiers = ArrayList<FicheDossier>()
    private var chargee = false

    /** Les aperçus déjà dessinés ou lus (numéro de note → image). */
    private val vignettes = HashMap<String, Bitmap>()

    private val fichierIndex: File get() = File(dossierApp, "bibliotheque.json")
    private val dossierNotes: File get() = File(dossierApp, "notes")

    fun dossierNote(id: String) = File(dossierNotes, id)
    fun fichierNote(id: String) = File(dossierNote(id), "note.notes")
    private fun fichierVignette(id: String) = File(dossierNote(id), "vignette.png")

    /** Les notes rangées dans [dossier] (null = racine), de la plus récemment modifiée à la plus ancienne. */
    fun notesDans(dossier: String?): List<FicheNote> =
        fiches.filter { it.dossier == dossier }.sortedByDescending { it.modifiee }

    /** Les sous-dossiers de [parent] (null = racine), par ordre alphabétique. */
    fun dossiersDans(parent: String?): List<FicheDossier> {
        val ordre = java.text.Collator.getInstance(java.util.Locale.FRANCE)
        return dossiers.filter { it.parent == parent }.sortedWith { a, b -> ordre.compare(a.nom, b.nom) }
    }

    fun fiche(id: String): FicheNote? = fiches.firstOrNull { it.id == id }
    fun dossier(id: String?): FicheDossier? = if (id == null) null else dossiers.firstOrNull { it.id == id }

    /** Le chemin de la racine jusqu'au dossier [id] compris (vide pour la racine). */
    fun chemin(id: String?): List<FicheDossier> {
        val liste = ArrayList<FicheDossier>()
        var d = dossier(id)
        while (d != null && liste.size < 100) { liste.add(0, d); d = dossier(d.parent) }
        return liste
    }

    /** Le dossier [id] est-il [ancetre] lui-même ou rangé (même profondément) dedans ? */
    fun estDans(id: String?, ancetre: String): Boolean = chemin(id).any { it.id == ancetre }

    /** Tous les dossiers rangés (même profondément) dans [id], sans lui. */
    fun descendants(id: String): List<FicheDossier> = dossiers.filter { it.id != id && estDans(it.id, id) }

    /** Toutes les notes rangées (même profondément) dans le dossier [id]. */
    fun notesSous(id: String): List<FicheNote> = fiches.filter { it.dossier != null && estDans(it.dossier, id) }

    fun creerDossier(nom: String, couleur: Int, parent: String?): FicheDossier {
        val d = FicheDossier(nouvelId(), nom.ifBlank { "Nouveau dossier" }, couleur, parent, System.currentTimeMillis())
        dossiers.add(d)
        enregistrer()
        return d
    }

    fun deplacerNote(id: String, dossier: String?) {
        fiche(id)?.dossier = dossier
        enregistrer()
    }

    /** Range le dossier [id] dans [parent] (refusé si [parent] est lui-même ou l'un de ses sous-dossiers). */
    fun deplacerDossier(id: String, parent: String?): Boolean {
        val d = dossier(id) ?: return false
        if (parent != null && estDans(parent, id)) return false
        d.parent = parent
        enregistrer()
        return true
    }

    /** Supprime le dossier, ses sous-dossiers, et met toutes leurs notes à la corbeille. */
    fun supprimerDossier(id: String) {
        val aSupprimer = (descendants(id).map { it.id } + id).toHashSet()
        for (n in fiches.filter { it.dossier in aSupprimer }) supprimer(n.id)
        dossiers.removeAll { it.id in aSupprimer }
        enregistrer()
    }

    /** Charge la liste (une seule fois, au premier appel). */
    fun charger(context: Context) {
        if (chargee) return
        chargee = true
        dossierApp = context.filesDir
        dossierNotes.mkdirs()

        var aReenregistrer = false
        val secours = File(fichierIndex.path + ".bak")
        when {
            fichierIndex.exists() -> try {
                lireIndex(fichierIndex)
            } catch (erreur: Exception) {
                // Liste abîmée : on la met de côté et on prend la copie de secours.
                fichierIndex.renameTo(File(dossierApp, "bibliotheque-abimee-${System.currentTimeMillis()}.json"))
                runCatching { lireIndex(secours) }
                aReenregistrer = true
            }
            secours.exists() -> {
                runCatching { lireIndex(secours) }
                aReenregistrer = true
            }
            else -> {
                reprendreAnciennePage(context)
                aReenregistrer = true
            }
        }

        // Une note présente sur la tablette mais absente de la liste n'est jamais perdue : on la rajoute.
        dossierNotes.listFiles()?.forEach { dossier ->
            if (dossier.isDirectory && fiche(dossier.name) == null && File(dossier, "note.notes").exists()) {
                val date = File(dossier, "note.notes").lastModified()
                fiches.add(FicheNote(dossier.name, "Note récupérée", 0, date, date, 0f))
                aReenregistrer = true
            }
        }

        // Rangements impossibles (dossier disparu, boucle) : on remet à la racine.
        for (d in dossiers) {
            if (d.parent != null && (dossier(d.parent) == null || estDans(d.parent, d.id))) {
                d.parent = null
                aReenregistrer = true
            }
        }
        for (n in fiches) {
            if (n.dossier != null && dossier(n.dossier) == null) {
                n.dossier = null
                aReenregistrer = true
            }
        }
        if (aReenregistrer) enregistrer()
    }

    /** V3.2 → V3.3 : l'ancienne page unique devient la première note. */
    private fun reprendreAnciennePage(context: Context) {
        val ancienne = File(dossierApp, "page.notes")
        if (!ancienne.exists()) return
        val id = nouvelId()
        dossierNote(id).mkdirs()
        val date = ancienne.lastModified()
        if (!ancienne.renameTo(fichierNote(id))) return // si ça échoue, on retentera au prochain lancement
        File(dossierApp, "page.notes.bak").renameTo(File(fichierNote(id).path + ".bak"))
        val position = context.getSharedPreferences("reglages", Context.MODE_PRIVATE).getFloat("position_mm", 0f)
        fiches.add(FicheNote(id, "Ma première note", 0, date, date, position))
    }

    private fun lireIndex(fichier: File) {
        val racine = JSONObject(fichier.readText())
        val liste = racine.getJSONArray("notes")
        val lues = ArrayList<FicheNote>()
        for (i in 0 until liste.length()) {
            val o = liste.getJSONObject(i)
            lues.add(
                FicheNote(
                    id = o.getString("id"),
                    titre = o.optString("titre", "Sans titre"),
                    couverture = o.optInt("couverture", 0),
                    creee = o.optLong("creee", 0L),
                    modifiee = o.optLong("modifiee", 0L),
                    positionMm = o.optDouble("position_mm", 0.0).toFloat(),
                    dossier = o.optString("dossier", "").ifEmpty { null },
                )
            )
        }
        val dossiersLus = ArrayList<FicheDossier>()
        val listeD = racine.optJSONArray("dossiers") ?: JSONArray()
        for (i in 0 until listeD.length()) {
            val o = listeD.getJSONObject(i)
            dossiersLus.add(
                FicheDossier(
                    id = o.getString("id"),
                    nom = o.optString("nom", "Dossier"),
                    couleur = o.optInt("couleur", COULEURS_COUVERTURE[4]),
                    parent = o.optString("parent", "").ifEmpty { null },
                    cree = o.optLong("cree", 0L),
                )
            )
        }
        fiches.clear()
        fiches.addAll(lues)
        dossiers.clear()
        dossiers.addAll(dossiersLus)
    }

    /** Enregistre la liste (petit fichier : on l'écrit tout de suite, avec une copie de secours). */
    fun enregistrer() {
        val liste = JSONArray()
        for (f in fiches) {
            liste.put(JSONObject().apply {
                put("id", f.id)
                put("titre", f.titre)
                put("couverture", f.couverture)
                put("creee", f.creee)
                put("modifiee", f.modifiee)
                put("position_mm", f.positionMm.toDouble())
                put("dossier", f.dossier ?: "")
            })
        }
        val listeD = JSONArray()
        for (d in dossiers) {
            listeD.put(JSONObject().apply {
                put("id", d.id)
                put("nom", d.nom)
                put("couleur", d.couleur)
                put("parent", d.parent ?: "")
                put("cree", d.cree)
            })
        }
        val texte = JSONObject().put("version", 2).put("dossiers", listeD).put("notes", liste).toString(1)
        try {
            val temporaire = File(fichierIndex.path + ".tmp")
            FileOutputStream(temporaire).use { sortie ->
                sortie.write(texte.toByteArray())
                sortie.fd.sync()
            }
            val secours = File(fichierIndex.path + ".bak")
            if (fichierIndex.exists()) {
                secours.delete()
                fichierIndex.renameTo(secours)
            }
            if (!temporaire.renameTo(fichierIndex)) throw IOException("Impossible d'écrire la liste des notes")
        } catch (erreur: IOException) {
            // On réessaiera au prochain enregistrement ; les notes elles-mêmes ne sont pas touchées.
        }
    }

    private fun nouvelId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

    /** Crée une note vide et renvoie sa fiche. */
    fun creer(titre: String, couverture: Int, fond: Fond, type: TypeNote, dossier: String?): FicheNote {
        val id = nouvelId()
        val maintenant = System.currentTimeMillis()
        Disque.attendre {
            dossierNote(id).mkdirs()
            Sauvegarde.ecrire(fichierNote(id), emptyList(), fond, type)
        }
        val fiche = FicheNote(id, titre.ifBlank { "Sans titre" }, couverture, maintenant, maintenant, 0f, dossier)
        fiches.add(fiche)
        enregistrer()
        changerVignette(id, Vignettes.dessiner(emptyList(), fond))
        return fiche
    }

    /** Met la note à la corbeille (rien n'est effacé pour de bon). */
    fun supprimer(id: String) {
        fiches.removeAll { it.id == id }
        vignettes.remove(id)
        enregistrer()
        Disque.file.execute {
            val corbeille = File(dossierApp, "corbeille").apply { mkdirs() }
            dossierNote(id).renameTo(File(corbeille, id))
        }
    }

    /** Range un nouvel aperçu (en mémoire tout de suite, sur la tablette un peu après). */
    fun changerVignette(id: String, image: Bitmap) {
        vignettes[id] = image
        val fichier = fichierVignette(id)
        Disque.file.execute {
            try {
                val temporaire = File(fichier.path + ".tmp")
                FileOutputStream(temporaire).use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                temporaire.renameTo(fichier)
            } catch (erreur: Exception) {
                // Pas grave : l'aperçu sera redessiné plus tard.
            }
        }
    }

    /** L'aperçu de la note : en mémoire, sinon lu sur la tablette, sinon dessiné à partir de la note. */
    fun vignette(id: String): Bitmap? {
        vignettes[id]?.let { return it }
        val fichier = fichierVignette(id)
        if (fichier.exists()) {
            BitmapFactory.decodeFile(fichier.path)?.let { vignettes[id] = it; return it }
        }
        // Pas encore d'aperçu (par exemple la note reprise de la V3.2) : on le dessine une fois.
        val contenu = runCatching { Disque.attendre { Sauvegarde.lire(fichierNote(id)) } }.getOrNull() ?: return null
        val image = Vignettes.dessiner(contenu.traits, contenu.fond)
        changerVignette(id, image)
        return image
    }
}
