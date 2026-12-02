package fr.notesprepa

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** L'outil choisi dans la barre. */
enum class Mode { STYLO, GOMME }

/**
 * La barre d'outils : une poignée pour la déplacer, le stylo, la gomme, annuler et rétablir.
 * Elle ne fait que l'affichage : ce que font les boutons est décidé dans MainActivity.
 */
class BarreOutils(context: Context) : LinearLayout(context) {

    /** La poignée « ⠿ » : on la fait glisser pour déplacer la barre. */
    val poignee: TextView = TextView(context).apply {
        text = "⠿"
        textSize = 22f
        setTextColor(Color.GRAY)
        gravity = Gravity.CENTER
        minWidth = context.dp(40f)
        minHeight = context.dp(48f)
    }
    val boutonStylo = bouton("✏️ Stylo")
    val boutonGomme = bouton("🧽 Gomme")
    val boutonAnnuler = bouton("↶")
    val boutonRetablir = bouton("↷")

    private val fond = GradientDrawable().apply {
        setColor(Color.argb(245, 248, 248, 248))
        setStroke(1, Color.rgb(215, 215, 215))
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        background = fond
        elevation = context.dp(4f).toFloat()
        val marge = context.dp(6f)
        setPadding(marge, 0, marge, 0)

        addView(poignee)
        addView(boutonStylo)
        addView(boutonGomme)
        addView(separateur())
        addView(boutonAnnuler)
        addView(boutonRetablir)
    }

    /** Barre collée en haut ou en bas (coins droits) ou flottante (coins arrondis). */
    fun arrondir(flottante: Boolean) {
        fond.cornerRadius = if (flottante) context.dp(14f).toFloat() else 0f
        invalidate()
    }

    fun montrerMode(mode: Mode) {
        boutonStylo.background = fondBouton(mode == Mode.STYLO)
        boutonGomme.background = fondBouton(mode == Mode.GOMME)
    }

    fun montrerHistorique(peutAnnuler: Boolean, peutRetablir: Boolean) {
        boutonAnnuler.isEnabled = peutAnnuler
        boutonAnnuler.alpha = if (peutAnnuler) 1f else 0.3f
        boutonRetablir.isEnabled = peutRetablir
        boutonRetablir.alpha = if (peutRetablir) 1f else 0.3f
    }

    private fun bouton(texte: String): TextView = TextView(context).apply {
        text = texte
        textSize = 16f
        setTextColor(Color.rgb(40, 40, 40))
        gravity = Gravity.CENTER
        minWidth = context.dp(48f)
        minHeight = context.dp(48f)
        val marge = context.dp(12f)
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
            leftMargin = context.dp(6f)
            rightMargin = context.dp(6f)
        }
    }
}
