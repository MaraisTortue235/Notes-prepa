package fr.notesprepa

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import java.util.Locale
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.brush.Brush
import androidx.ink.brush.StockBrushes
import androidx.ink.strokes.Stroke
import androidx.input.motionprediction.MotionEventPredictor

/**
 * V1 : une seule page où l'on écrit au S Pen.
 * - Seul le stylet écrit : le doigt et la paume sont ignorés.
 * - Le curseur « Épaisseur » règle la taille du trait, de 0,10 à 5,00 mm (mémorisée d'une fois sur l'autre).
 * - Le bouton « Tout effacer » vide la page.
 */
class MainActivity : Activity(), InProgressStrokesFinishedListener {

    private lateinit var page: PageView
    private lateinit var encre: InProgressStrokesView
    private lateinit var predicteur: MotionEventPredictor
    private lateinit var stylo: Brush

    // Traits en cours : numéro du pointeur (le stylet) → trait.
    private val traitsEnCours = HashMap<Int, InProgressStrokeId>()

    // Épaisseur en millimètres, de 0,10 à 5,00 mm :
    // pas de 0,05 mm jusqu'à 2,00 mm (réglage fin), puis pas de 0,25 mm jusqu'à 5,00 mm.
    private val nombreDePas = 50 // 38 pas fins + 12 pas larges

    private fun mmDepuisCran(cran: Int): Float =
        if (cran <= 38) 0.10f + cran * 0.05f else 2.00f + (cran - 38) * 0.25f

    private fun cranDepuisMm(mm: Float): Int =
        (if (mm <= 2.00f) Math.round((mm - 0.10f) / 0.05f) else 38 + Math.round((mm - 2.00f) / 0.25f))
            .coerceIn(0, nombreDePas)
    private val epaisseurParDefaut = 0.30f

    // Nombre de pixels dans 1 mm, d'après la densité réelle de l'écran.
    private val pixelsParMm: Float by lazy {
        val dpi = resources.displayMetrics.xdpi.takeIf { it > 100f }
            ?: resources.displayMetrics.densityDpi.toFloat()
        dpi / 25.4f
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Petite mémoire de l'app : on y garde la dernière épaisseur choisie.
        val reglages = getSharedPreferences("reglages", MODE_PRIVATE)
        val epaisseurDepart = reglages.getFloat("epaisseur_mm", epaisseurParDefaut)
        changerEpaisseur(epaisseurDepart)

        page = PageView(this)
        encre = InProgressStrokesView(this)
        encre.addFinishedStrokesListener(this)

        // --- Barre d'outils en haut à droite ---
        val texteEpaisseur = TextView(this).apply {
            text = formaterMm(epaisseurDepart)
            setTextColor(Color.DKGRAY)
            minWidth = (60 * resources.displayMetrics.density).toInt()
        }
        val curseur = SeekBar(this).apply {
            max = nombreDePas
            progress = cranDepuisMm(epaisseurDepart)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(barre: SeekBar, valeur: Int, parUtilisateur: Boolean) {
                    val mm = mmDepuisCran(valeur)
                    changerEpaisseur(mm)
                    texteEpaisseur.text = formaterMm(mm)
                    reglages.edit().putFloat("epaisseur_mm", mm).apply()
                }
                override fun onStartTrackingTouch(barre: SeekBar) {}
                override fun onStopTrackingTouch(barre: SeekBar) {}
            })
        }
        val boutonEffacer = Button(this).apply {
            text = "Tout effacer"
            setOnClickListener { page.toutEffacer() }
        }
        val barre = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(230, 245, 245, 245))
            val marge = (8 * resources.displayMetrics.density).toInt()
            setPadding(marge, 0, marge, 0)
            addView(TextView(context).apply { text = "Épaisseur"; setTextColor(Color.DKGRAY) })
            addView(curseur, LinearLayout.LayoutParams((280 * resources.displayMetrics.density).toInt(), WRAP_CONTENT))
            addView(texteEpaisseur)
            addView(boutonEffacer)
        }

        // Empilement : la feuille, puis l'encre en cours par-dessus, puis la barre d'outils.
        val racine = FrameLayout(this)
        racine.addView(page, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        racine.addView(encre, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        racine.addView(
            barre,
            FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END),
        )
        setContentView(racine)

        predicteur = MotionEventPredictor.newInstance(encre)
        encre.setOnTouchListener { vue, evenement -> gererToucher(vue, evenement) }
        encre.eagerInit() // prépare le dessin tout de suite : pas de retard au premier trait
    }

    // Recrée le stylo avec une nouvelle épaisseur (les traits déjà écrits ne changent pas).
    private fun changerEpaisseur(mm: Float) {
        stylo = Brush.createWithColorIntArgb(
            StockBrushes.pressurePen(), // stylo sensible à la pression
            Color.BLACK,
            mm * pixelsParMm,           // épaisseur, en pixels
            0.1f,                       // précision du tracé
        )
    }

    private fun formaterMm(mm: Float): String = String.format(Locale.FRANCE, "%.2f mm", mm)

    private fun estStylet(e: MotionEvent, index: Int): Boolean =
        e.getToolType(index) == MotionEvent.TOOL_TYPE_STYLUS

    private fun gererToucher(vue: View, e: MotionEvent): Boolean {
        predicteur.record(e)
        when (e.actionMasked) {
            // Un pointeur se pose (le premier, ou un autre pendant qu'un doigt est déjà posé).
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val index = e.actionIndex
                if (estStylet(e, index)) {
                    vue.requestUnbufferedDispatch(e) // reçoit chaque point du stylet sans attendre
                    val id = e.getPointerId(index)
                    traitsEnCours[id] = encre.startStroke(e, id, stylo)
                }
            }

            // Le stylet bouge : on prolonge le trait (avec la prédiction).
            MotionEvent.ACTION_MOVE -> {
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

            // Un pointeur se lève : on termine son trait.
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val id = e.getPointerId(e.actionIndex)
                val trait = traitsEnCours.remove(id)
                if (trait != null) {
                    if ((e.flags and MotionEvent.FLAG_CANCELED) != 0) {
                        encre.cancelStroke(trait, e)
                    } else {
                        encre.finishStroke(e, id, trait)
                    }
                }
            }

            // Le système annule le geste : on annule les traits en cours.
            MotionEvent.ACTION_CANCEL -> {
                for (trait in traitsEnCours.values) encre.cancelStroke(trait, e)
                traitsEnCours.clear()
            }
        }
        return true
    }

    // Appelé quand des traits sont terminés : on les donne à la feuille.
    override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
        page.ajouterTraits(strokes.values)
        encre.removeFinishedStrokes(strokes.keys)
    }
}
