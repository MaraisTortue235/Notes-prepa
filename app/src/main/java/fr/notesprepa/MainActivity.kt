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
 * - Le bouton « Tout effacer » vide la page.
 */
class MainActivity : Activity(), InProgressStrokesFinishedListener {

    private lateinit var page: PageView
    private lateinit var encre: InProgressStrokesView
    private lateinit var predicteur: MotionEventPredictor
    private lateinit var stylo: Brush

    // Traits en cours : numéro du pointeur (le stylet) → trait.
    private val traitsEnCours = HashMap<Int, InProgressStrokeId>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val densite = resources.displayMetrics.density
        stylo = Brush.createWithColorIntArgb(
            StockBrushes.pressurePen(), // stylo sensible à la pression
            Color.BLACK,
            2.5f * densite,             // épaisseur maximale, en pixels
            0.1f,                       // précision du tracé
        )

        page = PageView(this)
        encre = InProgressStrokesView(this)
        encre.addFinishedStrokesListener(this)

        val boutonEffacer = Button(this).apply {
            text = "Tout effacer"
            setOnClickListener { page.toutEffacer() }
        }

        // Empilement : la feuille, puis l'encre en cours par-dessus, puis le bouton.
        val racine = FrameLayout(this)
        racine.addView(page, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        racine.addView(encre, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        racine.addView(
            boutonEffacer,
            FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END),
        )
        setContentView(racine)

        predicteur = MotionEventPredictor.newInstance(encre)
        encre.setOnTouchListener { vue, evenement -> gererToucher(vue, evenement) }
        encre.eagerInit() // prépare le dessin tout de suite : pas de retard au premier trait
    }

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
