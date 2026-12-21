package fr.notesprepa

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** L'outil choisi dans la barre. */
enum class Mode { STYLO, SURLIGNEUR, GOMME, LASSO }

/**
 * La barre d'outils : poignée, stylo, surligneur, gomme, lasso, annuler/rétablir,
 * cases de couleur, 2 épaisseurs préréglées, et le style de la page (📄).
 * (Le retour à l'accueil 🏠 est dans la rangée d'onglets, au-dessus.)
 * Elle ne fait que l'affichage : ce que font les boutons est décidé dans EditeurActivity.
 */
class BarreOutils(context: Context) : LinearLayout(context) {

    /** La poignée « ⠿ » : on la fait glisser pour déplacer la barre. */
    val poignee: TextView = TextView(context).apply {
        text = "⠿"
        textSize = 22f
        setTextColor(Color.GRAY)
        gravity = Gravity.CENTER
        minWidth = context.dp(36f)
        minHeight = context.dp(48f)
    }
    val boutonStylo = bouton("✏️")
    val boutonSurligneur = bouton("🖍️")
    val boutonGomme = bouton("🧽")
    val boutonLasso = bouton("➰")
    val boutonAnnuler = bouton("↶")
    val boutonRetablir = bouton("↷")
    val boutonPage = bouton("📄")

    /** Les cases de couleur (leur nombre change). */
    private val zoneCouleurs = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val casesCouleur = ArrayList<CaseCouleur>()

    /** Les 2 épaisseurs préréglées. */
    val casesEpaisseur = List(2) {
        CaseEpaisseur(context).apply {
            isClickable = true
            isLongClickable = true
            layoutParams = LinearLayout.LayoutParams(context.dp(52f), context.dp(48f))
        }
    }

    /** Ce qui se passe quand on touche (ou maintient) une case de couleur : on reçoit son numéro. */
    var quandCaseTouchee: ((Int) -> Unit)? = null
    var quandCaseMaintenue: ((Int) -> Unit)? = null

    private val fond = GradientDrawable().apply {
        setColor(Color.argb(245, 248, 248, 248))
        setStroke(1, Color.rgb(215, 215, 215))
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        background = fond
        elevation = context.dp(4f).toFloat()
        val marge = context.dp(4f)
        setPadding(marge, 0, marge, 0)

        addView(poignee)
        addView(boutonStylo)
        addView(boutonSurligneur)
        addView(boutonGomme)
        addView(boutonLasso)
        addView(separateur())
        addView(boutonAnnuler)
        addView(boutonRetablir)
        addView(separateur())
        addView(zoneCouleurs)
        addView(separateur())
        casesEpaisseur.forEach { addView(it) }
        addView(separateur())
        addView(boutonPage)
    }

    /** Recrée les cases de couleur. */
    fun mettreCases(couleurs: List<Int>) {
        zoneCouleurs.removeAllViews()
        casesCouleur.clear()
        couleurs.forEachIndexed { numero, couleur ->
            val case = CaseCouleur(context).apply {
                this.couleur = couleur
                isClickable = true
                isLongClickable = true
                setOnClickListener { quandCaseTouchee?.invoke(numero) }
                setOnLongClickListener { quandCaseMaintenue?.invoke(numero); true }
            }
            casesCouleur.add(case)
            zoneCouleurs.addView(case, LinearLayout.LayoutParams(context.dp(42f), context.dp(48f)))
        }
    }

    /** Entoure la case dont la couleur est celle de l'outil (aucune si null). */
    fun montrerCouleur(couleur: Int?) {
        for (case in casesCouleur) {
            case.choisie = couleur != null && memeCouleur(case.couleur, couleur)
        }
    }

    /** Met en valeur la case d'épaisseur égale à [mm] (aucune si null). */
    fun montrerEpaisseur(mm: Float?) {
        for (case in casesEpaisseur) {
            case.choisie = mm != null && Math.abs(case.mm - mm) < 0.001f
        }
    }

    /** Barre collée en haut ou en bas (coins droits) ou flottante (coins arrondis). */
    fun arrondir(flottante: Boolean) {
        fond.cornerRadius = if (flottante) context.dp(14f).toFloat() else 0f
        invalidate()
    }

    fun montrerMode(mode: Mode) {
        boutonStylo.background = fondBouton(mode == Mode.STYLO)
        boutonSurligneur.background = fondBouton(mode == Mode.SURLIGNEUR)
        boutonGomme.background = fondBouton(mode == Mode.GOMME)
        boutonLasso.background = fondBouton(mode == Mode.LASSO)
    }

    fun montrerHistorique(peutAnnuler: Boolean, peutRetablir: Boolean) {
        boutonAnnuler.isEnabled = peutAnnuler
        boutonAnnuler.alpha = if (peutAnnuler) 1f else 0.3f
        boutonRetablir.isEnabled = peutRetablir
        boutonRetablir.alpha = if (peutRetablir) 1f else 0.3f
    }

    private fun bouton(texte: String): TextView = TextView(context).apply {
        text = texte
        textSize = 20f
        setTextColor(Color.rgb(40, 40, 40))
        gravity = Gravity.CENTER
        minWidth = context.dp(48f)
        minHeight = context.dp(48f)
        val marge = context.dp(6f)
        setPadding(marge, 0, marge, 0)
        isClickable = true
        background = fondBouton(false)
    }

    private fun fondBouton(choisi: Boolean) = GradientDrawable().apply {
        cornerRadius = context.dp(10f).toFloat()
        setColor(if (choisi) Color.rgb(214, 228, 255) else Color.TRANSPARENT)
    }

    private fun separateur() = View(context).apply {
        setBackgroundColor(Color.rgb(210, 210, 210))
        layoutParams = LinearLayout.LayoutParams(context.dp(1f), context.dp(28f)).apply {
            leftMargin = context.dp(5f)
            rightMargin = context.dp(5f)
        }
    }
}

/** Deux couleurs sont-elles les mêmes (sans tenir compte de la transparence) ? */
fun memeCouleur(a: Int, b: Int): Boolean = (a and 0xFFFFFF) == (b and 0xFFFFFF)
