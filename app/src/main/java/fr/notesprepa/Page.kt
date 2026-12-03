package fr.notesprepa

/**
 * Une modification de la page : des traits retirés et des traits ajoutés.
 * (Écrire = ajouter un trait ; gommer = retirer des traits, et parfois en ajouter des morceaux.)
 */
class Modif(val retires: List<Trait>, val ajoutes: List<Trait>) {
    val estVide: Boolean get() = retires.isEmpty() && ajoutes.isEmpty()
}

/**
 * Le contenu de la page (la liste des traits) et l'historique pour annuler/rétablir.
 * Les traits restent rangés dans l'ordre où ils ont été écrits.
 */
class Page {

    private val liste = ArrayList<Trait>()
    val traits: List<Trait> get() = liste

    private val passe = ArrayDeque<Modif>()  // ce qu'on peut annuler
    private val futur = ArrayDeque<Modif>()  // ce qu'on peut rétablir

    /** Appelé après chaque changement enregistré (pour redessiner, sauvegarder…). */
    var auChangement: (() -> Unit)? = null

    private var dernierOrdre = 0.0

    /** Le fond de la page (motif, espacement, couleur). */
    var fond = Fond()
        private set

    /** Pages A4 ou défilement continu. */
    var type = TypeNote.PAGES_A4
        private set

    /** Change le type de note (les traits restent où ils sont). */
    fun changerType(nouveau: TypeNote) {
        if (nouveau == type) return
        type = nouveau
        auChangement?.invoke()
    }

    /** Change le fond (ce n'est pas annulable avec ↶ : on le rechange simplement). */
    fun changerFond(nouveau: Fond) {
        if (nouveau == fond) return
        fond = nouveau
        auChangement?.invoke()
    }

    val peutAnnuler: Boolean get() = passe.isNotEmpty()
    val peutRetablir: Boolean get() = futur.isNotEmpty()

    fun nouvelOrdre(): Double {
        dernierOrdre += 1.0
        return dernierOrdre
    }

    /** Remplit la page avec des traits lus dans le fichier (sans historique). */
    fun charger(lus: List<Trait>, fondLu: Fond, typeLu: TypeNote) {
        fond = fondLu
        type = typeLu
        liste.clear()
        lus.sortedBy { it.ordre }.forEach { liste.add(it) }
        dernierOrdre = liste.maxOfOrNull { it.ordre } ?: 0.0
        passe.clear()
        futur.clear()
    }

    /** Fait une modification et la retient pour pouvoir l'annuler. */
    fun executer(m: Modif) {
        if (m.estVide) return
        faire(m)
        memoriser(m)
    }

    /**
     * Retient une modification déjà faite (par exemple par la gomme, au fil du geste)
     * pour pouvoir l'annuler d'un seul coup.
     */
    fun memoriser(m: Modif) {
        if (m.estVide) return
        passe.addLast(m)
        if (passe.size > 300) passe.removeFirst() // on garde les 300 dernières actions
        futur.clear()
        auChangement?.invoke()
    }

    /** Remplace un trait par d'autres, sans toucher à l'historique (utilisé pendant un geste de gomme). */
    fun remplacer(ancien: Trait, nouveaux: List<Trait>) {
        val i = liste.indexOf(ancien)
        if (i < 0) return
        liste.removeAt(i)
        liste.addAll(i, nouveaux)
    }

    fun annuler(): Boolean {
        val m = passe.removeLastOrNull() ?: return false
        defaire(m)
        futur.addLast(m)
        auChangement?.invoke()
        return true
    }

    fun retablir(): Boolean {
        val m = futur.removeLastOrNull() ?: return false
        faire(m)
        passe.addLast(m)
        auChangement?.invoke()
        return true
    }

    private fun faire(m: Modif) {
        if (m.retires.isNotEmpty()) {
            val aRetirer = m.retires.toHashSet()
            liste.removeAll { it in aRetirer }
        }
        m.ajoutes.forEach { inserer(it) }
    }

    private fun defaire(m: Modif) {
        if (m.ajoutes.isNotEmpty()) {
            val aRetirer = m.ajoutes.toHashSet()
            liste.removeAll { it in aRetirer }
        }
        m.retires.forEach { inserer(it) }
    }

    /** Range un trait à sa place, d'après son ordre d'écriture. */
    private fun inserer(t: Trait) {
        var bas = 0
        var haut = liste.size
        while (bas < haut) {
            val milieu = (bas + haut) / 2
            if (liste[milieu].ordre <= t.ordre) bas = milieu + 1 else haut = milieu
        }
        liste.add(bas, t)
    }
}
