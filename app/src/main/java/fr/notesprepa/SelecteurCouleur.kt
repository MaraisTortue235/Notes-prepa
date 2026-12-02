package fr.notesprepa

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import java.util.Locale

/**
 * Le sélecteur de couleur libre, comme dans Samsung Notes :
 * onglets « Échantillons » (une grille de couleurs) et « Spectre » (toutes les teintes + luminosité),
 * code hexadécimal, couleurs récentes, puis « Annuler » ou « Terminé ».
 */
fun montrerSelecteurCouleur(
    activite: Activity,
    depart: Int,
    recentes: List<Int>,
    quandTermine: (Int) -> Unit,
) {
    SelecteurCouleur(activite, depart, recentes, quandTermine).montrer()
}

private class SelecteurCouleur(
    private val activite: Activity,
    depart: Int,
    private val recentes: List<Int>,
    private val quandTermine: (Int) -> Unit,
) {
    private enum class Source { ECHANTILLON, SPECTRE, LUMINOSITE, HEXA, AUTRE }

    private val ancienne = depart or 0xFF000000.toInt()
    private var couleur = ancienne
    private val hsv = FloatArray(3)

    private lateinit var echantillons: VueEchantillons
    private lateinit var spectre: VueSpectre
    private lateinit var luminosite: SeekBar
    private lateinit var apercu: View
    private lateinit var hexa: EditText
    private var miseAJourHexa = false

    private fun dp(v: Float) = activite.dp(v)

    fun montrer() {
        val fenetre = Dialog(activite)
        fenetre.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val contenu = LinearLayout(activite).apply {
            orientation = LinearLayout.VERTICAL
            val marge = dp(20f)
            setPadding(marge, marge, marge, dp(8f))
        }

        // --- Onglets ---
        val ongletEchantillons = onglet("Échantillons")
        val ongletSpectre = onglet("Spectre")
        contenu.addView(LinearLayout(activite).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(ongletEchantillons, LinearLayout.LayoutParams(0, dp(44f), 1f))
            addView(ongletSpectre, LinearLayout.LayoutParams(0, dp(44f), 1f))
        })

        // --- Zone de choix : grille ou spectre (+ luminosité) ---
        echantillons = VueEchantillons(activite) { choisir(it, Source.ECHANTILLON) }
        spectre = VueSpectre(activite) { teinte, saturation ->
            if (hsv[2] < 0.05f) { // couleur noire : on rallume, sinon le spectre resterait noir
                hsv[2] = 1f
                luminosite.progress = 100
            }
            choisir(Color.HSVToColor(floatArrayOf(teinte, saturation, hsv[2])), Source.SPECTRE)
        }
        luminosite = SeekBar(activite).apply {
            max = 100
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar, valeur: Int, parUtilisateur: Boolean) {
                    if (parUtilisateur) {
                        choisir(Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], valeur / 100f)), Source.LUMINOSITE)
                    }
                }
                override fun onStartTrackingTouch(b: SeekBar) {}
                override fun onStopTrackingTouch(b: SeekBar) {}
            })
        }
        val pageSpectre = LinearLayout(activite).apply {
            orientation = LinearLayout.VERTICAL
            addView(spectre, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(petitTexte("Luminosité"))
            addView(luminosite)
        }
        val zone = FrameLayout(activite).apply {
            setPadding(0, dp(12f), 0, dp(12f))
            addView(echantillons, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(pageSpectre, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        contenu.addView(zone)

        fun montrerOnglet(spectreVisible: Boolean) {
            pageSpectre.visibility = if (spectreVisible) View.VISIBLE else View.GONE
            echantillons.visibility = if (spectreVisible) View.GONE else View.VISIBLE
            ongletSpectre.background = fondOnglet(spectreVisible)
            ongletEchantillons.background = fondOnglet(!spectreVisible)
        }
        ongletEchantillons.setOnClickListener { montrerOnglet(false) }
        ongletSpectre.setOnClickListener { montrerOnglet(true) }
        montrerOnglet(false)

        // --- Aperçu (ancienne | nouvelle) et code hexadécimal ---
        apercu = View(activite)
        val ancienneVue = View(activite).apply { setBackgroundColor(ancienne) }
        hexa = EditText(activite).apply {
            setSingleLine()
            textSize = 16f
            filters = arrayOf(InputFilter.LengthFilter(7))
            minWidth = dp(120f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (miseAJourHexa) return
                    val texte = s?.toString()?.trim()?.removePrefix("#") ?: return
                    if (texte.length == 6) {
                        texte.toIntOrNull(16)?.let { choisir(it or 0xFF000000.toInt(), Source.HEXA) }
                    }
                }
            })
        }
        contenu.addView(LinearLayout(activite).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ancienneVue, LinearLayout.LayoutParams(dp(44f), dp(44f)))
            addView(apercu, LinearLayout.LayoutParams(dp(44f), dp(44f)))
            addView(TextView(activite).apply {
                text = "   Hexa  #"
                setTextColor(Color.DKGRAY)
            })
            addView(hexa)
        })

        // --- Couleurs récentes ---
        if (recentes.isNotEmpty()) {
            contenu.addView(petitTexte("Couleurs récemment utilisées"))
            contenu.addView(LinearLayout(activite).apply {
                orientation = LinearLayout.HORIZONTAL
                for (c in recentes) {
                    addView(CaseCouleur(activite).apply {
                        couleur = c
                        isClickable = true
                        setOnClickListener { choisir(c or 0xFF000000.toInt(), Source.AUTRE) }
                    }, LinearLayout.LayoutParams(dp(48f), dp(48f)))
                }
            })
        }

        // --- Annuler / Terminé ---
        contenu.addView(LinearLayout(activite).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8f), 0, 0)
            addView(boutonTexte("Annuler") { fenetre.dismiss() }, LinearLayout.LayoutParams(0, dp(52f), 1f))
            addView(boutonTexte("Terminé") {
                quandTermine(couleur)
                fenetre.dismiss()
            }, LinearLayout.LayoutParams(0, dp(52f), 1f))
        })

        choisir(ancienne, Source.AUTRE)

        fenetre.setContentView(ScrollView(activite).apply { addView(contenu) })
        fenetre.window?.setBackgroundDrawable(GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(20f).toFloat()
        })
        fenetre.show()
        fenetre.window?.setLayout(dp(480f), WRAP_CONTENT)
    }

    /** Change la couleur choisie et met à jour tout ce qui l'affiche (sauf ce qui vient de la changer). */
    private fun choisir(nouvelle: Int, source: Source) {
        couleur = nouvelle
        Color.colorToHSV(nouvelle, hsv)
        apercu.setBackgroundColor(nouvelle)
        if (source != Source.ECHANTILLON) echantillons.effacerChoix()
        if (source != Source.SPECTRE) spectre.placer(hsv[0], hsv[1])
        if (source != Source.LUMINOSITE) luminosite.progress = Math.round(hsv[2] * 100)
        if (source != Source.HEXA) {
            miseAJourHexa = true
            hexa.setText(String.format(Locale.ROOT, "%06X", nouvelle and 0xFFFFFF))
            miseAJourHexa = false
        }
    }

    private fun onglet(texte: String) = TextView(activite).apply {
        text = texte
        textSize = 16f
        gravity = Gravity.CENTER
        setTextColor(Color.rgb(40, 40, 40))
        isClickable = true
    }

    private fun fondOnglet(choisi: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(22f).toFloat()
        setColor(if (choisi) Color.rgb(225, 225, 228) else Color.TRANSPARENT)
    }

    private fun petitTexte(texte: String) = TextView(activite).apply {
        text = texte
        textSize = 13f
        setTextColor(Color.GRAY)
        setPadding(0, dp(10f), 0, dp(4f))
    }

    private fun boutonTexte(texte: String, action: () -> Unit) = TextView(activite).apply {
        text = texte
        textSize = 17f
        gravity = Gravity.CENTER
        setTextColor(Color.rgb(30, 30, 30))
        isClickable = true
        setOnClickListener { action() }
    }
}

/** La grille d'échantillons : une colonne de gris, puis 12 teintes du clair au foncé. */
private class VueEchantillons(context: Context, private val quandChoix: (Int) -> Unit) : View(context) {

    private val colonnes = 13
    private val lignes = 10
    private var choisiColonne = -1
    private var choisiLigne = -1
    private val pinceau = Paint(Paint.ANTI_ALIAS_FLAG)
    private val case = RectF()

    fun effacerChoix() {
        choisiColonne = -1
        invalidate()
    }

    private fun couleurDe(colonne: Int, ligne: Int): Int {
        if (colonne == 0) return Color.HSVToColor(floatArrayOf(0f, 0f, 1f - ligne / (lignes - 1f)))
        val teinte = (colonne - 1) * 30f
        // En haut : des couleurs pâles ; au milieu : vives ; en bas : foncées.
        val (saturation, valeur) =
            if (ligne < 5) Pair(0.12f + 0.18f * ligne, 1f) else Pair(1f, 1f - (ligne - 4) * 0.15f)
        return Color.HSVToColor(floatArrayOf(teinte, saturation, valeur))
    }

    override fun onMeasure(largeurDemandee: Int, hauteurDemandee: Int) {
        val largeur = MeasureSpec.getSize(largeurDemandee)
        setMeasuredDimension(largeur, largeur * lignes / colonnes)
    }

    override fun onDraw(canvas: Canvas) {
        val l = width / colonnes.toFloat()
        val h = height / lignes.toFloat()
        pinceau.style = Paint.Style.FILL
        for (c in 0 until colonnes) for (r in 0 until lignes) {
            pinceau.color = couleurDe(c, r)
            canvas.drawRect(c * l, r * h, (c + 1) * l + 0.5f, (r + 1) * h + 0.5f, pinceau)
        }
        if (choisiColonne >= 0) {
            case.set(choisiColonne * l, choisiLigne * h, (choisiColonne + 1) * l, (choisiLigne + 1) * h)
            pinceau.style = Paint.Style.STROKE
            pinceau.strokeWidth = context.dp(3f).toFloat()
            pinceau.color = Color.WHITE
            canvas.drawRect(case, pinceau)
            pinceau.strokeWidth = context.dp(1f).toFloat()
            pinceau.color = Color.BLACK
            canvas.drawRect(case, pinceau)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true) // la page ne défile pas pendant le choix
                val c = (e.x / width * colonnes).toInt().coerceIn(0, colonnes - 1)
                val r = (e.y / height * lignes).toInt().coerceIn(0, lignes - 1)
                if (c != choisiColonne || r != choisiLigne) {
                    choisiColonne = c
                    choisiLigne = r
                    invalidate()
                    quandChoix(couleurDe(c, r))
                }
            }
        }
        return true
    }
}

/** Le spectre : la teinte de gauche à droite, du pâle (en haut) au vif (en bas). */
private class VueSpectre(
    context: Context,
    private val quandChoix: (teinte: Float, saturation: Float) -> Unit,
) : View(context) {

    private var image: Bitmap? = null
    private val source = Rect()
    private val destination = Rect()
    private val pinceauImage = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pinceauRepere = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var teinte = 0f
    private var saturation = 0f

    fun placer(t: Float, s: Float) {
        teinte = t
        saturation = s
        invalidate()
    }

    override fun onMeasure(largeurDemandee: Int, hauteurDemandee: Int) {
        val largeur = MeasureSpec.getSize(largeurDemandee)
        setMeasuredDimension(largeur, largeur * 10 / 13)
    }

    /** Petite image du spectre (agrandie et lissée à l'affichage : c'est rapide à calculer). */
    private fun fabriquerImage(): Bitmap {
        val l = 180
        val h = 120
        val pixels = IntArray(l * h)
        val hsvPoint = FloatArray(3)
        for (y in 0 until h) for (x in 0 until l) {
            hsvPoint[0] = x * 360f / (l - 1)
            hsvPoint[1] = y / (h - 1f)
            hsvPoint[2] = 1f
            pixels[y * l + x] = Color.HSVToColor(hsvPoint)
        }
        return Bitmap.createBitmap(pixels, l, h, Bitmap.Config.ARGB_8888)
    }

    override fun onDraw(canvas: Canvas) {
        val bitmap = image ?: fabriquerImage().also { image = it }
        source.set(0, 0, bitmap.width, bitmap.height)
        destination.set(0, 0, width, height)
        canvas.drawBitmap(bitmap, source, destination, pinceauImage)
        val x = teinte / 360f * width
        val y = saturation * height
        pinceauRepere.strokeWidth = context.dp(3f).toFloat()
        pinceauRepere.color = Color.WHITE
        canvas.drawCircle(x, y, context.dp(11f).toFloat(), pinceauRepere)
        pinceauRepere.strokeWidth = context.dp(1f).toFloat()
        pinceauRepere.color = Color.DKGRAY
        canvas.drawCircle(x, y, context.dp(13f).toFloat(), pinceauRepere)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                teinte = (e.x / width).coerceIn(0f, 1f) * 360f
                saturation = (e.y / height).coerceIn(0f, 1f)
                invalidate()
                quandChoix(teinte, saturation)
            }
        }
        return true
    }
}
