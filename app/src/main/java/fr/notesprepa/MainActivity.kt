package fr.notesprepa

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.hypot

/**
 * L'écran d'accueil : le contenu d'un dossier (ou de la racine « Mes notes »).
 * - En haut : le chemin (Mes notes › Maths › TD), chaque étape se touche pour y remonter.
 * - Les dossiers d'abord (par ordre alphabétique), puis les notes (la plus récente en premier).
 * - « ＋ Nouveau » : une note ou un dossier, créé dans le dossier ouvert.
 * - Appui sur un dossier : l'ouvrir ; sur une note : l'ouvrir.
 * - Appui long puis glisser : déposer la note (ou le dossier) sur un dossier, ou sur une étape du chemin
 *   pour la remonter. Appui long puis lâcher sans bouger : menu (renommer, couleur, déplacer, supprimer).
 * - Le geste « retour » remonte au dossier parent (à la racine : l'app passe en arrière-plan).
 * - Les notes s'ouvrent dans les onglets de l'éditeur, qui reste ouvert derrière l'accueil.
 * - À l'ouverture de l'app par son icône : si on l'avait quittée dans une note, on y retourne.
 */
class MainActivity : Activity() {

    /** Une case de la grille : un dossier ou une note. */
    private sealed class Element {
        class Dossier(val d: FicheDossier) : Element()
        class Note(val n: FicheNote) : Element()
    }

    private lateinit var reglages: SharedPreferences
    private lateinit var grille: GridView
    private lateinit var vide: TextView
    private lateinit var titre: TextView
    private lateinit var chemin: LinearLayout
    private lateinit var zoneChemin: HorizontalScrollView
    private val adaptateur = Adaptateur()
    private var elements: List<Element> = emptyList()

    /** Le dossier ouvert (null = racine « Mes notes »). Retenu pour la prochaine ouverture de l'app. */
    private var dossierCourant: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Bibliotheque.charger(this)
        reglages = getSharedPreferences("reglages", MODE_PRIVATE)
        dossierCourant = reglages.getString("accueil_dossier", null)?.takeIf { Bibliotheque.dossier(it) != null }

        // --- En-tête : chemin, titre du dossier, bouton « ＋ Nouveau » ---
        chemin = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        zoneChemin = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chemin)
        }
        titre = TextView(this).apply {
            textSize = 30f
            setTextColor(Color.rgb(25, 25, 25))
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val nouveau = TextView(this).apply {
            text = "＋  Nouveau"
            textSize = 16f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(20f), 0, dp(20f), 0)
            minHeight = dp(48f)
            background = GradientDrawable().apply {
                setColor(Color.rgb(30, 100, 230))
                cornerRadius = dp(24f).toFloat()
            }
            isClickable = true
            setOnClickListener { vue -> menuNouveau(vue) }
        }
        val entete = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24f), dp(14f), dp(24f), dp(12f))
            addView(zoneChemin, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(titre, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(nouveau)
            })
        }

        // --- La grille : dossiers puis notes ---
        grille = GridView(this).apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = dp(160f)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            horizontalSpacing = dp(20f)
            verticalSpacing = dp(24f)
            setPadding(dp(24f), dp(8f), dp(24f), dp(24f))
            clipToPadding = false
            selector = GradientDrawable() // pas de rectangle de sélection
            adapter = adaptateur
            setOnItemClickListener { _, _, position, _ ->
                when (val e = elements[position]) {
                    is Element.Dossier -> ouvrirDossier(e.d.id)
                    is Element.Note -> ouvrir(e.n)
                }
            }
            setOnItemLongClickListener { _, vue, position, _ -> commencerGlisser(vue, elements[position]); true }
            // La grille suit le doigt pendant un glisser-déposer (pour savoir s'il a bougé).
            setOnDragListener { vue, e -> suivreGlisser(vue, e, null, false) }
        }
        vide = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
        }

        val zone = FrameLayout(this).apply {
            addView(grille, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(vide, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(242, 242, 245))
            addView(entete, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(zone, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })

        // App ouverte par son icône alors qu'on l'avait quittée dans une note : on retrouve ses onglets.
        if (savedInstanceState == null && intent?.action == Intent.ACTION_MAIN &&
            reglages.getString("ecran", "accueil") == "editeur" &&
            !reglages.getString("onglets", "").isNullOrEmpty()
        ) {
            startActivity(Intent(this, EditeurActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        reglages.edit().putString("ecran", "accueil").apply()
        actualiser() // de retour d'une note : nouvel aperçu, nouvelle date, nouvel ordre
    }

    @Deprecated("Remplacé dans les Android récents, mais toujours appelé ici")
    override fun onBackPressed() {
        val d = Bibliotheque.dossier(dossierCourant)
        // À la racine : l'app passe en arrière-plan (sans fermer l'accueil, ni l'éditeur et ses onglets).
        if (d != null) ouvrirDossier(d.parent) else moveTaskToBack(true)
    }

    private fun actualiser() {
        if (dossierCourant != null && Bibliotheque.dossier(dossierCourant) == null) dossierCourant = null
        elements = Bibliotheque.dossiersDans(dossierCourant).map { Element.Dossier(it) } +
            Bibliotheque.notesDans(dossierCourant).map { Element.Note(it) }
        vide.text = if (dossierCourant == null) {
            "Aucune note pour l'instant.\nTouche « ＋ Nouveau » pour créer une note ou un dossier."
        } else "Ce dossier est vide.\nTouche « ＋ Nouveau », ou glisse une note jusqu'ici."
        vide.visibility = if (elements.isEmpty()) View.VISIBLE else View.GONE
        adaptateur.notifyDataSetChanged()
        montrerChemin()
    }

    /** Le titre (nom du dossier ouvert) et le chemin cliquable au-dessus : « Mes notes › Maths › ». */
    private fun montrerChemin() {
        val etapes = Bibliotheque.chemin(dossierCourant)
        titre.text = etapes.lastOrNull()?.nom ?: "Mes notes"
        chemin.removeAllViews()
        zoneChemin.visibility = if (etapes.isEmpty()) View.GONE else View.VISIBLE
        if (etapes.isEmpty()) return
        // Les dossiers au-dessus du dossier ouvert : la racine, puis chaque parent.
        val parents: List<FicheDossier?> = listOf(null) + etapes.dropLast(1)
        for (p in parents) {
            chemin.addView(TextView(this).apply {
                text = p?.nom ?: "Mes notes"
                textSize = 15f
                setTextColor(Color.rgb(30, 100, 230))
                setPadding(dp(6f), dp(8f), dp(6f), dp(8f))
                background = GradientDrawable().apply { cornerRadius = dp(8f).toFloat() }
                isClickable = true
                setOnClickListener { ouvrirDossier(p?.id) }
                // On peut y déposer une note (ou un dossier) pour la remonter.
                setOnDragListener { vue, e -> suivreGlisser(vue, e, p?.id, true) }
            })
            chemin.addView(TextView(this).apply {
                text = "›"
                textSize = 15f
                setTextColor(Color.GRAY)
            })
        }
        zoneChemin.post { zoneChemin.fullScroll(View.FOCUS_RIGHT) }
    }

    private fun ouvrirDossier(id: String?) {
        dossierCourant = id
        reglages.edit().putString("accueil_dossier", id).apply()
        actualiser()
        grille.setSelection(0)
    }

    private fun ouvrir(fiche: FicheNote) {
        // Si l'éditeur est déjà ouvert (derrière l'accueil), il revient devant et ouvre la note
        // dans un onglet (ou revient à son onglet si elle est déjà ouverte).
        startActivity(
            Intent(this, EditeurActivity::class.java)
                .putExtra(EditeurActivity.NOTE, fiche.id)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
    }

    // ======================= Créer =======================

    private fun menuNouveau(ancre: View) {
        PopupMenu(this, ancre).apply {
            menu.add(0, 1, 0, "Nouvelle note")
            menu.add(0, 2, 1, "Nouveau dossier")
            setOnMenuItemClickListener { choix ->
                if (choix.itemId == 1) montrerNouvelleNote(this@MainActivity, dossierCourant) { ouvrir(it) }
                else nouveauDossier()
                true
            }
        }.show()
    }

    /** Fenêtre « nom + couleur », pour créer un dossier ou le modifier. */
    private fun fenetreDossier(titreFenetre: String, nom: String, couleur: Int, quandOk: (String, Int) -> Unit) {
        var choisie = couleur
        val champ = EditText(this).apply {
            setText(nom)
            selectAll()
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            textSize = 18f
        }
        val cases = ArrayList<CaseCouleur>()
        val rangee = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for (c in COULEURS_COUVERTURE) {
                val case = CaseCouleur(context).apply {
                    this.couleur = c
                    isClickable = true
                    setOnClickListener {
                        choisie = c
                        cases.forEach { it.choisie = memeCouleur(it.couleur, choisie) }
                    }
                }
                case.choisie = memeCouleur(c, choisie)
                cases.add(case)
                addView(case, LinearLayout.LayoutParams(dp(44f), dp(48f)))
            }
        }
        AlertDialog.Builder(this)
            .setTitle(titreFenetre)
            .setView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24f), dp(8f), dp(24f), 0)
                addView(champ)
                addView(HorizontalScrollView(context).apply { addView(rangee) })
            })
            .setNegativeButton("Annuler", null)
            .setPositiveButton("OK") { _, _ -> quandOk(champ.text.toString().trim(), choisie) }
            .show()
    }

    private fun nouveauDossier() {
        val couleur = reglages.getInt("nouv_dossier_couleur", COULEURS_COUVERTURE[4])
        fenetreDossier("Nouveau dossier", "Nouveau dossier", couleur) { nom, c ->
            reglages.edit().putInt("nouv_dossier_couleur", c).apply()
            Bibliotheque.creerDossier(nom, c, dossierCourant)
            actualiser()
        }
    }

    // ======================= Menus d'appui long =======================

    private fun menu(ancre: View, e: Element) {
        PopupMenu(this, ancre).apply {
            when (e) {
                is Element.Note -> {
                    menu.add(0, 1, 0, "Renommer")
                    menu.add(0, 2, 1, "Couverture")
                    menu.add(0, 3, 2, "Déplacer")
                    menu.add(0, 4, 3, "Supprimer")
                }
                is Element.Dossier -> {
                    menu.add(0, 1, 0, "Renommer / couleur")
                    menu.add(0, 3, 1, "Déplacer")
                    menu.add(0, 4, 2, "Supprimer")
                }
            }
            setOnMenuItemClickListener { choix ->
                when (e) {
                    is Element.Note -> when (choix.itemId) {
                        1 -> renommer(e.n)
                        2 -> changerCouverture(e.n)
                        3 -> choisirDestination(e)
                        4 -> supprimer(e.n)
                    }
                    is Element.Dossier -> when (choix.itemId) {
                        1 -> fenetreDossier("Modifier le dossier", e.d.nom, e.d.couleur) { nom, c ->
                            if (nom.isNotEmpty()) e.d.nom = nom
                            e.d.couleur = c
                            Bibliotheque.enregistrer()
                            actualiser()
                        }
                        3 -> choisirDestination(e)
                        4 -> supprimerDossier(e.d)
                    }
                }
                true
            }
        }.show()
    }

    private fun renommer(fiche: FicheNote) {
        val champ = EditText(this).apply {
            setText(fiche.titre)
            selectAll()
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        AlertDialog.Builder(this)
            .setTitle("Renommer la note")
            .setView(FrameLayout(this).apply {
                setPadding(dp(24f), dp(8f), dp(24f), 0)
                addView(champ)
            })
            .setNegativeButton("Annuler", null)
            .setPositiveButton("OK") { _, _ ->
                val nouveau = champ.text.toString().trim()
                if (nouveau.isNotEmpty()) {
                    fiche.titre = nouveau
                    Bibliotheque.enregistrer()
                    actualiser()
                }
            }
            .show()
    }

    private fun changerCouverture(fiche: FicheNote) {
        var dialogue: AlertDialog? = null
        val rangee = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16f), dp(8f), dp(16f), 0)
            for (c in listOf(0) + COULEURS_COUVERTURE) {
                addView(CaseCouleur(context).apply {
                    couleur = if (c == 0) Color.WHITE else c
                    barree = c == 0
                    choisie = if (c == 0) fiche.couverture == 0 else memeCouleur(c, fiche.couverture)
                    isClickable = true
                    setOnClickListener {
                        fiche.couverture = c
                        Bibliotheque.enregistrer()
                        actualiser()
                        dialogue?.dismiss()
                    }
                }, LinearLayout.LayoutParams(dp(44f), dp(48f)))
            }
        }
        dialogue = AlertDialog.Builder(this)
            .setTitle("Couverture")
            .setView(HorizontalScrollView(this).apply { addView(rangee) })
            .setNegativeButton("Annuler", null)
            .show()
    }

    /** « Déplacer » : la liste de tous les dossiers (en arbre), pour choisir où ranger l'élément. */
    private fun choisirDestination(e: Element) {
        val noms = ArrayList<String>()
        val ids = ArrayList<String?>()
        val actuel = when (e) {
            is Element.Note -> e.n.dossier
            is Element.Dossier -> e.d.parent
        }
        fun ajouter(id: String?, nom: String, profondeur: Int) {
            noms.add("      ".repeat(profondeur) + (if (id == null) "🏠 " else "📁 ") + nom +
                (if (id == actuel) "   (ici)" else ""))
            ids.add(id)
            for (d in Bibliotheque.dossiersDans(id)) {
                // Un dossier ne peut pas aller dans lui-même ni dans ses sous-dossiers.
                if (e is Element.Dossier && d.id == e.d.id) continue
                ajouter(d.id, d.nom, profondeur + 1)
            }
        }
        ajouter(null, "Mes notes", 0)
        AlertDialog.Builder(this)
            .setTitle("Déplacer vers…")
            .setItems(noms.toTypedArray()) { _, i -> deposer(e, ids[i]) }
            .setNegativeButton("Annuler", null)
            .show()
    }

    /** Range l'élément dans le dossier [destination] (null = racine). Renvoie false si c'est impossible. */
    private fun deposer(e: Element, destination: String?): Boolean {
        val ok = when (e) {
            is Element.Note -> {
                Bibliotheque.deplacerNote(e.n.id, destination)
                true
            }
            is Element.Dossier -> Bibliotheque.deplacerDossier(e.d.id, destination)
        }
        actualiser()
        return ok
    }

    private fun supprimer(fiche: FicheNote) {
        AlertDialog.Builder(this)
            .setTitle("Supprimer « ${fiche.titre} » ?")
            .setMessage("La note disparaîtra de l'écran d'accueil.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Supprimer") { _, _ ->
                Bibliotheque.supprimer(fiche.id)
                actualiser()
            }
            .show()
    }

    private fun supprimerDossier(d: FicheDossier) {
        val nbNotes = Bibliotheque.notesSous(d.id).size
        val nbDossiers = Bibliotheque.descendants(d.id).size
        val contenu = listOfNotNull(
            if (nbNotes > 0) "$nbNotes note" + (if (nbNotes > 1) "s" else "") else null,
            if (nbDossiers > 0) "$nbDossiers sous-dossier" + (if (nbDossiers > 1) "s" else "") else null,
        )
        AlertDialog.Builder(this)
            .setTitle("Supprimer le dossier « ${d.nom} » ?")
            .setMessage(
                if (contenu.isEmpty()) "Le dossier est vide."
                else "Tout son contenu sera supprimé aussi : ${contenu.joinToString(" et ")}."
            )
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Supprimer") { _, _ ->
                Bibliotheque.supprimerDossier(d.id)
                actualiser()
            }
            .show()
    }

    // ======================= Glisser-déposer =======================
    //
    // Appui long sur une case : elle « décolle » et suit le doigt (ou le stylet).
    // - Lâchée sur un dossier, ou sur une étape du chemin en haut : l'élément y est rangé.
    // - Lâchée presque sans avoir bougé : on ouvre le menu (renommer, déplacer, supprimer…).

    private var tire: Element? = null
    private var vueTiree: View? = null
    private var departX = Float.NaN
    private var departY = Float.NaN
    private var aBouge = false
    private var finTraitee = true

    private fun commencerGlisser(vue: View, e: Element) {
        tire = e
        vueTiree = vue
        departX = Float.NaN
        aBouge = false
        finTraitee = false
        val id = when (e) {
            is Element.Note -> e.n.id
            is Element.Dossier -> e.d.id
        }
        val parti = vue.startDragAndDrop(ClipData.newPlainText("notes-prepa", id), View.DragShadowBuilder(vue), e, 0)
        if (parti) vue.alpha = 0.35f else { finTraitee = true; menu(vue, e) }
    }

    /** Peut-on ranger l'élément tiré dans le dossier [cible] ? */
    private fun accepte(cible: String?): Boolean = when (val e = tire) {
        is Element.Note -> e.n.dossier != cible
        is Element.Dossier -> e.d.parent != cible && (cible == null || !Bibliotheque.estDans(cible, e.d.id))
        null -> false
    }

    /**
     * Ce que fait une vue pendant un glisser-déposer.
     * [cible] : le dossier qu'elle représente ; [deposable] : peut-on y lâcher l'élément ?
     */
    private fun suivreGlisser(vue: View, ev: DragEvent, cible: String?, deposable: Boolean): Boolean {
        val peutRecevoir = deposable && accepte(cible)
        when (ev.action) {
            DragEvent.ACTION_DRAG_STARTED -> return tire != null // nos cases seulement
            DragEvent.ACTION_DRAG_LOCATION -> {
                // Position à l'écran, pour savoir si le doigt s'est vraiment déplacé.
                val ou = IntArray(2)
                vue.getLocationOnScreen(ou)
                val x = ou[0] + ev.x
                val y = ou[1] + ev.y
                if (departX.isNaN()) { departX = x; departY = y }
                else if (hypot(x - departX, y - departY) > dp(24f)) aBouge = true
            }
            DragEvent.ACTION_DRAG_ENTERED -> if (peutRecevoir) surligner(vue, true)
            DragEvent.ACTION_DRAG_EXITED -> surligner(vue, false)
            DragEvent.ACTION_DROP -> {
                surligner(vue, false)
                val e = tire ?: return false
                return peutRecevoir && deposer(e, cible)
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                surligner(vue, false)
                if (!finTraitee) { // ce message arrive à chaque vue : on ne le traite qu'une fois
                    finTraitee = true
                    val e = tire
                    val v = vueTiree
                    v?.alpha = 1f
                    tire = null
                    vueTiree = null
                    if (!ev.result && !aBouge && e != null && v != null) {
                        vue.post { menu(v, e) }
                    } else vue.post { actualiser() }
                }
            }
        }
        return true
    }

    /** Met en valeur la cible survolée (dossier un peu grossi, étape du chemin sur fond bleu clair). */
    private fun surligner(vue: View, oui: Boolean) {
        if (vue is GridView) return
        val echelle = if (oui) 1.08f else 1f
        vue.animate().scaleX(echelle).scaleY(echelle).setDuration(120).start()
        (vue.background as? GradientDrawable)?.setColor(if (oui) Color.rgb(214, 228, 255) else Color.TRANSPARENT)
    }

    // ======================= Les cases de la grille =======================

    private val formatJour = SimpleDateFormat("d MMM yyyy", Locale.FRANCE)
    private val formatHeure = SimpleDateFormat("HH:mm", Locale.FRANCE)

    /** « Aujourd'hui, 22:30 », « Hier, 18:05 » ou « 4 déc. 2026 ». */
    private fun texteDate(quand: Long): String {
        val jour = Calendar.getInstance().apply { timeInMillis = quand }
        val ajd = Calendar.getInstance()
        fun memeJour(a: Calendar, b: Calendar) =
            a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        if (memeJour(jour, ajd)) return "Aujourd'hui, " + formatHeure.format(Date(quand))
        ajd.add(Calendar.DAY_OF_YEAR, -1)
        if (memeJour(jour, ajd)) return "Hier, " + formatHeure.format(Date(quand))
        return formatJour.format(Date(quand))
    }

    /** « 2 dossiers · 3 notes », « 1 note » ou « Vide ». */
    private fun texteContenu(d: FicheDossier): String {
        val nd = Bibliotheque.dossiersDans(d.id).size
        val nn = Bibliotheque.notesDans(d.id).size
        val morceaux = listOfNotNull(
            if (nd > 0) "$nd dossier" + (if (nd > 1) "s" else "") else null,
            if (nn > 0) "$nn note" + (if (nn > 1) "s" else "") else null,
        )
        return if (morceaux.isEmpty()) "Vide" else morceaux.joinToString(" · ")
    }

    /** Ce qu'on garde de chaque case pour la réutiliser en faisant défiler la grille. */
    private class CaseNote(val apercu: ImageView, val couverture: View, val titre: TextView, val date: TextView)
    private class CaseDossier(val icone: IconeDossier, val nom: TextView, val contenu: TextView)

    private inner class Adaptateur : BaseAdapter() {
        override fun getCount() = elements.size
        override fun getItem(position: Int): Any = elements[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(position: Int) = if (elements[position] is Element.Dossier) 0 else 1

        override fun getView(position: Int, recyclee: View?, parent: ViewGroup): View =
            when (val e = elements[position]) {
                is Element.Dossier -> {
                    val vue = recyclee ?: creerCaseDossier(parent.context)
                    val c = vue.tag as CaseDossier
                    c.icone.couleur = e.d.couleur
                    c.nom.text = e.d.nom
                    c.contenu.text = texteContenu(e.d)
                    // Un dossier reçoit les notes (et les dossiers) qu'on lâche dessus.
                    vue.setOnDragListener { v, ev -> suivreGlisser(v, ev, e.d.id, true) }
                    vue.scaleX = 1f
                    vue.scaleY = 1f
                    vue.alpha = 1f
                    vue
                }
                is Element.Note -> {
                    val vue = recyclee ?: creerCaseNote(parent.context)
                    val c = vue.tag as CaseNote
                    val fiche = e.n
                    c.apercu.setImageBitmap(Bibliotheque.vignette(fiche.id))
                    c.couverture.visibility = if (fiche.couverture != 0) View.VISIBLE else View.GONE
                    c.couverture.setBackgroundColor(fiche.couverture or 0xFF000000.toInt())
                    c.titre.text = fiche.titre
                    c.date.text = texteDate(fiche.modifiee)
                    vue.alpha = 1f
                    vue
                }
            }
    }

    private fun texteTitre(context: Context) = TextView(context).apply {
        textSize = 15f
        setTextColor(Color.rgb(25, 25, 25))
        setTypeface(typeface, Typeface.BOLD)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(0, dp(10f), 0, 0)
    }

    private fun texteGris(context: Context) = TextView(context).apply {
        textSize = 12f
        setTextColor(Color.GRAY)
        gravity = Gravity.CENTER_HORIZONTAL
    }

    /** Une case de dossier : l'icône colorée, le nom, ce qu'il contient. */
    private fun creerCaseDossier(context: Context): View {
        val icone = IconeDossier(context)
        val nom = texteTitre(context)
        val contenu = texteGris(context)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            addView(icone, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(nom, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(contenu, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            tag = CaseDossier(icone, nom, contenu)
        }
    }

    /** Une case de note : l'aperçu de la page (avec la tranche colorée de la couverture), le titre, la date. */
    private fun creerCaseNote(context: Context): View {
        val coin = dp(8f).toFloat()
        val apercu = ImageAuFormatA4(context).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = coin
            }
        }
        val couverture = View(context)
        val cadre = FrameLayout(context).apply {
            // Coins arrondis, ombre légère et fin contour, comme une feuille posée sur le bureau.
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(vue: View, contour: Outline) =
                    contour.setRoundRect(0, 0, vue.width, vue.height, coin)
            }
            clipToOutline = true
            elevation = dp(3f).toFloat()
            foreground = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                setStroke(1, Color.rgb(205, 205, 210))
                cornerRadius = coin
            }
            addView(apercu, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            // La couverture : une tranche colorée à gauche, comme le dos d'un cahier.
            addView(couverture, FrameLayout.LayoutParams(dp(12f), MATCH_PARENT))
        }
        val titre = texteTitre(context)
        val date = texteGris(context)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            addView(cadre, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(titre, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(date, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            tag = CaseNote(apercu, couverture, titre, date)
        }
    }
}

/** Une image toujours au format d'une feuille A4 (hauteur = largeur × 297 / 210). */
private class ImageAuFormatA4(context: Context) : ImageView(context) {
    override fun onMeasure(largeur: Int, hauteur: Int) {
        val l = View.MeasureSpec.getSize(largeur)
        val h = Math.round(l * Disposition.HAUTEUR_A4 / Disposition.LARGEUR_A4)
        setMeasuredDimension(l, h)
    }
}

/** L'icône d'un dossier, dessinée dans sa couleur (dos plus foncé avec un onglet, une feuille, puis le devant). */
class IconeDossier(context: Context) : View(context) {

    var couleur: Int = Color.rgb(30, 136, 229)
        set(v) { field = v or 0xFF000000.toInt(); invalidate() }

    private val pinceau = Paint(Paint.ANTI_ALIAS_FLAG)
    private val forme = Path()
    private val rect = RectF()

    override fun onMeasure(largeur: Int, hauteur: Int) {
        val l = View.MeasureSpec.getSize(largeur)
        setMeasuredDimension(l, Math.round(l * 0.8f))
    }

    override fun onDraw(canvas: Canvas) {
        val l = width.toFloat()
        val h = height.toFloat()
        val coin = l * 0.06f
        val marge = l * 0.04f
        // Le dos du dossier, avec son onglet en haut à gauche (un peu plus foncé).
        pinceau.color = melanger(couleur, Color.BLACK, 0.18f)
        forme.reset()
        rect.set(marge, h * 0.06f, l * 0.45f, h * 0.30f)
        forme.addRoundRect(rect, coin, coin, Path.Direction.CW)
        rect.set(marge, h * 0.14f, l - marge, h - marge)
        forme.addRoundRect(rect, coin, coin, Path.Direction.CW)
        canvas.drawPath(forme, pinceau)
        // Une feuille blanche qui dépasse.
        pinceau.color = Color.rgb(250, 250, 250)
        rect.set(l * 0.12f, h * 0.20f, l * 0.88f, h * 0.70f)
        canvas.drawRoundRect(rect, coin / 2, coin / 2, pinceau)
        // Le devant du dossier.
        pinceau.color = couleur
        rect.set(marge, h * 0.30f, l - marge, h - marge)
        canvas.drawRoundRect(rect, coin, coin, pinceau)
    }
}
