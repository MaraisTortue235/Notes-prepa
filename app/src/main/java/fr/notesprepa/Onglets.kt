package fr.notesprepa

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Une note ouverte dans un onglet de l'éditeur.
 * - [page] : son contenu (traits + historique annuler/rétablir) ;
 * - [vue] : son affichage, qui garde sa caméra (zoom, position) quand on change d'onglet.
 * Pour ne pas remplir la mémoire, un onglet resté longtemps sans servir est « endormi » :
 * il est enregistré, puis [page] et [vue] sont libérées (null). Il se réveille quand on le touche,
 * à l'endroit où on s'était arrêté (mais sans son historique ↶).
 */
class Onglet(val fiche: FicheNote) {
    var page: Page? = null
    var vue: PageView? = null
    val endormi: Boolean get() = page == null

    var modifsNonSauvees = false
    /** La note a changé : son aperçu sur l'écran d'accueil est à refaire. */
    var vignettePerimee = false
    /** Quand l'onglet a été affiché pour la dernière fois (pour choisir qui endormir). */
    var dernierUsage = 0L
    /** La sauvegarde prévue 1 s après la dernière modification. */
    lateinit var sauverPlusTard: Runnable
}

/**
 * La rangée d'onglets en haut de l'éditeur : la maison (retour à l'accueil),
 * puis un onglet par note ouverte (titre + croix pour le fermer).
 * Quand il y a trop d'onglets, la rangée défile au doigt.
 * Elle ne fait que l'affichage : ce que font les appuis est décidé dans EditeurActivity.
 */
class BarreOnglets(context: Context) : LinearLayout(context) {

    var quandMaison: (() -> Unit)? = null
    var quandOngletTouche: ((Onglet) -> Unit)? = null
    var quandOngletFerme: ((Onglet) -> Unit)? = null

    private val maison = TextView(context).apply {
        text = "🏠"
        textSize = 20f
        gravity = Gravity.CENTER
        minWidth = context.dp(56f)
        isClickable = true
        background = GradientDrawable().apply { cornerRadius = context.dp(10f).toFloat() }
        setOnClickListener { quandMaison?.invoke() }
    }
    private val rangee = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.BOTTOM
    }
    private val defilement = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = false
        addView(rangee, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.rgb(228, 228, 232))
        addView(maison, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        addView(defilement, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }

    /** Redessine les onglets ; [actif] est mis en avant (blanc, comme la feuille). */
    fun montrer(onglets: List<Onglet>, actif: Onglet?) {
        rangee.removeAllViews()
        var vueActive: View? = null
        for (o in onglets) {
            val v = creerOnglet(o, o === actif)
            rangee.addView(v, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT).apply {
                topMargin = context.dp(5f)
                rightMargin = context.dp(2f)
            })
            if (o === actif) vueActive = v
        }
        // L'onglet affiché doit être visible dans la rangée (si elle défile).
        val cible = vueActive ?: return
        defilement.post {
            val gauche = cible.left
            val droite = cible.right
            val x = defilement.scrollX
            if (gauche < x) defilement.smoothScrollTo(gauche, 0)
            else if (droite > x + defilement.width) defilement.smoothScrollTo(droite - defilement.width, 0)
        }
    }

    private fun creerOnglet(o: Onglet, actif: Boolean): View {
        val ctx = context
        val onglet = LinearLayout(ctx).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(12f), 0, ctx.dp(2f), 0)
            minimumWidth = ctx.dp(110f)
            background = GradientDrawable().apply {
                // Coins arrondis seulement en haut, comme un intercalaire.
                val r = ctx.dp(10f).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setColor(if (actif) Color.WHITE else Color.rgb(212, 212, 218))
            }
            isClickable = true
            setOnClickListener { quandOngletTouche?.invoke(o) }
        }
        // La couleur de la couverture (s'il y en a une) : une petite pastille avant le titre.
        if (o.fiche.couverture != 0) {
            onglet.addView(View(ctx).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(o.fiche.couverture)
                }
            }, LayoutParams(ctx.dp(10f), ctx.dp(10f)).apply { rightMargin = ctx.dp(8f) })
        }
        onglet.addView(TextView(ctx).apply {
            text = o.fiche.titre
            textSize = 15f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = ctx.dp(200f)
            setTextColor(if (actif) Color.rgb(25, 25, 25) else Color.rgb(90, 90, 90))
            if (actif) setTypeface(typeface, Typeface.BOLD)
        })
        onglet.addView(TextView(ctx).apply {
            text = "✕"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(110, 110, 110))
            minWidth = ctx.dp(36f)
            isClickable = true
            background = GradientDrawable().apply { cornerRadius = ctx.dp(8f).toFloat() }
            setOnClickListener { quandOngletFerme?.invoke(o) }
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        return onglet
    }
}
