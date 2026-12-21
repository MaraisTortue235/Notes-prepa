package fr.notesprepa

import android.app.Activity
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.brush.Brush
import androidx.ink.strokes.Stroke
import androidx.input.motionprediction.MotionEventPredictor

/**
 * L'éditeur : les notes ouvertes, en onglets, où l'on écrit au S Pen, sauvegardées automatiquement.
 * - En haut, la rangée d'onglets : 🏠 (ou le geste « retour ») ramène à l'écran d'accueil,
 *   un appui sur un onglet affiche sa note, la croix ferme l'onglet.
 *   Chaque onglet garde sa position, son zoom et son historique ↶ tant qu'il est ouvert.
 *   Les onglets ouverts sont retrouvés à la réouverture de l'app (dès qu'on ouvre une note).
 *   L'éditeur reste ouvert derrière l'accueil : rouvrir une note déjà en onglet ramène à cet onglet.
 * - Pages A4 qui s'enchaînent (une page vide toujours prête après la dernière) ou défilement continu.
 * - Le doigt fait défiler la note (avec élan) ; deux doigts zooment (de 50 % à 1 000 %).
 *   Double appui du doigt = page en pleine largeur.
 * - Barre d'outils : stylo, surligneur, gomme (trait entier ou zone), annuler, rétablir,
 *   cases de couleur (appui long = changer la couleur), 2 épaisseurs préréglées (appui long = enregistrer).
 *   📄 = style de la page : carreaux, lignes, points ou vierge, espacement, couleur du fond.
 *   On la déplace avec la poignée « ⠿ ».
 * - Lasso (➰) : entourer des traits au S Pen (à main levée ou en rectangle) pour les sélectionner ;
 *   on fait glisser le cadre (stylet ou doigt) pour les déplacer, un coin pour les agrandir,
 *   la poignée du dessus pour les faire tourner ; le menu au-dessus du cadre : Couper, Copier,
 *   Supprimer, Modifier le style. Appui long sur la page (lasso choisi) : Coller, à cet endroit
 *   (aussi dans une autre note). Tout s'annule avec ↶.
 * - Maintenir le bouton du S Pen = gomme temporaire.
 * - Seul le stylet écrit : le doigt et la paume sont ignorés.
 */
class EditeurActivity : Activity(), InProgressStrokesFinishedListener {

    companion object {
        /** Le numéro de la note à ouvrir (donné par l'écran d'accueil). */
        const val NOTE = "note"

        /** Au plus 5 notes gardées en mémoire ; les onglets plus anciens sont « endormis » (voir [Onglet]). */
        private const val MAX_EVEILLES = 5
    }

    // ---------- Onglets ----------
    private val onglets = ArrayList<Onglet>()
    /** L'onglet affiché (toujours éveillé : sa page et sa vue existent). */
    private lateinit var actif: Onglet
    private val page: Page get() = actif.page!!
    private val vuePage: PageView get() = actif.vue!!
    private lateinit var barreOnglets: BarreOnglets
    /** Chaque trait en cours va dans la note où il a commencé. */
    private val ongletsDesTraits = HashMap<InProgressStrokeId, Onglet>()

    private lateinit var encre: InProgressStrokesView
    private lateinit var predicteur: MotionEventPredictor
    private lateinit var barre: BarreOutils
    private lateinit var racine: FrameLayout
    private lateinit var reglages: SharedPreferences

    private val pixelsParMm: Float by lazy { calculerPixelsParMm() }

    private var mode = Mode.STYLO

    // ---------- Stylo ----------
    private lateinit var stylo: Brush
    private var epaisseurMm = 0.30f
    private var couleurStylo = Color.BLACK

    // ---------- Surligneur ----------
    private lateinit var surligneur: Brush
    private var surligneurMm = 6f
    private var opaciteSurligneur = 40 // en %
    private var couleurSurligneur = Color.rgb(255, 235, 59) // jaune
    private val couleursSurligneurPretes = listOf(
        Color.rgb(255, 235, 59), Color.rgb(139, 195, 74), Color.rgb(38, 198, 218),
        Color.rgb(240, 98, 146), Color.rgb(255, 152, 0), Color.rgb(171, 71, 188),
    )

    // ---------- Cases de couleur et épaisseurs préréglées ----------
    // Chaque outil a ses propres cases : celles du surligneur s'affichent quand il est choisi.
    private val casesStylo = ArrayList<Int>()
    private val casesSurligneur = ArrayList<Int>()
    private val casesActuelles: ArrayList<Int>
        get() = if (mode == Mode.SURLIGNEUR) casesSurligneur else casesStylo
    private val cleCasesActuelles: String
        get() = if (mode == Mode.SURLIGNEUR) "cases_surligneur" else "cases_couleurs"
    private val couleursPourNouvellesCases = listOf(
        Color.BLACK, Color.rgb(30, 79, 216), Color.rgb(224, 32, 32), Color.rgb(46, 160, 67),
        Color.rgb(245, 124, 0), Color.rgb(142, 36, 170), Color.rgb(121, 85, 72), Color.rgb(117, 117, 117),
    )
    private val maxCases = 8
    private val epaisseursPrereglees = floatArrayOf(0.30f, 0.80f)
    private val couleursRecentes = ArrayList<Int>()

    // Épaisseur de 0,10 à 5,00 mm : pas de 0,05 mm jusqu'à 2,00 mm, puis pas de 0,25 mm.
    private val nombreDePas = 50 // 38 pas fins + 12 pas larges

    private fun mmDepuisCran(cran: Int): Float =
        if (cran <= 38) 0.10f + cran * 0.05f else 2.00f + (cran - 38) * 0.25f

    private fun cranDepuisMm(mm: Float): Int =
        (if (mm <= 2.00f) Math.round((mm - 0.10f) / 0.05f) else 38 + Math.round((mm - 2.00f) / 0.25f))
            .coerceIn(0, nombreDePas)

    // Traits en cours : numéro du pointeur (le stylet) → trait, et trait → outil.
    private val traitsEnCours = HashMap<Int, InProgressStrokeId>()
    private val outilsEnCours = HashMap<InProgressStrokeId, Outil>()
    // Sur fond sombre, l'encre noire s'affiche en clair pendant qu'on écrit ;
    // à la fin du trait, on lui redonne sa vraie couleur (gardée ici).
    private val pinceauxReels = HashMap<InProgressStrokeId, Brush>()

    // ---------- Formes auto-redressées (V4.2a) ----------
    // Le trait suivi pour la reconnaissance : son pointeur, ses points (mm), sa pression,
    // et l'endroit de l'écran où le stylet s'est arrêté pour la dernière fois.
    private var pointeurSuivi = -1
    private val pointsSuivis = ArrayList<Float>()
    private var sommePression = 0f
    private var nombrePression = 0
    private var arretX = 0f
    private var arretY = 0f
    /** Une forme redressée qui suit encore le stylet. */
    private class FormeEnCours(
        val pointeur: Int, val forme: Forme, val outil: Outil,
        val pinceauReel: Brush, val pinceauVu: Brush, val onglet: Onglet, val vue: PageView, val pression: Float,
    ) {
        var matrice: Matrix? = null
    }
    private var formeEnCours: FormeEnCours? = null
    private val redresser = Runnable { essayerForme() }

    // ---------- Gomme ----------
    private var gommeParZone = false
    private var tailleGommeMm = 6f
    // La gomme garde la même taille à l'écran quel que soit le zoom :
    // en pixels d'écran pour le cercle, en mm de la feuille pour effacer.
    private val rayonGommeEcran: Float get() = tailleGommeMm / 2f * pixelsParMm
    private val rayonGommeMm: Float get() = tailleGommeMm / 2f / vuePage.zoom

    private var pointeurGomme = -1 // numéro du pointeur qui gomme (-1 = personne)
    private var gommeX = 0f // position de la gomme sur la feuille, en mm
    private var gommeY = 0f
    private val gommeRetires = ArrayList<Trait>()
    private val gommeAjoutes = LinkedHashSet<Trait>()

    // ---------- Lasso ----------
    private var lassoRectangle = false
    private var lassoPartiel = true // « Inclure les objets sélectionnés partiellement »
    private val pointsLasso = ArrayList<Float>() // le tracé du lasso, en mm (x0, y0, x1, y1…)
    private var pointeurLasso = -1 // le stylet qui trace le lasso (-1 = personne)
    private enum class Saisie { DEPLACER, AGRANDIR, TOURNER }
    private var pointeurSel = -1 // le stylet ou le doigt qui fait glisser la sélection (-1 = personne)
    private var saisie = Saisie.DEPLACER
    private var saisieBouge = false
    private var facteurSel = 1f
    // En mm : où la saisie a commencé, et pour agrandir, le coin fixe (ancre) et le coin attrapé.
    private var departX = 0f
    private var departY = 0f
    private var ancreX = 0f
    private var ancreY = 0f
    private var coinX = 0f
    private var coinY = 0f
    // Le coin opposé à celui touché (écran), rempli par [toucheSelection].
    private var ancreEcranX = 0f
    private var ancreEcranY = 0f
    private var coinEcranX = 0f
    private var coinEcranY = 0f
    private lateinit var menuSel: LinearLayout
    // Rotation : centre du cadre (mm) et angle du stylet au départ (radians).
    private var centreX = 0f
    private var centreY = 0f
    private var angleDepart = 0f
    /** Ce qui a été copié ou coupé (gardé tant que l'éditeur est ouvert, d'une note à l'autre). */
    private var presse: List<Trait> = emptyList()
    private lateinit var menuColler: LinearLayout
    private var collerX = 0f // où coller, en pixels de l'écran
    private var collerY = 0f
    // Appui long au stylet en mode lasso : point de départ (écran) et « a-t-il bougé ? ».
    private var lassoDepartX = 0f
    private var lassoDepartY = 0f
    private var lassoABouge = false
    private var styleOuvert = false

    // ---------- Sauvegarde ----------
    private val principal = Handler(Looper.getMainLooper())

    // ---------- Position de la barre ----------
    private enum class PlaceBarre { HAUT, BAS, LIBRE }
    private var placeBarre = PlaceBarre.HAUT
    private var barreX = 0
    private var barreY = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Bibliotheque.charger(this)
        // Petite mémoire de l'app : réglages des outils, position de la barre, onglets ouverts.
        reglages = getSharedPreferences("reglages", MODE_PRIVATE)

        // Les onglets ouverts la dernière fois, puis la note demandée par l'écran d'accueil.
        val anciens = (reglages.getString("onglets", "") ?: "").split(",")
            .mapNotNull { Bibliotheque.fiche(it.trim()) }.distinctBy { it.id }
        val demandee = intent.getStringExtra(NOTE)?.let { Bibliotheque.fiche(it) }
            ?: reglages.getString("onglet_actif", null)?.let { id -> anciens.firstOrNull { it.id == id } }
            ?: anciens.firstOrNull()
        if (demandee == null) { // aucune note à ouvrir (supprimée ?) : retour à l'accueil
            allerAccueil()
            finish()
            return
        }

        epaisseurMm = reglages.getFloat("epaisseur_mm", 0.30f)
        couleurStylo = reglages.getInt("couleur_stylo", Color.BLACK)
        surligneurMm = reglages.getFloat("surligneur_mm", 6f)
        opaciteSurligneur = reglages.getInt("surligneur_opacite", 40)
        couleurSurligneur = reglages.getInt("couleur_surligneur", couleurSurligneur)
        casesStylo.addAll(lireListe("cases_couleurs") ?: couleursPourNouvellesCases.take(3))
        casesSurligneur.addAll(lireListe("cases_surligneur") ?: couleursSurligneurPretes.take(3))
        couleursRecentes.addAll(lireListe("couleurs_recentes") ?: emptyList())
        epaisseursPrereglees[0] = reglages.getFloat("prereglage_0", 0.30f)
        epaisseursPrereglees[1] = reglages.getFloat("prereglage_1", 0.80f)
        gommeParZone = reglages.getBoolean("gomme_zone", false)
        tailleGommeMm = reglages.getFloat("gomme_mm", 6f)
        lassoRectangle = reglages.getBoolean("lasso_rectangle", false)
        lassoPartiel = reglages.getBoolean("lasso_partiel", true)
        placeBarre = runCatching { PlaceBarre.valueOf(reglages.getString("barre_place", "HAUT")!!) }
            .getOrDefault(PlaceBarre.HAUT)
        barreX = reglages.getInt("barre_x", 0)
        barreY = reglages.getInt("barre_y", 0)
        changerEpaisseur(epaisseurMm)
        refaireSurligneur()

        encre = InProgressStrokesView(this)
        encre.addFinishedStrokesListener(this)

        barre = BarreOutils(this)
        barre.boutonStylo.setOnClickListener {
            if (mode == Mode.STYLO) ouvrirPanneau(it, panneauStylo()) else choisirMode(Mode.STYLO)
        }
        barre.boutonSurligneur.setOnClickListener {
            if (mode == Mode.SURLIGNEUR) ouvrirPanneau(it, panneauSurligneur()) else choisirMode(Mode.SURLIGNEUR)
        }
        barre.boutonGomme.setOnClickListener {
            if (mode == Mode.GOMME) ouvrirPanneau(it, panneauGomme()) else choisirMode(Mode.GOMME)
        }
        barre.boutonLasso.setOnClickListener {
            if (mode == Mode.LASSO) ouvrirPanneau(it, panneauLasso()) else choisirMode(Mode.LASSO)
        }
        barre.boutonPage.setOnClickListener { ouvrirPanneau(it, panneauPage()) }
        barre.boutonAnnuler.setOnClickListener { if (rienEnCours()) { effacerSelection(); page.annuler() } }
        barre.boutonRetablir.setOnClickListener { if (rienEnCours()) { effacerSelection(); page.retablir() } }
        barre.poignee.setOnTouchListener { _, e -> deplacerBarre(e) }
        barre.mettreCases(casesActuelles)
        barre.quandCaseTouchee = { numero -> appliquerCouleur(casesActuelles[numero]) }
        barre.quandCaseMaintenue = { numero ->
            val cases = casesActuelles
            val cle = cleCasesActuelles
            montrerSelecteurCouleur(this, cases[numero], couleursRecentes) { nouvelle ->
                cases[numero] = nouvelle
                barre.casesCouleur[numero].couleur = nouvelle
                enregistrerListe(cle, cases)
                appliquerCouleur(nouvelle)
            }
        }
        barre.casesEpaisseur.forEachIndexed { numero, case ->
            case.mm = epaisseursPrereglees[numero]
            case.setOnClickListener {
                if (mode != Mode.STYLO) choisirMode(Mode.STYLO)
                changerEpaisseur(epaisseursPrereglees[numero])
                reglages.edit().putFloat("epaisseur_mm", epaisseurMm).apply()
                majBarre()
            }
            case.setOnLongClickListener {
                epaisseursPrereglees[numero] = epaisseurMm
                case.mm = epaisseurMm
                reglages.edit().putFloat("prereglage_$numero", epaisseurMm).apply()
                Toast.makeText(this, "Épaisseur ${formaterMm(epaisseurMm)} enregistrée", Toast.LENGTH_SHORT).show()
                majBarre()
                true
            }
        }
        majBarre()

        barreOnglets = BarreOnglets(this)
        barreOnglets.quandMaison = { allerAccueil() }
        barreOnglets.quandOngletTouche = { o -> if (o !== actif && libreDeChanger()) activer(o) }
        barreOnglets.quandOngletFerme = { o -> fermer(o) }

        // Empilement : les feuilles (une vue par onglet, seule celle de l'onglet affiché est visible),
        // puis l'encre en cours par-dessus, puis la barre d'outils.
        racine = FrameLayout(this)
        racine.addView(encre, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        menuSel = creerMenuSelection()
        racine.addView(menuSel, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        menuColler = creerMenu(listOf("Coller" to { coller() }))
        racine.addView(menuColler, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        racine.addView(barre, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        racine.addView(indicateurZoom, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            gravity = Gravity.CENTER
        })
        placerBarre()
        // La rangée d'onglets en haut de l'écran, la note dessous.
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(barreOnglets, LinearLayout.LayoutParams(MATCH_PARENT, dp(46f)))
            addView(racine, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })

        for (f in anciens) onglets.add(creerOnglet(f))
        ouvrirNote(demandee)

        predicteur = MotionEventPredictor.newInstance(encre)
        encre.setOnTouchListener { vue, evenement -> gererToucher(vue, evenement) }
        encre.eagerInit() // prépare le dessin tout de suite : pas de retard au premier trait
    }

    /** L'écran d'accueil demande une note alors que l'éditeur est déjà ouvert (derrière lui). */
    override fun onNewIntent(nouvelle: android.content.Intent) {
        super.onNewIntent(nouvelle)
        setIntent(nouvelle)
        if (!::actif.isInitialized) return
        retirerNotesSupprimees()
        val f = nouvelle.getStringExtra(NOTE)?.let { Bibliotheque.fiche(it) } ?: return
        if (libreDeChanger()) ouvrirNote(f)
    }

    override fun onResume() {
        super.onResume()
        if (!::actif.isInitialized) return
        // Pendant qu'on était sur l'accueil, une note a pu être supprimée ou renommée.
        retirerNotesSupprimees()
        if (onglets.isEmpty()) {
            allerAccueil()
            finish()
            return
        }
        montrerOnglets()
    }

    @Deprecated("Remplacé dans les Android récents, mais toujours appelé ici")
    override fun onBackPressed() {
        allerAccueil() // l'éditeur reste ouvert derrière, avec ses onglets
    }

    /** Le survol du stylet (sans toucher l'écran) passe par ici : on le note, pour ignorer la paume. */
    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        noterSurvol(ev)
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onPause() {
        super.onPause()
        if (!::actif.isInitialized) return // aucune note ouverte
        enregistrerCamera()
        // On quitte l'éditeur (ou l'app) : on enregistre tout de suite toutes les notes ouvertes.
        for (o in onglets) {
            sauverMaintenant(o)
            refaireVignette(o)
        }
        Bibliotheque.enregistrer() // dates de modification et endroits de lecture
        enregistrerOnglets()
    }

    // ======================= Onglets =======================

    private fun creerOnglet(f: FicheNote): Onglet =
        Onglet(f).also { o -> o.sauverPlusTard = Runnable { sauverMaintenant(o) } }

    /** Affiche la note : son onglet s'il existe déjà, sinon un nouvel onglet au bout de la rangée. */
    private fun ouvrirNote(f: FicheNote) {
        val o = onglets.firstOrNull { it.fiche.id == f.id } ?: creerOnglet(f).also { onglets.add(it) }
        activer(o)
    }

    /** On ne change pas d'onglet au milieu d'un trait ou d'un coup de gomme. */
    private fun libreDeChanger(): Boolean {
        if (!rienEnCours()) return false
        if (gesteActif) finirGeste(false)
        doigtsRefuses.clear()
        return true
    }

    /** Affiche l'onglet [o] (en le réveillant s'il dormait). */
    private fun activer(o: Onglet) {
        val ancien = if (::actif.isInitialized) actif else null
        if (ancien != null && ancien !== o) {
            ancien.vue?.let { vue ->
                vue.selection = null
                enregistrerCamera()
                vue.arreterElan()
                vue.cacherGomme()
                vue.visibility = View.GONE
            }
            sauverMaintenant(ancien) // on enregistre la note qu'on quitte
        }
        reveiller(o)
        actif = o
        menuSel.visibility = View.INVISIBLE
        menuColler.visibility = View.INVISIBLE
        o.dernierUsage = SystemClock.uptimeMillis()
        vuePage.visibility = View.VISIBLE
        barre.montrerHistorique(page.peutAnnuler, page.peutRetablir)
        indicateurZoom.visibility = View.GONE
        dernierAppui = 0L
        // Trop de notes en mémoire : on endort celles qui ont servi il y a le plus longtemps.
        onglets.filter { !it.endormi && it !== actif }
            .sortedByDescending { it.dernierUsage }
            .drop(MAX_EVEILLES - 1)
            .forEach { endormir(it) }
        montrerOnglets()
        enregistrerOnglets()
    }

    /** Ferme l'onglet (la note est enregistrée). Le dernier onglet fermé ramène à l'accueil. */
    private fun fermer(o: Onglet) {
        val i = onglets.indexOf(o)
        if (i < 0) return
        if (o === actif && !libreDeChanger()) return
        if (o === actif) enregistrerCamera()
        sauverMaintenant(o)
        refaireVignette(o)
        Bibliotheque.enregistrer()
        o.vue?.let { it.arreterElan(); racine.removeView(it) }
        o.page?.auChangement = null
        o.page = null
        o.vue = null
        onglets.removeAt(i)
        when {
            onglets.isEmpty() -> {
                enregistrerOnglets()
                allerAccueil()
                finish()
            }
            o === actif -> activer(onglets[minOf(i, onglets.size - 1)]) // l'onglet voisin
            else -> {
                montrerOnglets()
                enregistrerOnglets()
            }
        }
    }

    /** Charge la note de l'onglet et crée sa vue (cachée tant qu'on ne l'affiche pas). */
    private fun reveiller(o: Onglet) {
        if (!o.endormi) return
        val p = Page()
        chargerPage(o, p)
        p.auChangement = {
            o.vue?.contenuChange()
            if (o === actif) barre.montrerHistorique(p.peutAnnuler, p.peutRetablir)
            planifierSauvegarde(o)
        }
        val v = PageView(this, p)
        v.apresDessin = { if (o === actif) placerMenuSelection() }
        // À l'ouverture : page en pleine largeur, à l'endroit où on s'était arrêté.
        v.positionDepartMm = o.fiche.positionMm
        v.visibility = View.GONE
        o.page = p
        o.vue = v
        racine.addView(v, 0, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) // sous l'encre
    }

    /** Enregistre la note de l'onglet et la retire de la mémoire (elle se rechargera au besoin). */
    private fun endormir(o: Onglet) {
        if (o.endormi || o === actif) return
        sauverMaintenant(o)
        refaireVignette(o)
        o.vue?.let { it.arreterElan(); racine.removeView(it) }
        o.page?.auChangement = null
        o.page = null
        o.vue = null
    }

    /** Ferme les onglets des notes supprimées depuis l'écran d'accueil (sans les enregistrer). */
    private fun retirerNotesSupprimees() {
        val parties = onglets.filter { Bibliotheque.fiche(it.fiche.id) == null }
        if (parties.isEmpty()) return
        val actifParti = actif in parties
        for (o in parties) {
            principal.removeCallbacks(o.sauverPlusTard)
            o.modifsNonSauvees = false
            o.vue?.let { it.arreterElan(); racine.removeView(it) }
            o.page?.auChangement = null
            o.page = null
            o.vue = null
            onglets.remove(o)
        }
        if (onglets.isEmpty()) {
            enregistrerOnglets()
            return
        }
        if (actifParti) activer(onglets[0]) else {
            montrerOnglets()
            enregistrerOnglets()
        }
    }

    private fun montrerOnglets() = barreOnglets.montrer(onglets, actif)

    /** Retient les onglets ouverts (et celui affiché) pour la prochaine ouverture de l'app. */
    private fun enregistrerOnglets() {
        reglages.edit()
            .putString("onglets", onglets.joinToString(",") { it.fiche.id })
            .putString("onglet_actif", if (::actif.isInitialized && actif in onglets) actif.fiche.id else null)
            .apply()
    }

    /** Retour à l'écran d'accueil ; l'éditeur reste ouvert derrière lui. */
    private fun allerAccueil() {
        startActivity(
            android.content.Intent(this, MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
    }

    // ======================= Outils =======================

    private fun choisirMode(nouveau: Mode) {
        if (nouveau != Mode.LASSO) effacerSelection()
        menuColler.visibility = View.INVISIBLE
        val anciennesCases = casesActuelles
        mode = nouveau
        if (casesActuelles !== anciennesCases) barre.mettreCases(casesActuelles) // stylo ↔ surligneur
        majBarre()
    }

    /** Met à jour ce que la barre montre : outil choisi, couleur entourée, épaisseur préréglée. */
    private fun majBarre() {
        barre.montrerMode(mode)
        barre.montrerCouleur(
            when (mode) {
                Mode.STYLO -> couleurStylo
                Mode.SURLIGNEUR -> couleurSurligneur
                Mode.GOMME, Mode.LASSO -> null
            }
        )
        barre.montrerEpaisseur(if (mode == Mode.STYLO) epaisseurMm else null)
    }

    /** Donne une couleur à l'outil choisi (le stylo si on était sur la gomme). */
    private fun appliquerCouleur(couleur: Int) {
        if (mode == Mode.GOMME || mode == Mode.LASSO) {
            effacerSelection()
            mode = Mode.STYLO
        }
        if (mode == Mode.SURLIGNEUR) {
            couleurSurligneur = couleur or 0xFF000000.toInt()
            reglages.edit().putInt("couleur_surligneur", couleurSurligneur).apply()
            refaireSurligneur()
        } else {
            couleurStylo = couleur or 0xFF000000.toInt()
            reglages.edit().putInt("couleur_stylo", couleurStylo).apply()
            changerEpaisseur(epaisseurMm)
        }
        retenirCouleurRecente(couleur)
        majBarre()
    }

    // Recrée le stylo avec une nouvelle épaisseur (les traits déjà écrits ne changent pas).
    // Les traits sont en mm de la feuille : l'épaisseur aussi.
    // (La précision du tracé est ajustée au zoom au début de chaque trait.)
    private fun changerEpaisseur(mm: Float) {
        epaisseurMm = mm
        stylo = Brush.createWithColorIntArgb(
            Outil.STYLO.famille, // stylo sensible à la pression
            couleurStylo,
            mm,                  // épaisseur, en mm
            0.01f,               // précision du tracé, en mm
        )
    }

    /** Précision du tracé (en mm) : environ 0,1 pixel d'écran, quel que soit le zoom. */
    private fun precisionActuelle(): Float = 0.1f / (pixelsParMm * vuePage.zoom)

    // Recrée le surligneur : sa couleur, rendue transparente selon l'opacité choisie.
    private fun refaireSurligneur() {
        val alpha = Math.round(opaciteSurligneur * 2.55f).coerceIn(10, 255)
        surligneur = Brush.createWithColorIntArgb(
            Outil.SURLIGNEUR.famille,
            (couleurSurligneur and 0xFFFFFF) or (alpha shl 24),
            surligneurMm, // en mm
            0.01f,
        )
    }

    private fun retenirCouleurRecente(couleur: Int) {
        couleursRecentes.removeAll { memeCouleur(it, couleur) }
        couleursRecentes.add(0, couleur or 0xFF000000.toInt())
        while (couleursRecentes.size > 8) couleursRecentes.removeAt(couleursRecentes.size - 1)
        enregistrerListe("couleurs_recentes", couleursRecentes)
    }

    /** Range une liste de couleurs dans la petite mémoire de l'app (« 123,456,… »). */
    private fun enregistrerListe(cle: String, liste: List<Int>) {
        reglages.edit().putString(cle, liste.joinToString(",")).apply()
    }

    private fun lireListe(cle: String): List<Int>? =
        reglages.getString(cle, null)?.split(",")?.mapNotNull { it.trim().toIntOrNull() }?.takeIf { it.isNotEmpty() }

    private fun formaterMm(mm: Float, decimales: Int = 2): String =
        String.format(Locale.FRANCE, "%.${decimales}f mm", mm)

    // ======================= Panneaux de réglages =======================

    private fun ouvrirPanneau(ancre: View, contenu: View) {
        val panneau = PopupWindow(contenu, WRAP_CONTENT, WRAP_CONTENT, true)
        panneau.setBackgroundDrawable(GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(14f).toFloat()
            setStroke(1, Color.rgb(210, 210, 210))
        })
        panneau.elevation = dp(8f).toFloat()
        panneau.showAsDropDown(ancre, 0, dp(6f))
    }

    private fun colonne(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val marge = dp(16f)
        setPadding(marge, marge, marge, marge)
    }

    private fun titre(texte: String) = TextView(this).apply {
        text = texte
        textSize = 16f
        setTextColor(Color.rgb(30, 30, 30))
        setPadding(0, 0, 0, dp(8f))
    }

    private fun petitTexte(texte: String) = TextView(this).apply {
        text = texte
        textSize = 13f
        setTextColor(Color.GRAY)
        setPadding(0, dp(10f), 0, 0)
    }

    /** Une ligne « curseur + valeur affichée ». */
    private fun ligneCurseur(
        maximum: Int,
        depart: Int,
        texteDe: (Int) -> String,
        quandChange: (Int) -> Unit,
    ): LinearLayout {
        val valeur = TextView(this).apply {
            text = texteDe(depart)
            setTextColor(Color.DKGRAY)
            minWidth = dp(72f)
        }
        val curseur = SeekBar(this).apply {
            max = maximum
            progress = depart
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(barre: SeekBar, cran: Int, parUtilisateur: Boolean) {
                    valeur.text = texteDe(cran)
                    quandChange(cran)
                }
                override fun onStartTrackingTouch(barre: SeekBar) {}
                override fun onStopTrackingTouch(barre: SeekBar) {}
            })
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(curseur, LinearLayout.LayoutParams(dp(280f), WRAP_CONTENT))
            addView(valeur)
        }
    }

    private fun panneauStylo(): View = colonne().apply {
        addView(titre("Épaisseur du stylo"))
        addView(ligneCurseur(nombreDePas, cranDepuisMm(epaisseurMm), { formaterMm(mmDepuisCran(it)) }) { cran ->
            val mm = mmDepuisCran(cran)
            changerEpaisseur(mm)
            reglages.edit().putFloat("epaisseur_mm", mm).apply()
            majBarre()
        })

        addView(ligneNombreCases(casesStylo, "cases_couleurs", couleursPourNouvellesCases))
        addView(petitTexte(
            "Appui long sur une case de couleur : changer sa couleur.\n" +
                "Appui long sur une épaisseur préréglée : y enregistrer l'épaisseur actuelle."
        ))
    }

    /** « Cases de couleur dans la barre : − n + » pour un outil (1 à 8 cases). */
    private fun ligneNombreCases(liste: ArrayList<Int>, cle: String, couleursNouvelles: List<Int>): View {
        val nombre = TextView(this).apply {
            text = liste.size.toString()
            textSize = 16f
            setTextColor(Color.DKGRAY)
            gravity = Gravity.CENTER
            minWidth = dp(40f)
        }
        fun changerNombre(ecart: Int) {
            if (ecart > 0 && liste.size < maxCases) {
                liste.add(couleursNouvelles[liste.size % couleursNouvelles.size])
            } else if (ecart < 0 && liste.size > 1) {
                liste.removeAt(liste.size - 1)
            } else return
            nombre.text = liste.size.toString()
            if (liste === casesActuelles) barre.mettreCases(liste)
            enregistrerListe(cle, liste)
            majBarre()
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(petitTexte("Cases de couleur dans la barre"))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(Button(context).apply { text = "−"; setOnClickListener { changerNombre(-1) } })
                addView(nombre)
                addView(Button(context).apply { text = "+"; setOnClickListener { changerNombre(+1) } })
            })
        }
    }

    private fun panneauSurligneur(): View = colonne().apply {
        addView(titre("Surligneur"))
        addView(petitTexte("Épaisseur"))
        // De 1 à 20 mm, de 1 mm en 1 mm.
        addView(ligneCurseur(19, (surligneurMm - 1f).toInt().coerceIn(0, 19), { formaterMm(it + 1f, 0) }) { cran ->
            surligneurMm = cran + 1f
            reglages.edit().putFloat("surligneur_mm", surligneurMm).apply()
            refaireSurligneur()
        })
        addView(petitTexte("Opacité"))
        // De 10 à 100 %, de 5 % en 5 %.
        addView(ligneCurseur(18, ((opaciteSurligneur - 10) / 5).coerceIn(0, 18), { "${10 + it * 5} %" }) { cran ->
            opaciteSurligneur = 10 + cran * 5
            reglages.edit().putInt("surligneur_opacite", opaciteSurligneur).apply()
            refaireSurligneur()
        })
        addView(ligneNombreCases(casesSurligneur, "cases_surligneur", couleursSurligneurPretes))
        addView(petitTexte("Couleur"))
        val cases = ArrayList<CaseCouleur>()
        fun montrerChoix() = cases.forEach { it.choisie = memeCouleur(it.couleur, couleurSurligneur) }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            for (c in couleursSurligneurPretes) {
                val case = CaseCouleur(context).apply {
                    couleur = c
                    isClickable = true
                    setOnClickListener { appliquerCouleur(c); montrerChoix() }
                }
                cases.add(case)
                addView(case, LinearLayout.LayoutParams(dp(44f), dp(48f)))
            }
            addView(Button(context).apply {
                text = "Autre…"
                setOnClickListener {
                    montrerSelecteurCouleur(this@EditeurActivity, couleurSurligneur, couleursRecentes) { nouvelle ->
                        appliquerCouleur(nouvelle)
                        montrerChoix()
                    }
                }
            })
        })
        montrerChoix()
    }

    private fun panneauGomme(): View = colonne().apply {
        addView(titre("Gomme"))

        val choixTraitEntier = RadioButton(context).apply { id = View.generateViewId(); text = "Trait entier" }
        val choixZone = RadioButton(context).apply { id = View.generateViewId(); text = "Zone" }
        addView(RadioGroup(context).apply {
            orientation = RadioGroup.HORIZONTAL
            addView(choixTraitEntier)
            addView(choixZone)
            check(if (gommeParZone) choixZone.id else choixTraitEntier.id)
            setOnCheckedChangeListener { _, idChoisi ->
                gommeParZone = idChoisi == choixZone.id
                reglages.edit().putBoolean("gomme_zone", gommeParZone).apply()
            }
        })

        addView(petitTexte("Taille"))
        // Taille de 1 à 30 mm, de 1 mm en 1 mm.
        addView(ligneCurseur(29, (tailleGommeMm - 1f).toInt().coerceIn(0, 29), { formaterMm(it + 1f, 0) }) { cran ->
            tailleGommeMm = cran + 1f
            reglages.edit().putFloat("gomme_mm", tailleGommeMm).apply()
        })

        addView(Button(context).apply {
            text = "Tout effacer la note"
            setOnClickListener {
                effacerSelection()
                page.executer(Modif(page.traits.toList(), emptyList()))
            }
        })
        addView(petitTexte("Tout effacer s'annule avec ↶.\nAstuce : maintiens le bouton du S Pen pour gommer."))
    }

    /** Le pinceau à utiliser pendant qu'on écrit : en clair si l'encre est foncée et le fond sombre. */
    private fun pinceauAffiche(pinceau: Brush, outil: Outil): Brush {
        if (outil != Outil.STYLO) return pinceau
        val affichee = couleurAffichee(pinceau.colorIntArgb, page.fond.estSombre)
        if (affichee == pinceau.colorIntArgb) return pinceau
        return Brush.createWithColorIntArgb(pinceau.family, affichee, pinceau.size, pinceau.epsilon)
    }

    private fun panneauLasso(): View = colonne().apply {
        addView(titre("Mode de sélection"))
        val choixLasso = RadioButton(context).apply { id = View.generateViewId(); text = "Lasso (à main levée)" }
        val choixRectangle = RadioButton(context).apply { id = View.generateViewId(); text = "Rectangle" }
        addView(RadioGroup(context).apply {
            orientation = RadioGroup.VERTICAL
            addView(choixLasso)
            addView(choixRectangle)
            check(if (lassoRectangle) choixRectangle.id else choixLasso.id)
            setOnCheckedChangeListener { _, idChoisi ->
                lassoRectangle = idChoisi == choixRectangle.id
                reglages.edit().putBoolean("lasso_rectangle", lassoRectangle).apply()
            }
        })
        addView(Switch(context).apply {
            text = "Inclure les objets sélectionnés partiellement"
            isChecked = lassoPartiel
            setPadding(0, dp(10f), 0, 0)
            setOnCheckedChangeListener { _, coche ->
                lassoPartiel = coche
                reglages.edit().putBoolean("lasso_partiel", lassoPartiel).apply()
            }
        })
        addView(petitTexte(
            "Entoure des traits au S Pen pour les sélectionner.\n" +
                "Fais glisser le cadre (stylet ou doigt) pour les déplacer, un coin pour les agrandir.\n" +
                "Toucher à côté du cadre : désélectionner."
        ))
    }

    // ======================= Style de la page =======================

    private fun panneauPage(): View = colonne().apply {
        addView(titre("Type de note"))
        val choixA4 = RadioButton(context).apply { id = View.generateViewId(); text = TypeNote.PAGES_A4.nom }
        val choixContinu = RadioButton(context).apply { id = View.generateViewId(); text = TypeNote.CONTINU.nom }
        addView(RadioGroup(context).apply {
            orientation = RadioGroup.HORIZONTAL
            addView(choixA4)
            addView(choixContinu)
            check(if (page.type == TypeNote.CONTINU) choixContinu.id else choixA4.id)
            setOnCheckedChangeListener { _, idChoisi ->
                page.changerType(if (idChoisi == choixContinu.id) TypeNote.CONTINU else TypeNote.PAGES_A4)
            }
        })

        addView(titre("Style de la page").apply { setPadding(0, dp(14f), 0, dp(8f)) })

        // --- Modèle : vignettes comme dans Samsung Notes ---
        val vignettes = Modele.entries.map { VignetteModele(context, it) }
        val noms = ArrayList<TextView>()
        fun montrerFond() {
            val f = page.fond
            vignettes.forEach { it.couleurFond = f.couleur; it.choisie = it.modele == f.modele }
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            for (v in vignettes) {
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    v.isClickable = true
                    v.setOnClickListener {
                        page.changerFond(page.fond.copy(modele = v.modele))
                        montrerFond()
                    }
                    addView(v, LinearLayout.LayoutParams(dp(72f), dp(96f)))
                    addView(TextView(context).apply {
                        text = v.modele.nom
                        textSize = 13f
                        setTextColor(Color.DKGRAY)
                        gravity = Gravity.CENTER
                    }.also { noms.add(it) })
                })
            }
        })

        // --- Espacement des carreaux / lignes / points : de 3 à 12 mm, de 0,5 mm en 0,5 mm ---
        addView(petitTexte("Taille des carreaux (ou écart des lignes et des points)"))
        val cranDepart = Math.round((page.fond.espacementMm - 3f) / 0.5f).coerceIn(0, 18)
        addView(ligneCurseur(18, cranDepart, { formaterMm(3f + it * 0.5f, 1) }) { cran ->
            page.changerFond(page.fond.copy(espacementMm = 3f + cran * 0.5f))
        })

        // --- Couleur du fond ---
        addView(petitTexte("Couleur du fond"))
        val cases = ArrayList<CaseCouleur>()
        fun montrerCouleur() = cases.forEach { it.choisie = memeCouleur(it.couleur, page.fond.couleur) }
        fun choisirCouleur(c: Int) {
            page.changerFond(page.fond.copy(couleur = c or 0xFF000000.toInt()))
            montrerCouleur()
            montrerFond()
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            for (c in COULEURS_PAPIER) {
                val case = CaseCouleur(context).apply {
                    couleur = c
                    isClickable = true
                    setOnClickListener { choisirCouleur(c) }
                }
                cases.add(case)
                addView(case, LinearLayout.LayoutParams(dp(42f), dp(48f)))
            }
            addView(Button(context).apply {
                text = "Autre…"
                setOnClickListener {
                    montrerSelecteurCouleur(this@EditeurActivity, page.fond.couleur, couleursRecentes) { nouvelle ->
                        retenirCouleurRecente(nouvelle)
                        choisirCouleur(nouvelle)
                    }
                }
            })
        })
        addView(petitTexte("Sur un fond sombre, l'encre noire s'affiche en clair (elle reste noire dans la note)."))
        montrerFond()
        montrerCouleur()
    }

    // ======================= Déplacer la barre =======================

    private var decalageX = 0f
    private var decalageY = 0f
    private var barreBouge = false

    private fun deplacerBarre(e: MotionEvent): Boolean {
        val origine = IntArray(2)
        racine.getLocationOnScreen(origine)
        val x = e.rawX - origine[0]
        val y = e.rawY - origine[1]
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Où est le doigt sur la poignée ?
                decalageX = e.x + barre.paddingLeft
                decalageY = e.y + barre.poignee.top
                barreBouge = false
            }
            MotionEvent.ACTION_MOVE -> {
                barreBouge = true
                placeBarre = PlaceBarre.LIBRE
                barreX = (x - decalageX).toInt()
                barreY = (y - decalageY).toInt()
                placerBarre()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (barreBouge) {
                    // Près du bord du haut ou du bas : la barre s'y colle sur toute la largeur.
                    val aimant = dp(48f)
                    placeBarre = when {
                        barreY < aimant -> PlaceBarre.HAUT
                        barreY + barre.height > racine.height - aimant -> PlaceBarre.BAS
                        else -> PlaceBarre.LIBRE
                    }
                    barreX = barreX.coerceIn(0, maxOf(0, racine.width - barre.width))
                    barreY = barreY.coerceIn(0, maxOf(0, racine.height - barre.height))
                    placerBarre()
                    reglages.edit()
                        .putString("barre_place", placeBarre.name)
                        .putInt("barre_x", barreX)
                        .putInt("barre_y", barreY)
                        .apply()
                }
            }
        }
        return true
    }

    private fun placerBarre() {
        val lp = barre.layoutParams as FrameLayout.LayoutParams
        when (placeBarre) {
            PlaceBarre.HAUT, PlaceBarre.BAS -> {
                lp.width = MATCH_PARENT
                lp.gravity = if (placeBarre == PlaceBarre.HAUT) Gravity.TOP else Gravity.BOTTOM
                lp.leftMargin = 0
                lp.topMargin = 0
            }
            PlaceBarre.LIBRE -> {
                lp.width = WRAP_CONTENT
                lp.gravity = Gravity.TOP or Gravity.START
                lp.leftMargin = barreX
                lp.topMargin = barreY
            }
        }
        barre.layoutParams = lp
        barre.arrondir(placeBarre == PlaceBarre.LIBRE)
    }

    // ======================= Toucher : écrire ou gommer =======================

    private fun estStylet(e: MotionEvent, index: Int): Boolean {
        val type = e.getToolType(index)
        return type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER
    }

    /** Gomme si l'outil « Gomme » est choisi, ou si on maintient le bouton du S Pen. */
    private fun doitGommer(e: MotionEvent, index: Int): Boolean =
        mode == Mode.GOMME ||
            e.getToolType(index) == MotionEvent.TOOL_TYPE_ERASER ||
            (e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0

    private fun gererToucher(vue: View, e: MotionEvent): Boolean {
        predicteur.record(e)
        when (e.actionMasked) {
            // Un pointeur se pose (le premier, ou un autre pendant qu'un doigt est déjà posé).
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val index = e.actionIndex
                menuColler.visibility = View.INVISIBLE
                vuePage.arreterElan() // toucher l'écran arrête la note qui glisse
                if (estStylet(e, index)) {
                    vue.requestUnbufferedDispatch(e) // reçoit chaque point du stylet sans attendre
                    if (gesteActif) finirGeste(false) // le stylet a la priorité sur les doigts
                    dernierStylet = e.eventTime
                    styletEloigne = false
                    doigtsRefuses.clear() // un « doigt » resté posé pendant qu'on écrit, c'est la paume
                    val id = e.getPointerId(index)
                    if (doitGommer(e, index)) {
                        if (pointeurGomme < 0) {
                            effacerSelection()
                            commencerGomme(id, e.getX(index), e.getY(index))
                        }
                    } else if (mode == Mode.LASSO) {
                        if (pointeurLasso < 0 && pointeurSel < 0) poserLasso(id, e.getX(index), e.getY(index))
                    } else if (vuePage.surUneFeuille(e.getX(index), e.getY(index))) {
                        val outil = if (mode == Mode.SURLIGNEUR) Outil.SURLIGNEUR else Outil.STYLO
                        val pinceau = (if (outil == Outil.SURLIGNEUR) surligneur else stylo)
                            .copy(epsilon = precisionActuelle())
                        // La bibliothèque d'encre convertit elle-même les points de l'écran en mm de la feuille.
                        val trait = encre.startStroke(
                            e, id, pinceauAffiche(pinceau, outil), vuePage.matriceEcranVersFeuille(),
                        )
                        traitsEnCours[id] = trait
                        outilsEnCours[trait] = outil
                        pinceauxReels[trait] = pinceau
                        ongletsDesTraits[trait] = actif
                        suivreTrait(id, e, index)
                    }
                } else {
                    poserDoigt(e, index)
                }
            }

            // Le stylet bouge : on gomme, ou on prolonge le trait (avec la prédiction).
            MotionEvent.ACTION_MOVE -> {
                if (pointeurLasso >= 0) {
                    val index = e.findPointerIndex(pointeurLasso)
                    if (index >= 0) {
                        for (h in 0 until e.historySize) {
                            ajouterAuLasso(e.getHistoricalX(index, h), e.getHistoricalY(index, h))
                        }
                        ajouterAuLasso(e.getX(index), e.getY(index))
                        if (hypot(e.getX(index) - lassoDepartX, e.getY(index) - lassoDepartY) > dp(8f)) lassoABouge = true
                        vuePage.montrerLasso(pointsLasso.toFloatArray(), lassoRectangle)
                    }
                    dernierStylet = e.eventTime
                }
                if (pointeurSel >= 0) {
                    val index = e.findPointerIndex(pointeurSel)
                    if (index >= 0) bougerSaisie(e.getX(index), e.getY(index))
                }
                if (pointeurGomme >= 0) {
                    val index = e.findPointerIndex(pointeurGomme)
                    if (index >= 0) {
                        for (h in 0 until e.historySize) {
                            gommerVers(e.getHistoricalX(index, h), e.getHistoricalY(index, h))
                        }
                        gommerVers(e.getX(index), e.getY(index))
                        vuePage.montrerGomme(e.getX(index), e.getY(index), rayonGommeEcran)
                    }
                }
                val fe = formeEnCours
                if (fe != null) {
                    val index = e.findPointerIndex(fe.pointeur)
                    if (index >= 0) bougerForme(fe, e.getX(index), e.getY(index))
                }
                if (pointeurSuivi >= 0) {
                    val index = e.findPointerIndex(pointeurSuivi)
                    if (index >= 0) prolongerSuivi(e, index)
                }
                if (traitsEnCours.isNotEmpty() || pointeurGomme >= 0 || fe != null) dernierStylet = e.eventTime
                reprendreDoigtsRefuses(e)
                if (gesteActif) bougerDoigts(e)
                if (traitsEnCours.isNotEmpty()) {
                    val prediction = predicteur.predict()
                    try {
                        for ((id, trait) in traitsEnCours) {
                            if (e.findPointerIndex(id) >= 0) {
                                encre.addToStroke(e, id, trait, prediction)
                            }
                        }
                    } finally {
                        prediction?.recycle()
                    }
                }
            }

            // Un pointeur se lève : on termine son trait, ou le geste de gomme.
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val id = e.getPointerId(e.actionIndex)
                if (estStylet(e, e.actionIndex)) dernierStylet = e.eventTime
                doigtsRefuses.remove(id)
                if (doigts.containsKey(id)) leverDoigt(e, id)
                if (id == pointeurGomme) finirGomme()
                val annule = (e.flags and MotionEvent.FLAG_CANCELED) != 0
                if (id == pointeurLasso) finirLasso(annule)
                if (id == pointeurSel) finirSaisie(annule)
                if (id == pointeurSuivi) arreterSuivi()
                if (formeEnCours?.pointeur == id) finirForme(annule)
                val trait = traitsEnCours.remove(id)
                if (trait != null) {
                    if ((e.flags and MotionEvent.FLAG_CANCELED) != 0) {
                        encre.cancelStroke(trait, e)
                        outilsEnCours.remove(trait)
                        pinceauxReels.remove(trait)
                        ongletsDesTraits.remove(trait)
                    } else {
                        encre.finishStroke(e, id, trait)
                    }
                }
            }

            // Le système annule le geste : on annule les traits en cours.
            MotionEvent.ACTION_CANCEL -> {
                if (gesteActif) annulerGeste() // souvent la paume, reconnue trop tard par la tablette
                doigtsRefuses.clear()
                finirGomme()
                if (pointeurLasso >= 0) finirLasso(true)
                if (pointeurSel >= 0) finirSaisie(true)
                arreterSuivi()
                if (formeEnCours != null) finirForme(true)
                for (trait in traitsEnCours.values) {
                    encre.cancelStroke(trait, e)
                    outilsEnCours.remove(trait)
                    pinceauxReels.remove(trait)
                    ongletsDesTraits.remove(trait)
                }
                traitsEnCours.clear()
            }
        }
        return true
    }

    // Appelé quand des traits sont terminés : on les range dans la page.
    override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
        for ((id, stroke) in strokes) {
            val outil = outilsEnCours.remove(id) ?: Outil.STYLO
            val reel = pinceauxReels.remove(id)
            // La note où le trait a commencé (fermée entre-temps : le trait est perdu).
            val cible = (ongletsDesTraits.remove(id) ?: actif).page ?: continue
            val vrai = if (reel != null && reel.colorIntArgb != stroke.brush.colorIntArgb) {
                Stroke(reel, stroke.inputs) // on remet la vraie couleur (le noir) dans la page
            } else stroke
            cible.executer(Modif(emptyList(), listOf(Trait(vrai, outil, cible.nouvelOrdre()))))
        }
        encre.removeFinishedStrokes(strokes.keys)
    }

    // ======================= Formes auto-redressées (V4.2a) =======================
    //
    // Pendant qu'on écrit, on garde les points du trait (en mm). Si le stylet reste immobile
    // (à quelques pixels près) pendant 0,5 s sans se lever, on essaie de reconnaître une forme.
    // Si c'en est une, le trait à main levée disparaît et la forme bien droite le remplace ;
    // tant que le stylet reste posé, elle le suit (agrandir, tourner). Elle est posée quand on lève le stylet.

    private val delaiForme = 500L

    private fun suivreTrait(id: Int, e: MotionEvent, index: Int) {
        principal.removeCallbacks(redresser)
        pointeurSuivi = id
        pointsSuivis.clear()
        sommePression = 0f
        nombrePression = 0
        arretX = e.getX(index)
        arretY = e.getY(index)
        ajouterSuivi(e.getX(index), e.getY(index), e.getPressure(index))
        principal.postDelayed(redresser, delaiForme)
    }

    private fun ajouterSuivi(xEcran: Float, yEcran: Float, pression: Float) {
        val p = vuePage.versFeuille(xEcran, yEcran)
        pointsSuivis.add(p[0])
        pointsSuivis.add(p[1])
        if (pression > 0f) {
            sommePression += pression
            nombrePression++
        }
    }

    private fun prolongerSuivi(e: MotionEvent, index: Int) {
        for (h in 0 until e.historySize) {
            ajouterSuivi(e.getHistoricalX(index, h), e.getHistoricalY(index, h), e.getHistoricalPressure(index, h))
        }
        val x = e.getX(index)
        val y = e.getY(index)
        ajouterSuivi(x, y, e.getPressure(index))
        // Le stylet a vraiment bougé : on recommence à compter les 0,5 s.
        if (hypot(x - arretX, y - arretY) > dp(5f)) {
            arretX = x
            arretY = y
            principal.removeCallbacks(redresser)
            principal.postDelayed(redresser, delaiForme)
        }
    }

    private fun arreterSuivi() {
        principal.removeCallbacks(redresser)
        pointeurSuivi = -1
        pointsSuivis.clear()
    }

    /** Le stylet est immobile depuis 0,5 s : le trait est-il une forme ? */
    private fun essayerForme() {
        val id = pointeurSuivi
        val trait = traitsEnCours[id] ?: return
        val forme = reconnaitreForme(pointsSuivis.toFloatArray()) ?: return // pas une forme : on continue d'écrire
        val outil = outilsEnCours[trait] ?: Outil.STYLO
        val reel = pinceauxReels[trait] ?: stylo
        val onglet = ongletsDesTraits[trait] ?: actif
        val vue = onglet.vue ?: return
        // Le trait à main levée disparaît…
        encre.cancelStroke(trait, null)
        traitsEnCours.remove(id)
        outilsEnCours.remove(trait)
        pinceauxReels.remove(trait)
        ongletsDesTraits.remove(trait)
        val pression = if (nombrePression > 0) sommePression / nombrePression else 0.5f
        arreterSuivi()
        // … et la forme bien droite le remplace.
        val fe = FormeEnCours(id, forme, outil, reel, pinceauAffiche(reel, outil), onglet, vue, pression)
        formeEnCours = fe
        vue.forme = forme.trait(fe.pinceauVu, null, pression)
        vue.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
    }

    /** La forme suit le stylet (qui est toujours posé). */
    private fun bougerForme(fe: FormeEnCours, xEcran: Float, yEcran: Float) {
        val p = fe.vue.versFeuille(xEcran, yEcran)
        val m = fe.forme.matricePour(p[0], p[1])
        fe.matrice = m
        fe.vue.forme = fe.forme.trait(fe.pinceauVu, m, fe.pression)
    }

    /** Le stylet se lève : la forme est posée sur la page (ou oubliée si le geste est annulé). */
    private fun finirForme(annule: Boolean) {
        val fe = formeEnCours ?: return
        formeEnCours = null
        fe.vue.forme = null
        if (annule) return
        val page = fe.onglet.page ?: return
        val stroke = fe.forme.trait(fe.pinceauReel, fe.matrice, fe.pression)
        page.executer(Modif(emptyList(), listOf(Trait(stroke, fe.outil, page.nouvelOrdre()))))
    }

    // ======================= Doigts : défiler et zoomer =======================
    //
    // Un doigt fait glisser la feuille, deux doigts zooment (pincer / écarter).
    // Pour ne pas confondre la paume avec un doigt, on ignore les doigts :
    // - pendant que le stylet écrit ou gomme ;
    // - quand le stylet vient de bouger au-dessus de l'écran (la main est alors posée).
    // Un doigt refusé est repris dès que le stylet s'est éloigné de l'écran, sans avoir à le relever.
    // Si la tablette annule le geste après coup (paume reconnue en retard), la feuille revient à sa place.

    private val doigts = LinkedHashMap<Int, PointF>() // numéro du doigt → position à l'écran
    private val doigtsRefuses = LinkedHashMap<Int, PointF>() // posés trop tôt après le stylet
    private var gesteActif = false

    // La caméra au début du geste (pour revenir en arrière si le geste est annulé).
    private var zoomAvantGeste = 1f
    private var dxAvantGeste = 0f
    private var dyAvantGeste = 0f

    // Repère du geste : la caméra et la position des doigts quand le nombre de doigts a changé.
    private var refZoom = 1f
    private var refDx = 0f
    private var refDy = 0f
    private var refCx = 0f
    private var refCy = 0f
    private var refEcart = 0f

    // Pour reconnaître un double appui du doigt (= revenir à 100 %).
    private var debutGeste = 0L
    private var gesteABouge = false
    private var plusieursDoigts = false
    private var dernierAppui = 0L
    private var dernierAppuiX = 0f
    private var dernierAppuiY = 0f

    // Le stylet : quand l'a-t-on vu pour la dernière fois (posé ou au-dessus de l'écran) ?
    // A-t-il quitté la zone de survol (éloigné de plus d'environ 1 cm) ?
    private var dernierStylet = 0L
    private var styletEloigne = true

    private fun noterSurvol(e: MotionEvent) {
        if (!estStylet(e, 0)) return
        when (e.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> styletEloigne = false
            MotionEvent.ACTION_HOVER_EXIT -> styletEloigne = true
        }
        dernierStylet = e.eventTime
    }

    private fun doigtAccepte(e: MotionEvent): Boolean {
        if (!rienEnCours()) return false
        // Stylet éloigné : presque tout de suite. Encore au-dessus de l'écran : s'il est immobile depuis 0,35 s.
        val delai = if (styletEloigne) 80 else 350
        return e.eventTime - dernierStylet > delai
    }

    private fun poserDoigt(e: MotionEvent, index: Int) {
        val id = e.getPointerId(index)
        // Lasso : un doigt posé sur la sélection la fait glisser (au lieu de faire défiler la note).
        if (!gesteActif && mode == Mode.LASSO && vuePage.selection != null && doigtAccepte(e)) {
            val s = toucheSelection(e.getX(index), e.getY(index))
            if (s != null) {
                commencerSaisie(id, e.getX(index), e.getY(index), s)
                return
            }
        }
        if (!gesteActif) {
            if (!doigtAccepte(e)) {
                doigtsRefuses[id] = PointF(e.getX(index), e.getY(index))
                return
            }
            commencerGeste(e.eventTime)
            // Lasso : un appui long du doigt sur la page propose « Coller ».
            if (mode == Mode.LASSO && presse.isNotEmpty()) {
                val x = e.getX(index)
                val y = e.getY(index)
                val debut = debutGeste
                principal.postDelayed({
                    if (gesteActif && debutGeste == debut && !gesteABouge && !plusieursDoigts && doigts.size == 1) {
                        finirGeste(false)
                        montrerMenuColler(x, y)
                    }
                }, 500)
            }
        }
        doigts[id] = PointF(e.getX(index), e.getY(index))
        suiviVitesse?.addMovement(e)
        doigtsAjoutes()
    }

    // Mesure la vitesse du doigt, pour l'élan quand on le lève.
    private var suiviVitesse: VelocityTracker? = null

    private fun commencerGeste(quand: Long) {
        gesteActif = true
        suiviVitesse?.recycle()
        suiviVitesse = VelocityTracker.obtain()
        zoomAvantGeste = vuePage.zoom
        dxAvantGeste = vuePage.decalageX
        dyAvantGeste = vuePage.decalageY
        debutGeste = quand
        gesteABouge = false
        plusieursDoigts = false
    }

    private fun doigtsAjoutes() {
        if (doigts.size > 1) {
            plusieursDoigts = true
            vuePage.debutApercu() // pincement : aperçu rapide
        }
        prendreRepere()
    }

    /** Des doigts refusés sont toujours posés : on les reprend dès que le stylet s'est éloigné. */
    private fun reprendreDoigtsRefuses(e: MotionEvent) {
        if (gesteActif || doigtsRefuses.isEmpty() || !styletEloigne || !doigtAccepte(e)) return
        commencerGeste(e.eventTime)
        gesteABouge = true // ce n'est pas un simple appui
        for (id in doigtsRefuses.keys) {
            val index = e.findPointerIndex(id)
            if (index >= 0) doigts[id] = PointF(e.getX(index), e.getY(index))
        }
        doigtsRefuses.clear()
        if (doigts.isEmpty()) gesteActif = false else doigtsAjoutes()
    }

    /** Repart de la position actuelle (quand un doigt se pose ou se lève). */
    private fun prendreRepere() {
        refZoom = vuePage.zoom
        refDx = vuePage.decalageX
        refDy = vuePage.decalageY
        val deux = doigts.values.take(2)
        refCx = deux.map { it.x }.average().toFloat()
        refCy = deux.map { it.y }.average().toFloat()
        refEcart = if (deux.size == 2) hypot(deux[0].x - deux[1].x, deux[0].y - deux[1].y) else 0f
    }

    private fun bougerDoigts(e: MotionEvent) {
        suiviVitesse?.addMovement(e)
        for ((id, position) in doigts) {
            val index = e.findPointerIndex(id)
            if (index >= 0) position.set(e.getX(index), e.getY(index))
        }
        val deux = doigts.values.take(2)
        if (deux.isEmpty()) return
        val cx = deux.map { it.x }.average().toFloat()
        val cy = deux.map { it.y }.average().toFloat()
        val ecart = if (deux.size == 2) hypot(deux[0].x - deux[1].x, deux[0].y - deux[1].y) else 0f

        // Nouveau zoom : proportionnel à l'écart entre les deux doigts.
        var z = refZoom
        if (deux.size == 2 && refEcart > 0f && ecart > 0f) z = refZoom * ecart / refEcart
        z = z.coerceIn(PageView.ZOOM_MIN, PageView.ZOOM_MAX)

        // Le point de la feuille qui était sous les doigts au départ doit rester sous les doigts.
        val fx = (refCx - refDx) / refZoom
        val fy = (refCy - refDy) / refZoom
        vuePage.regler(z, cx - fx * z, cy - fy * z)

        if (hypot(cx - refCx, cy - refCy) > dp(10f) || z != refZoom) gesteABouge = true
        if (deux.size == 2) montrerZoom()
    }

    private fun leverDoigt(e: MotionEvent, id: Int) {
        if ((e.flags and MotionEvent.FLAG_CANCELED) != 0) {
            annulerGeste() // la tablette dit que ce n'était pas un vrai doigt (paume)
            return
        }
        doigts.remove(id)
        if (doigts.isNotEmpty()) {
            prendreRepere()
            return
        }
        // Dernier doigt levé : s'il allait vite (et qu'on ne zoomait pas), la note continue sur sa lancée.
        var vx = 0f
        var vy = 0f
        val suivi = suiviVitesse
        if (suivi != null && !plusieursDoigts) {
            suivi.addMovement(e)
            val config = ViewConfiguration.get(this)
            suivi.computeCurrentVelocity(1000, config.scaledMaximumFlingVelocity.toFloat())
            vx = suivi.getXVelocity(id)
            vy = suivi.getYVelocity(id)
            if (hypot(vx, vy) < config.scaledMinimumFlingVelocity * 2f) { vx = 0f; vy = 0f }
        }
        finirGeste(true, e.eventTime, e.getX(e.actionIndex), e.getY(e.actionIndex))
        if (vx != 0f || vy != 0f) vuePage.lancer(vx, vy)
    }

    /** Fin du geste. [normal] = les doigts se sont levés (sinon : interrompu par le stylet). */
    private fun finirGeste(normal: Boolean, quand: Long = 0L, x: Float = 0f, y: Float = 0f) {
        gesteActif = false
        doigts.clear()
        suiviVitesse?.recycle()
        suiviVitesse = null
        vuePage.finApercu()
        vuePage.invalidate() // (pour remontrer le menu de la sélection, caché pendant le geste)
        if (normal) {
            // Près de 100 % ou de la pleine largeur : on s'y cale pile (comme dans Samsung Notes).
            val z = vuePage.zoom
            for (cible in listOf(1f, vuePage.zoomPleineLargeur)) {
                if (z != cible && Math.abs(z - cible) < 0.06f * cible) {
                    zoomerAutourDe(cible, vuePage.width / 2f, vuePage.height / 2f)
                    break
                }
            }

            // Un appui bref sans bouger, deux fois de suite au même endroit = page en pleine largeur.
            val appui = !gesteABouge && !plusieursDoigts && quand - debutGeste < 250
            if (appui) {
                if (quand - dernierAppui < 350 && hypot(x - dernierAppuiX, y - dernierAppuiY) < dp(40f)) {
                    zoomerAutourDe(vuePage.zoomPleineLargeur, x, y)
                    montrerZoom()
                    dernierAppui = 0L
                } else {
                    dernierAppui = quand
                    dernierAppuiX = x
                    dernierAppuiY = y
                }
            } else dernierAppui = 0L
        }
        enregistrerCamera()
        principal.removeCallbacks(cacherZoom)
        principal.postDelayed(cacherZoom, 900)
    }

    /** Le geste n'était pas voulu (paume) : la feuille revient où elle était. */
    private fun annulerGeste() {
        gesteActif = false
        doigts.clear()
        doigtsRefuses.clear()
        suiviVitesse?.recycle()
        suiviVitesse = null
        vuePage.finApercu()
        vuePage.regler(zoomAvantGeste, dxAvantGeste, dyAvantGeste)
        principal.removeCallbacks(cacherZoom)
        indicateurZoom.visibility = View.GONE
    }

    /** Change le zoom en gardant immobile le point (cx, cy) de l'écran. */
    private fun zoomerAutourDe(z: Float, cx: Float, cy: Float) {
        val fx = (cx - vuePage.decalageX) / vuePage.zoom
        val fy = (cy - vuePage.decalageY) / vuePage.zoom
        vuePage.regler(z, cx - fx * z, cy - fy * z)
    }

    /** Retient l'endroit de lecture (dans la fiche de la note ; écrit sur la tablette en quittant). */
    private fun enregistrerCamera() {
        val vue = actif.vue ?: return
        actif.fiche.positionMm = vue.hautVisibleMm
    }

    /** La petite étiquette « 150 % » au milieu de l'écran, pendant qu'on zoome. */
    private val indicateurZoom: TextView by lazy {
        TextView(this).apply {
            textSize = 18f
            setTextColor(Color.WHITE)
            val marge = dp(14f)
            setPadding(marge, dp(8f), marge, dp(8f))
            background = GradientDrawable().apply {
                setColor(Color.argb(190, 40, 40, 40))
                cornerRadius = dp(20f).toFloat()
            }
            visibility = View.GONE
        }
    }
    private val cacherZoom = Runnable { indicateurZoom.visibility = View.GONE }

    private fun montrerZoom() {
        indicateurZoom.text = "${Math.round(vuePage.zoom * 100)} %"
        indicateurZoom.visibility = View.VISIBLE
        principal.removeCallbacks(cacherZoom)
        if (!gesteActif) principal.postDelayed(cacherZoom, 900)
    }

    // ======================= Lasso =======================

    /** Personne n'écrit, ne gomme, ne trace de lasso et ne fait glisser la sélection. */
    private fun rienEnCours(): Boolean =
        traitsEnCours.isEmpty() && pointeurGomme < 0 && pointeurLasso < 0 && pointeurSel < 0 && formeEnCours == null

    /** Plus rien de sélectionné. */
    private fun effacerSelection() {
        if (!::actif.isInitialized || pointeurSel >= 0) return
        actif.vue?.selection = null
    }

    /** Épaisseur du liseré cyan (en mm de la note) : environ 3 dp à l'écran au zoom actuel. */
    private fun lisereMm(): Float = dp(3f) / (pixelsParMm * vuePage.zoom)

    /**
     * Le stylet se pose en mode lasso : sur la sélection, on l'attrape ;
     * ailleurs, on la lâche et on commence un nouveau lasso.
     */
    private fun poserLasso(id: Int, xEcran: Float, yEcran: Float) {
        val s = toucheSelection(xEcran, yEcran)
        if (s != null) {
            commencerSaisie(id, xEcran, yEcran, s)
            return
        }
        effacerSelection()
        pointeurLasso = id
        lassoDepartX = xEcran
        lassoDepartY = yEcran
        lassoABouge = false
        if (presse.isNotEmpty()) principal.postDelayed(appuiLongStylet, 500)
        pointsLasso.clear()
        ajouterAuLasso(xEcran, yEcran)
        vuePage.montrerLasso(pointsLasso.toFloatArray(), lassoRectangle)
    }

    private fun ajouterAuLasso(xEcran: Float, yEcran: Float) {
        val (x, y) = vuePage.versFeuille(xEcran, yEcran)
        if (lassoRectangle && pointsLasso.size >= 4) {
            // Rectangle : seuls comptent le point de départ et le point actuel.
            pointsLasso[2] = x
            pointsLasso[3] = y
            return
        }
        pointsLasso.add(x)
        pointsLasso.add(y)
    }

    /** Le stylet se lève : on sélectionne ce qui est dans le lasso. */
    /** Le stylet est resté immobile 0,5 s au début d'un lasso : on propose « Coller » à la place. */
    private val appuiLongStylet = Runnable {
        if (pointeurLasso >= 0 && !lassoABouge && presse.isNotEmpty()) {
            pointeurLasso = -1
            vuePage.montrerLasso(null, false)
            montrerMenuColler(lassoDepartX, lassoDepartY)
        }
    }

    private fun finirLasso(annule: Boolean) {
        principal.removeCallbacks(appuiLongStylet)
        pointeurLasso = -1
        vuePage.montrerLasso(null, false)
        if (annule || pointsLasso.size < 4) return
        val poly: FloatArray = if (lassoRectangle) {
            val x0 = pointsLasso[0]; val y0 = pointsLasso[1]
            val x1 = pointsLasso[pointsLasso.size - 2]; val y1 = pointsLasso[pointsLasso.size - 1]
            floatArrayOf(x0, y0, x1, y0, x1, y1, x0, y1)
        } else pointsLasso.toFloatArray()
        // Le rectangle qui entoure le lasso.
        var g = Float.MAX_VALUE; var h = Float.MAX_VALUE; var d = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in poly.indices step 2) {
            g = minOf(g, poly[i]); d = maxOf(d, poly[i])
            h = minOf(h, poly[i + 1]); b = maxOf(b, poly[i + 1])
        }
        // Un simple appui (lasso minuscule) ne sélectionne rien.
        if (maxOf(d - g, b - h) * pixelsParMm * vuePage.zoom < dp(8f)) return
        val choisis = page.traits.filter { it.croise(g, h, d, b) && it.dansPolygone(poly, lassoPartiel) }
        if (choisis.isNotEmpty()) vuePage.selection = Selection(choisis, lisereMm())
    }

    /**
     * Le point (x, y) de l'écran touche-t-il la sélection ?
     * Un coin → AGRANDIR (et on retient le coin opposé, qui reste fixe) ; l'intérieur du cadre → DEPLACER.
     */
    private fun toucheSelection(x: Float, y: Float): Saisie? {
        val c = vuePage.cadreEcran() ?: return null
        val portee = dp(24f).toFloat()
        vuePage.poigneeRotation()?.let { p -> if (hypot(x - p.x, y - p.y) <= portee) return Saisie.TOURNER }
        for (cx in floatArrayOf(c.left, c.right)) for (cy in floatArrayOf(c.top, c.bottom)) {
            if (hypot(x - cx, y - cy) <= portee) {
                coinEcranX = cx
                coinEcranY = cy
                ancreEcranX = if (cx == c.left) c.right else c.left
                ancreEcranY = if (cy == c.top) c.bottom else c.top
                return Saisie.AGRANDIR
            }
        }
        val marge = dp(12f)
        if (x >= c.left - marge && x <= c.right + marge && y >= c.top - marge && y <= c.bottom + marge) {
            return Saisie.DEPLACER
        }
        return null
    }

    private fun commencerSaisie(id: Int, xEcran: Float, yEcran: Float, s: Saisie) {
        pointeurSel = id
        saisie = s
        saisieBouge = false
        facteurSel = 1f
        val (x, y) = vuePage.versFeuille(xEcran, yEcran)
        departX = x
        departY = y
        if (s == Saisie.AGRANDIR) {
            vuePage.versFeuille(ancreEcranX, ancreEcranY).let { ancreX = it[0]; ancreY = it[1] }
            vuePage.versFeuille(coinEcranX, coinEcranY).let { coinX = it[0]; coinY = it[1] }
        }
        if (s == Saisie.TOURNER) {
            val cadre = vuePage.selection?.cadre
            if (cadre != null) {
                centreX = cadre.centerX()
                centreY = cadre.centerY()
            }
            angleDepart = atan2(y - centreY, x - centreX)
        }
        vuePage.debutTransfo()
        menuSel.visibility = View.INVISIBLE
    }

    private fun bougerSaisie(xEcran: Float, yEcran: Float) {
        val sel = vuePage.selection ?: return
        val (x, y) = vuePage.versFeuille(xEcran, yEcran)
        when (saisie) {
            Saisie.DEPLACER -> {
                val dx = x - departX
                val dy = y - departY
                if (hypot(dx, dy) * pixelsParMm * vuePage.zoom > dp(3f)) saisieBouge = true
                sel.transfo.setTranslate(dx, dy)
            }
            Saisie.AGRANDIR -> {
                // On garde les proportions : le facteur, c'est l'avancée du stylet le long de la diagonale.
                val vx0 = coinX - ancreX
                val vy0 = coinY - ancreY
                val longueurCarree = vx0 * vx0 + vy0 * vy0
                if (longueurCarree <= 0f) return
                var f = ((x - ancreX) * vx0 + (y - ancreY) * vy0) / longueurCarree
                // Pas plus petit que 2 mm, pas plus de 20 fois plus grand.
                val taille = maxOf(sel.cadre.width(), sel.cadre.height())
                f = f.coerceIn(if (taille > 0f) minOf(1f, 2f / taille) else 1f, 20f)
                if (Math.abs(f - 1f) > 0.005f) saisieBouge = true
                facteurSel = f
                sel.transfo.setScale(f, f, ancreX, ancreY)
            }
            Saisie.TOURNER -> {
                var deg = Math.toDegrees((atan2(y - centreY, x - centreX) - angleDepart).toDouble()).toFloat()
                deg = ((deg % 360f) + 540f) % 360f - 180f // entre -180° et 180°
                // Aimant : près de 0°, 90°, 180° ou 270°, on s'y cale pile.
                val proche = Math.round(deg / 90f) * 90f
                if (Math.abs(deg - proche) < 3f) deg = proche
                if (Math.abs(deg) > 0.5f) saisieBouge = true
                sel.transfo.setRotate(deg, centreX, centreY)
                vuePage.texteAngle = "${(Math.round(deg) + 360) % 360}°"
            }
        }
        vuePage.invalidate()
    }

    /** On lâche la sélection : les traits sont vraiment déplacés (une seule action pour ↶). */
    private fun finirSaisie(annule: Boolean) {
        pointeurSel = -1
        vuePage.texteAngle = null
        val sel = vuePage.selection ?: return
        if (annule || !saisieBouge) {
            sel.transfo.reset()
            vuePage.finTransfo()
            vuePage.invalidate()
            return
        }
        val m = Matrix(sel.transfo)
        val facteur = if (saisie == Saisie.AGRANDIR) facteurSel else 1f
        val nouveaux = sel.traits.map { it.transformer(m, facteur) }
        page.executer(Modif(sel.traits, nouveaux))
        vuePage.selection = Selection(nouveaux, lisereMm())
    }

    private fun supprimerSelection() {
        val sel = vuePage.selection ?: return
        if (!rienEnCours()) return
        effacerSelection()
        page.executer(Modif(sel.traits, emptyList()))
    }

    /** Le menu au-dessus de la sélection, comme dans Samsung Notes. */
    private fun creerMenuSelection(): LinearLayout = creerMenu(listOf(
        "Couper" to { couper() },
        "Copier" to { copier() },
        "Supprimer" to { supprimerSelection() },
        "Modifier le style" to { ouvrirStyle() },
    ))

    /** Un petit menu flottant : une rangée de mots à toucher. */
    private fun creerMenu(choix: List<Pair<String, () -> Unit>>): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(16f).toFloat()
            setStroke(1, Color.rgb(220, 220, 220))
        }
        elevation = dp(6f).toFloat()
        setPadding(dp(6f), 0, dp(6f), 0)
        visibility = View.INVISIBLE
        for ((mot, action) in choix) {
            addView(TextView(context).apply {
                text = mot
                textSize = 16f
                setTextColor(Color.rgb(30, 30, 30))
                gravity = Gravity.CENTER
                minHeight = dp(48f)
                setPadding(dp(12f), 0, dp(12f), 0)
                isClickable = true
                setOnClickListener { action() }
            })
        }
    }

    private fun copier() {
        val sel = vuePage.selection ?: return
        presse = sel.traits.toList()
        Toast.makeText(this, "Copié : appui long sur la page pour coller", Toast.LENGTH_SHORT).show()
    }

    private fun couper() {
        val sel = vuePage.selection ?: return
        if (!rienEnCours()) return
        presse = sel.traits.toList()
        supprimerSelection()
    }

    /** Le menu « Coller », juste au-dessus du point (x, y) de l'écran. */
    private fun montrerMenuColler(x: Float, y: Float) {
        collerX = x
        collerY = y
        menuColler.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val l = menuColler.measuredWidth.toFloat()
        val h = menuColler.measuredHeight.toFloat()
        menuColler.translationX = (x - l / 2f).coerceIn(0f, maxOf(0f, racine.width - l))
        menuColler.translationY = (y - h - dp(16f)).let { if (it < 0f) y + dp(16f) else it }
        menuColler.visibility = View.VISIBLE
    }

    /** Colle ce qui a été copié, centré là où on a fait l'appui long ; le collage reste sélectionné. */
    private fun coller() {
        menuColler.visibility = View.INVISIBLE
        if (presse.isEmpty() || !rienEnCours()) return
        val (x, y) = vuePage.versFeuille(collerX, collerY)
        val g = presse.minOf { it.gauche }
        val h = presse.minOf { it.haut }
        val d = presse.maxOf { it.droite }
        val b = presse.maxOf { it.bas }
        val m = Matrix().apply { setTranslate(x - (g + d) / 2f, y - (h + b) / 2f) }
        // Les traits collés passent au-dessus des autres, dans le même ordre entre eux.
        val nouveaux = presse.sortedBy { it.ordre }.map { it.transformer(m, 1f, page.nouvelOrdre()) }
        page.executer(Modif(emptyList(), nouveaux))
        if (mode != Mode.LASSO) choisirMode(Mode.LASSO)
        vuePage.selection = Selection(nouveaux, lisereMm())
    }

    /**
     * « Modifier le style » : épaisseur et couleur des traits sélectionnés, vues tout de suite sur la page.
     * Terminé = on garde (une seule action pour ↶) ; Annuler (ou toucher à côté) = tout revient comme avant.
     */
    private fun ouvrirStyle() {
        val sel = vuePage.selection ?: return
        if (!rienEnCours()) return
        val originaux = sel.traits
        var actuels = originaux
        var couleur: Int? = null
        var mm: Float? = null
        var termine = false

        fun appliquer() {
            val nouveaux = originaux.map { it.avecStyle(couleur, mm) }
            for (i in nouveaux.indices) {
                if (actuels[i] !== nouveaux[i]) page.remplacer(actuels[i], listOf(nouveaux[i]))
            }
            actuels = nouveaux
            vuePage.selection = Selection(actuels, lisereMm())
        }

        val contenu = colonne().apply {
            addView(titre("Modifier le style"))
            val premierStylo = originaux.firstOrNull { it.outil == Outil.STYLO }
            if (premierStylo != null) {
                addView(petitTexte("Épaisseur (stylo)"))
                val depart = cranDepuisMm(premierStylo.stroke.brush.size)
                addView(ligneCurseur(nombreDePas, depart, { formaterMm(mmDepuisCran(it)) }) { cran ->
                    mm = mmDepuisCran(cran)
                    appliquer()
                })
            }
            addView(petitTexte("Couleur"))
            val couleurs = (casesStylo + couleursPourNouvellesCases).distinctBy { it and 0xFFFFFF }.take(9)
            val cases = ArrayList<CaseCouleur>()
            fun montrerChoix() = cases.forEach { c -> c.choisie = couleur != null && memeCouleur(c.couleur, couleur!!) }
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                for (c in couleurs) {
                    val case = CaseCouleur(context).apply {
                        this.couleur = c
                        isClickable = true
                        setOnClickListener { couleur = c; appliquer(); montrerChoix() }
                    }
                    cases.add(case)
                    addView(case, LinearLayout.LayoutParams(dp(40f), dp(48f)))
                }
                addView(Button(context).apply {
                    text = "Autre…"
                    setOnClickListener {
                        val depart = couleur ?: originaux.first().stroke.brush.colorIntArgb
                        montrerSelecteurCouleur(this@EditeurActivity, depart, couleursRecentes) { nouvelle ->
                            retenirCouleurRecente(nouvelle)
                            couleur = nouvelle
                            appliquer()
                            montrerChoix()
                        }
                    }
                })
            })
        }
        val panneau = PopupWindow(contenu, WRAP_CONTENT, WRAP_CONTENT, true)
        contenu.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(12f), 0, 0)
            addView(Button(context).apply { text = "Annuler"; setOnClickListener { panneau.dismiss() } })
            addView(Button(context).apply {
                text = "Terminé"
                setOnClickListener { termine = true; panneau.dismiss() }
            })
        })
        panneau.setBackgroundDrawable(GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(18f).toFloat()
            setStroke(1, Color.rgb(210, 210, 210))
        })
        panneau.elevation = dp(8f).toFloat()
        panneau.setOnDismissListener {
            styleOuvert = false
            vuePage.attenuer = false
            val changes = originaux.indices.filter { actuels[it] !== originaux[it] }
            if (termine) {
                if (changes.isNotEmpty()) {
                    page.memoriser(Modif(changes.map { originaux[it] }, changes.map { actuels[it] }))
                }
            } else {
                for (i in changes) page.remplacer(actuels[i], listOf(originaux[i]))
                actuels = originaux
                vuePage.selection = Selection(originaux, lisereMm())
            }
            vuePage.invalidate()
        }
        styleOuvert = true
        vuePage.attenuer = true
        menuSel.visibility = View.INVISIBLE
        // Au-dessus de la sélection s'il y a la place, sinon en dessous.
        contenu.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val origine = IntArray(2)
        racine.getLocationOnScreen(origine)
        val c = vuePage.cadreEcran()
        val h = contenu.measuredHeight
        var y = if (c != null) (c.top - vuePage.hauteurTige).toInt() - h - dp(12f) else dp(70f)
        if (y < dp(60f) && c != null) y = c.bottom.toInt() + dp(12f)
        y = y.coerceIn(0, maxOf(0, racine.height - h))
        panneau.showAtLocation(racine, Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, origine[1] + y)
    }

    /** Place le menu au-dessus du cadre (en dessous s'il n'y a pas la place), ou le cache. */
    private fun placerMenuSelection() {
        val c = if (pointeurSel < 0 && !gesteActif && !styleOuvert) vuePage.cadreEcran() else null
        if (c == null) {
            if (menuSel.visibility != View.INVISIBLE) menuSel.visibility = View.INVISIBLE
            return
        }
        val l = menuSel.width.toFloat()
        val h = menuSel.height.toFloat()
        val ecart = dp(12f)
        val haut = if (placeBarre == PlaceBarre.HAUT) barre.bottom.toFloat() else 0f
        // Au-dessus de la poignée de rotation, ou sous le cadre s'il n'y a pas la place.
        var y = c.top - vuePage.hauteurTige - vuePage.rayonRotation - h - ecart
        if (y < haut + dp(4f)) y = c.bottom + ecart
        y = y.coerceIn(0f, maxOf(0f, racine.height - h))
        val x = (c.centerX() - l / 2f).coerceIn(dp(8f).toFloat(), maxOf(dp(8f).toFloat(), racine.width - l - dp(8f)))
        menuSel.translationX = x
        menuSel.translationY = y
        if (menuSel.visibility != View.VISIBLE) menuSel.visibility = View.VISIBLE
    }

    // ======================= Gomme =======================

    /** (xEcran, yEcran) : où le stylet touche l'écran, en pixels. */
    private fun commencerGomme(pointeur: Int, xEcran: Float, yEcran: Float) {
        pointeurGomme = pointeur
        gommeRetires.clear()
        gommeAjoutes.clear()
        val (x, y) = vuePage.versFeuille(xEcran, yEcran)
        gommeX = x
        gommeY = y
        gommerEn(x, y)
        vuePage.montrerGomme(xEcran, yEcran, rayonGommeEcran)
    }

    /** Fait glisser la gomme jusqu'au point (xEcran, yEcran) de l'écran, par petits pas pour ne rien sauter. */
    private fun gommerVers(xEcran: Float, yEcran: Float) {
        val (x, y) = vuePage.versFeuille(xEcran, yEcran)
        val distance = hypot(x - gommeX, y - gommeY)
        val pas = maxOf(rayonGommeMm / 2f, 0.01f)
        val nombre = ceil(distance / pas).toInt()
        for (k in 1..nombre) {
            val t = k.toFloat() / nombre
            gommerEn(gommeX + t * (x - gommeX), gommeY + t * (y - gommeY))
        }
        gommeX = x
        gommeY = y
    }

    /** Gomme autour du point (x, y) de la feuille, en mm. */
    private fun gommerEn(x: Float, y: Float) {
        val rayon = rayonGommeMm
        var change = false
        for (t in page.traits.toList()) {
            val restes: List<Trait> = when {
                gommeParZone -> t.decouper(x, y, rayon) ?: continue
                t.estTouche(x, y, rayon) -> emptyList()
                else -> continue
            }
            page.remplacer(t, restes)
            // Un morceau créé pendant ce même geste puis gommé : il n'a jamais vraiment existé.
            if (!gommeAjoutes.remove(t)) gommeRetires.add(t)
            gommeAjoutes.addAll(restes)
            change = true
        }
        if (change) vuePage.invalidate()
    }

    /** Fin du geste : tout ce qui a été gommé s'annule d'un seul coup avec ↶. */
    private fun finirGomme() {
        if (pointeurGomme < 0) return
        pointeurGomme = -1
        vuePage.cacherGomme()
        page.memoriser(Modif(gommeRetires.toList(), gommeAjoutes.toList()))
        gommeRetires.clear()
        gommeAjoutes.clear()
    }

    // ======================= Sauvegarde =======================

    /** Lit la note de l'onglet [o] dans [p]. */
    private fun chargerPage(o: Onglet, p: Page) {
        val fichierPage = Bibliotheque.fichierNote(o.fiche.id)
        val secours = File(fichierPage.path + ".bak")
        // Lu dans la file d'attente du disque : on attend la fin d'une sauvegarde encore en cours.
        val lus = try {
            Disque.attendre { Sauvegarde.lire(fichierPage) }
        } catch (erreur: Exception) {
            // Fichier abîmé : on le met de côté (sans l'effacer) et on essaie la copie de secours.
            fichierPage.renameTo(File(fichierPage.parentFile, "note-abimee-${System.currentTimeMillis()}.notes"))
            try {
                Disque.attendre { Sauvegarde.lire(secours) }?.also {
                    Toast.makeText(this, "Page récupérée depuis la copie de secours", Toast.LENGTH_LONG).show()
                }
            } catch (erreur2: Exception) {
                Toast.makeText(this, "Impossible de relire la page enregistrée", Toast.LENGTH_LONG).show()
                null
            }
        }
        if (lus != null) {
            p.charger(lus.traits, lus.fond, lus.type)
            // Ancienne page en pixels, convertie en mm : on l'enregistre dans le nouveau format
            // (l'ancien fichier reste dans la copie de secours « .bak »).
            if (lus.converti) planifierSauvegarde(o)
        }
    }

    private fun planifierSauvegarde(o: Onglet) {
        o.modifsNonSauvees = true
        o.vignettePerimee = true
        principal.removeCallbacks(o.sauverPlusTard)
        principal.postDelayed(o.sauverPlusTard, 1000) // 1 s après la dernière modification
    }

    private fun sauverMaintenant(o: Onglet) {
        principal.removeCallbacks(o.sauverPlusTard)
        val p = o.page ?: return
        if (!o.modifsNonSauvees) return
        o.modifsNonSauvees = false
        o.fiche.modifiee = System.currentTimeMillis()
        val copie = ArrayList(p.traits)
        val fond = p.fond
        val type = p.type
        val fichier = Bibliotheque.fichierNote(o.fiche.id)
        Disque.file.execute {
            try {
                Sauvegarde.ecrire(fichier, copie, fond, type)
            } catch (erreur: Exception) {
                principal.post {
                    if (o.page != null) o.modifsNonSauvees = true
                    Toast.makeText(this, "La sauvegarde a échoué : ${erreur.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** Nouvel aperçu pour l'écran d'accueil, si la note a changé (écrit sur la tablette juste après). */
    private fun refaireVignette(o: Onglet) {
        val p = o.page ?: return
        if (!o.vignettePerimee) return
        o.vignettePerimee = false
        Bibliotheque.changerVignette(o.fiche.id, Vignettes.dessiner(ArrayList(p.traits), p.fond))
    }
}
