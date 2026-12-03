package fr.notesprepa

import android.app.Activity
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.hypot
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.brush.Brush
import androidx.ink.strokes.Stroke
import androidx.input.motionprediction.MotionEventPredictor

/**
 * V2.3 : une page où l'on écrit au S Pen, sauvegardée automatiquement.
 * - Barre d'outils : stylo, surligneur, gomme (trait entier ou zone), annuler, rétablir,
 *   cases de couleur (appui long = changer la couleur), 2 épaisseurs préréglées (appui long = enregistrer).
 *   📄 = style de la page : carreaux, lignes, points ou vierge, espacement, couleur du fond.
 *   On la déplace avec la poignée « ⠿ ».
 * - Maintenir le bouton du S Pen = gomme temporaire.
 * - Seul le stylet écrit : le doigt et la paume sont ignorés.
 */
class MainActivity : Activity(), InProgressStrokesFinishedListener {

    private val page = Page()
    private lateinit var vuePage: PageView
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

    // ---------- Gomme ----------
    private var gommeParZone = false
    private var tailleGommeMm = 6f
    private val rayonGomme: Float get() = tailleGommeMm / 2f * pixelsParMm

    private var pointeurGomme = -1 // numéro du pointeur qui gomme (-1 = personne)
    private var gommeX = 0f
    private var gommeY = 0f
    private val gommeRetires = ArrayList<Trait>()
    private val gommeAjoutes = LinkedHashSet<Trait>()

    // ---------- Sauvegarde ----------
    private val fichierPage: File by lazy { File(filesDir, "page.notes") }
    private val disque = Executors.newSingleThreadExecutor() // écrit le fichier sans bloquer l'écriture
    private val principal = Handler(Looper.getMainLooper())
    private val sauverPlusTard = Runnable { sauverMaintenant() }
    private var modifsNonSauvees = false

    // ---------- Position de la barre ----------
    private enum class PlaceBarre { HAUT, BAS, LIBRE }
    private var placeBarre = PlaceBarre.HAUT
    private var barreX = 0
    private var barreY = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Petite mémoire de l'app : réglages des outils et position de la barre.
        reglages = getSharedPreferences("reglages", MODE_PRIVATE)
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
        placeBarre = runCatching { PlaceBarre.valueOf(reglages.getString("barre_place", "HAUT")!!) }
            .getOrDefault(PlaceBarre.HAUT)
        barreX = reglages.getInt("barre_x", 0)
        barreY = reglages.getInt("barre_y", 0)
        changerEpaisseur(epaisseurMm)
        refaireSurligneur()

        chargerPage()
        page.auChangement = {
            vuePage.invalidate()
            barre.montrerHistorique(page.peutAnnuler, page.peutRetablir)
            planifierSauvegarde()
        }

        vuePage = PageView(this, page)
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
        barre.boutonPage.setOnClickListener { ouvrirPanneau(it, panneauPage()) }
        barre.boutonAnnuler.setOnClickListener { if (pointeurGomme < 0) page.annuler() }
        barre.boutonRetablir.setOnClickListener { if (pointeurGomme < 0) page.retablir() }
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
        barre.montrerHistorique(page.peutAnnuler, page.peutRetablir)

        // Empilement : la feuille, puis l'encre en cours par-dessus, puis la barre d'outils.
        racine = FrameLayout(this)
        racine.addView(vuePage, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        racine.addView(encre, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        racine.addView(barre, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        placerBarre()
        setContentView(racine)

        predicteur = MotionEventPredictor.newInstance(encre)
        encre.setOnTouchListener { vue, evenement -> gererToucher(vue, evenement) }
        encre.eagerInit() // prépare le dessin tout de suite : pas de retard au premier trait
    }

    override fun onPause() {
        super.onPause()
        sauverMaintenant() // on quitte l'app (ou on change d'appli) : on enregistre tout de suite
    }

    // ======================= Outils =======================

    private fun choisirMode(nouveau: Mode) {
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
                Mode.GOMME -> null
            }
        )
        barre.montrerEpaisseur(if (mode == Mode.STYLO) epaisseurMm else null)
    }

    /** Donne une couleur à l'outil choisi (le stylo si on était sur la gomme). */
    private fun appliquerCouleur(couleur: Int) {
        if (mode == Mode.GOMME) mode = Mode.STYLO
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
    private fun changerEpaisseur(mm: Float) {
        epaisseurMm = mm
        stylo = Brush.createWithColorIntArgb(
            Outil.STYLO.famille, // stylo sensible à la pression
            couleurStylo,
            mm * pixelsParMm,    // épaisseur, en pixels
            0.1f,                // précision du tracé
        )
    }

    // Recrée le surligneur : sa couleur, rendue transparente selon l'opacité choisie.
    private fun refaireSurligneur() {
        val alpha = Math.round(opaciteSurligneur * 2.55f).coerceIn(10, 255)
        surligneur = Brush.createWithColorIntArgb(
            Outil.SURLIGNEUR.famille,
            (couleurSurligneur and 0xFFFFFF) or (alpha shl 24),
            surligneurMm * pixelsParMm,
            0.1f,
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
                    montrerSelecteurCouleur(this@MainActivity, couleurSurligneur, couleursRecentes) { nouvelle ->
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
            text = "Tout effacer la page"
            setOnClickListener { page.executer(Modif(page.traits.toList(), emptyList())) }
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

    // ======================= Style de la page =======================

    private val couleursFondPretes = listOf(
        Color.WHITE,                // blanc
        Color.rgb(251, 247, 233),   // papier jaune (comme Goodnotes)
        Color.rgb(236, 236, 236),   // gris clair (comme Samsung Notes)
        Color.rgb(246, 228, 214),   // beige
        Color.rgb(246, 222, 224),   // rose pâle
        Color.rgb(209, 224, 229),   // bleu-gris
        Color.rgb(43, 47, 51),      // ardoise
        Color.BLACK,                // noir
    )

    private fun panneauPage(): View = colonne().apply {
        addView(titre("Style de la page"))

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
            for (c in couleursFondPretes) {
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
                    montrerSelecteurCouleur(this@MainActivity, page.fond.couleur, couleursRecentes) { nouvelle ->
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
                if (estStylet(e, index)) {
                    vue.requestUnbufferedDispatch(e) // reçoit chaque point du stylet sans attendre
                    val id = e.getPointerId(index)
                    if (doitGommer(e, index)) {
                        if (pointeurGomme < 0) commencerGomme(id, e.getX(index), e.getY(index))
                    } else {
                        val outil = if (mode == Mode.SURLIGNEUR) Outil.SURLIGNEUR else Outil.STYLO
                        val pinceau = if (outil == Outil.SURLIGNEUR) surligneur else stylo
                        val trait = encre.startStroke(e, id, pinceauAffiche(pinceau, outil))
                        traitsEnCours[id] = trait
                        outilsEnCours[trait] = outil
                        pinceauxReels[trait] = pinceau
                    }
                }
            }

            // Le stylet bouge : on gomme, ou on prolonge le trait (avec la prédiction).
            MotionEvent.ACTION_MOVE -> {
                if (pointeurGomme >= 0) {
                    val index = e.findPointerIndex(pointeurGomme)
                    if (index >= 0) {
                        for (h in 0 until e.historySize) {
                            gommerVers(e.getHistoricalX(index, h), e.getHistoricalY(index, h))
                        }
                        gommerVers(e.getX(index), e.getY(index))
                        vuePage.montrerGomme(gommeX, gommeY, rayonGomme)
                    }
                }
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
                if (id == pointeurGomme) finirGomme()
                val trait = traitsEnCours.remove(id)
                if (trait != null) {
                    if ((e.flags and MotionEvent.FLAG_CANCELED) != 0) {
                        encre.cancelStroke(trait, e)
                        outilsEnCours.remove(trait)
                        pinceauxReels.remove(trait)
                    } else {
                        encre.finishStroke(e, id, trait)
                    }
                }
            }

            // Le système annule le geste : on annule les traits en cours.
            MotionEvent.ACTION_CANCEL -> {
                finirGomme()
                for (trait in traitsEnCours.values) {
                    encre.cancelStroke(trait, e)
                    outilsEnCours.remove(trait)
                    pinceauxReels.remove(trait)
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
            val vrai = if (reel != null && reel.colorIntArgb != stroke.brush.colorIntArgb) {
                Stroke(reel, stroke.inputs) // on remet la vraie couleur (le noir) dans la page
            } else stroke
            page.executer(Modif(emptyList(), listOf(Trait(vrai, outil, page.nouvelOrdre()))))
        }
        encre.removeFinishedStrokes(strokes.keys)
    }

    // ======================= Gomme =======================

    private fun commencerGomme(pointeur: Int, x: Float, y: Float) {
        pointeurGomme = pointeur
        gommeRetires.clear()
        gommeAjoutes.clear()
        gommeX = x
        gommeY = y
        gommerEn(x, y)
        vuePage.montrerGomme(x, y, rayonGomme)
    }

    /** Fait glisser la gomme jusqu'à (x, y), par petits pas pour ne rien sauter. */
    private fun gommerVers(x: Float, y: Float) {
        val distance = hypot(x - gommeX, y - gommeY)
        val pas = maxOf(rayonGomme / 2f, 1f)
        val nombre = ceil(distance / pas).toInt()
        for (k in 1..nombre) {
            val t = k.toFloat() / nombre
            gommerEn(gommeX + t * (x - gommeX), gommeY + t * (y - gommeY))
        }
        gommeX = x
        gommeY = y
    }

    private fun gommerEn(x: Float, y: Float) {
        val rayon = rayonGomme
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

    private fun chargerPage() {
        val secours = File(fichierPage.path + ".bak")
        val lus = try {
            Sauvegarde.lire(fichierPage)
        } catch (erreur: Exception) {
            // Fichier abîmé : on le met de côté (sans l'effacer) et on essaie la copie de secours.
            fichierPage.renameTo(File(filesDir, "page-abimee-${System.currentTimeMillis()}.notes"))
            try {
                Sauvegarde.lire(secours)?.also {
                    Toast.makeText(this, "Page récupérée depuis la copie de secours", Toast.LENGTH_LONG).show()
                }
            } catch (erreur2: Exception) {
                Toast.makeText(this, "Impossible de relire la page enregistrée", Toast.LENGTH_LONG).show()
                null
            }
        }
        if (lus != null) page.charger(lus.traits, lus.fond)
    }

    private fun planifierSauvegarde() {
        modifsNonSauvees = true
        principal.removeCallbacks(sauverPlusTard)
        principal.postDelayed(sauverPlusTard, 1000) // 1 s après la dernière modification
    }

    private fun sauverMaintenant() {
        principal.removeCallbacks(sauverPlusTard)
        if (!modifsNonSauvees) return
        modifsNonSauvees = false
        val copie = ArrayList(page.traits)
        val fond = page.fond
        val ppm = pixelsParMm
        disque.execute {
            try {
                Sauvegarde.ecrire(fichierPage, copie, fond, ppm)
            } catch (erreur: Exception) {
                principal.post {
                    modifsNonSauvees = true
                    Toast.makeText(this, "La sauvegarde a échoué : ${erreur.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
