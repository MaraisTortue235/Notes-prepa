package fr.notesprepa

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * L'écran d'accueil (V3.3a) : toutes les notes en grille de vignettes, la plus récente en premier.
 * - « + Nouvelle note » : fenêtre de création (titre, couverture, type, papier, couleur).
 * - Appui sur une note : l'ouvrir. Appui long : renommer, changer la couverture, supprimer.
 * (Les dossiers arrivent en V3.3b.)
 */
class MainActivity : Activity() {

    private lateinit var grille: GridView
    private lateinit var vide: TextView
    private val adaptateur = Adaptateur()
    private var notes: List<FicheNote> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Bibliotheque.charger(this)

        // --- En-tête : titre + bouton « Nouvelle note » ---
        val nouvelle = TextView(this).apply {
            text = "＋  Nouvelle note"
            textSize = 16f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(18f), 0, dp(18f), 0)
            minHeight = dp(48f)
            background = GradientDrawable().apply {
                setColor(Color.rgb(30, 100, 230))
                cornerRadius = dp(24f).toFloat()
            }
            isClickable = true
            setOnClickListener { montrerNouvelleNote(this@MainActivity) { ouvrir(it) } }
        }
        val entete = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24f), dp(20f), dp(24f), dp(12f))
            addView(TextView(context).apply {
                text = "Mes notes"
                textSize = 30f
                setTextColor(Color.rgb(25, 25, 25))
                setTypeface(typeface, Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(nouvelle)
        }

        // --- La grille de vignettes ---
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
            setOnItemClickListener { _, _, position, _ -> ouvrir(notes[position]) }
            setOnItemLongClickListener { _, vue, position, _ -> menuNote(vue, notes[position]); true }
        }
        vide = TextView(this).apply {
            text = "Aucune note pour l'instant.\nTouche « ＋ Nouvelle note » pour commencer."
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
    }

    override fun onResume() {
        super.onResume()
        actualiser() // de retour d'une note : nouvel aperçu, nouvelle date, nouvel ordre
    }

    private fun actualiser() {
        notes = Bibliotheque.notes()
        vide.visibility = if (notes.isEmpty()) View.VISIBLE else View.GONE
        adaptateur.notifyDataSetChanged()
    }

    private fun ouvrir(fiche: FicheNote) {
        startActivity(Intent(this, EditeurActivity::class.java).putExtra(EditeurActivity.NOTE, fiche.id))
    }

    // ======================= Appui long : renommer, couverture, supprimer =======================

    private fun menuNote(ancre: View, fiche: FicheNote) {
        PopupMenu(this, ancre).apply {
            menu.add(0, 1, 0, "Renommer")
            menu.add(0, 2, 1, "Couverture")
            menu.add(0, 3, 2, "Supprimer")
            setOnMenuItemClickListener { choix ->
                when (choix.itemId) {
                    1 -> renommer(fiche)
                    2 -> changerCouverture(fiche)
                    3 -> supprimer(fiche)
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
            .setView(android.widget.HorizontalScrollView(this).apply { addView(rangee) })
            .setNegativeButton("Annuler", null)
            .show()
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

    // ======================= Une case de la grille =======================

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

    /** Ce qu'on garde de chaque case pour la réutiliser en faisant défiler la grille. */
    private class Case(val apercu: ImageView, val couverture: View, val titre: TextView, val date: TextView)

    private inner class Adaptateur : BaseAdapter() {
        override fun getCount() = notes.size
        override fun getItem(position: Int) = notes[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, recyclee: View?, parent: ViewGroup): View {
            val vue = recyclee ?: creerCase(parent.context)
            val case = vue.tag as Case
            val fiche = notes[position]
            case.apercu.setImageBitmap(Bibliotheque.vignette(fiche.id))
            case.couverture.visibility = if (fiche.couverture != 0) View.VISIBLE else View.GONE
            case.couverture.setBackgroundColor(fiche.couverture or 0xFF000000.toInt())
            case.titre.text = fiche.titre
            case.date.text = texteDate(fiche.modifiee)
            return vue
        }
    }

    /** Une case : l'aperçu de la page (avec la tranche colorée de la couverture), le titre, la date. */
    private fun creerCase(context: Context): View {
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
        val titre = TextView(context).apply {
            textSize = 15f
            setTextColor(Color.rgb(25, 25, 25))
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(10f), 0, 0)
        }
        val date = TextView(context).apply {
            textSize = 12f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            addView(cadre, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(titre, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(date, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            tag = Case(apercu, couverture, titre, date)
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
