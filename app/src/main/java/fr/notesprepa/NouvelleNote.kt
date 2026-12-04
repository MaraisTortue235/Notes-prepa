package fr.notesprepa

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * La fenêtre « Nouvelle note » : titre, couverture, type (pages A4 / continu),
 * modèle de papier (+ taille des carreaux) et couleur du papier.
 * La note est rangée dans [dossier] (le dossier ouvert sur l'accueil ; null = racine).
 * Les choix sont retenus pour la note suivante (sauf la taille des carreaux : toujours 7 mm).
 * [quandCreee] reçoit la fiche de la note créée.
 */
fun montrerNouvelleNote(activite: Activity, dossier: String?, quandCreee: (FicheNote) -> Unit) {
    val reglages = activite.getSharedPreferences("reglages", Context.MODE_PRIVATE)
    fun dp(v: Float) = activite.dp(v)

    // Derniers choix (ou : pages A4, carreaux, papier blanc, sans couverture) ; carreaux de 7 mm.
    var type = TypeNote.depuisCode(reglages.getInt("nouv_type", TypeNote.PAGES_A4.code))
    var fond = Fond(
        Modele.depuisCode(reglages.getInt("nouv_modele", Modele.CARREAUX.code)),
        7f, // taille des carreaux : toujours 7 mm au départ
        reglages.getInt("nouv_papier", Color.WHITE),
    )
    var couverture = reglages.getInt("nouv_couverture", 0)

    fun sousTitre(texte: String) = TextView(activite).apply {
        text = texte
        textSize = 14f
        setTextColor(Color.rgb(90, 90, 90))
        setPadding(0, dp(16f), 0, dp(6f))
    }

    val colonne = LinearLayout(activite).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24f), dp(8f), dp(24f), dp(8f))
    }

    // --- Titre ---
    val titre = EditText(activite).apply {
        setText("Note du " + SimpleDateFormat("d MMMM", Locale.FRANCE).format(Date()))
        selectAll() // taper un titre remplace directement celui proposé
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        textSize = 18f
    }
    colonne.addView(sousTitre("Titre"))
    colonne.addView(titre)

    // --- Couverture : aucune, ou une couleur ---
    colonne.addView(sousTitre("Couverture"))
    val casesCouverture = ArrayList<CaseCouleur>()
    fun montrerCouverture() = casesCouverture.forEach {
        it.choisie = if (it.barree) couverture == 0 else couverture != 0 && memeCouleur(it.couleur, couverture)
    }
    colonne.addView(HorizontalScrollView(activite).apply {
        addView(LinearLayout(activite).apply {
            orientation = LinearLayout.HORIZONTAL
            for (c in listOf(0) + COULEURS_COUVERTURE) {
                val case = CaseCouleur(activite).apply {
                    couleur = if (c == 0) Color.WHITE else c
                    barree = c == 0
                    isClickable = true
                    setOnClickListener { couverture = c; montrerCouverture() }
                }
                casesCouverture.add(case)
                addView(case, LinearLayout.LayoutParams(dp(44f), dp(48f)))
            }
        })
    })
    montrerCouverture()

    // --- Type de note ---
    colonne.addView(sousTitre("Type de note"))
    val choixA4 = RadioButton(activite).apply { id = View.generateViewId(); text = TypeNote.PAGES_A4.nom }
    val choixContinu = RadioButton(activite).apply { id = View.generateViewId(); text = TypeNote.CONTINU.nom }
    colonne.addView(RadioGroup(activite).apply {
        orientation = RadioGroup.HORIZONTAL
        addView(choixA4)
        addView(choixContinu)
        check(if (type == TypeNote.CONTINU) choixContinu.id else choixA4.id)
        setOnCheckedChangeListener { _, idChoisi ->
            type = if (idChoisi == choixContinu.id) TypeNote.CONTINU else TypeNote.PAGES_A4
        }
    })

    // --- Papier : vignettes des modèles ---
    colonne.addView(sousTitre("Papier"))
    val vignettes = Modele.entries.map { VignetteModele(activite, it) }
    fun montrerPapier() = vignettes.forEach { it.couleurFond = fond.couleur; it.choisie = it.modele == fond.modele }
    colonne.addView(LinearLayout(activite).apply {
        orientation = LinearLayout.HORIZONTAL
        for (v in vignettes) {
            addView(LinearLayout(activite).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                v.isClickable = true
                v.setOnClickListener { fond = fond.copy(modele = v.modele); montrerPapier() }
                addView(v, LinearLayout.LayoutParams(dp(72f), dp(96f)))
                addView(TextView(activite).apply {
                    text = v.modele.nom
                    textSize = 13f
                    setTextColor(Color.DKGRAY)
                    gravity = Gravity.CENTER
                })
            })
        }
    })

    // Taille des carreaux (ou écart des lignes et des points) : de 3 à 12 mm, de 0,5 en 0,5.
    val valeur = TextView(activite).apply { setTextColor(Color.DKGRAY); minWidth = dp(72f) }
    fun texteEspacement(mm: Float) = String.format(Locale.FRANCE, "%.1f mm", mm)
    valeur.text = texteEspacement(fond.espacementMm)
    colonne.addView(sousTitre("Taille des carreaux (ou écart des lignes et des points)"))
    colonne.addView(LinearLayout(activite).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(SeekBar(activite).apply {
            max = 18
            progress = Math.round((fond.espacementMm - 3f) / 0.5f).coerceIn(0, 18)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(barre: SeekBar, cran: Int, parUtilisateur: Boolean) {
                    fond = fond.copy(espacementMm = 3f + cran * 0.5f)
                    valeur.text = texteEspacement(fond.espacementMm)
                }
                override fun onStartTrackingTouch(barre: SeekBar) {}
                override fun onStopTrackingTouch(barre: SeekBar) {}
            })
        }, LinearLayout.LayoutParams(dp(260f), WRAP_CONTENT))
        addView(valeur)
    })

    // --- Couleur du papier ---
    colonne.addView(sousTitre("Couleur du papier"))
    val casesPapier = ArrayList<CaseCouleur>()
    fun montrerCouleur() = casesPapier.forEach { it.choisie = memeCouleur(it.couleur, fond.couleur) }
    fun choisirPapier(c: Int) {
        fond = fond.copy(couleur = c or 0xFF000000.toInt())
        montrerCouleur()
        montrerPapier()
    }
    colonne.addView(HorizontalScrollView(activite).apply {
        addView(LinearLayout(activite).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            for (c in COULEURS_PAPIER) {
                val case = CaseCouleur(activite).apply {
                    couleur = c
                    isClickable = true
                    setOnClickListener { choisirPapier(c) }
                }
                casesPapier.add(case)
                addView(case, LinearLayout.LayoutParams(dp(42f), dp(48f)))
            }
            addView(Button(activite).apply {
                text = "Autre…"
                setOnClickListener {
                    val recentes = reglages.getString("couleurs_recentes", null)
                        ?.split(",")?.mapNotNull { it.trim().toIntOrNull() } ?: emptyList()
                    montrerSelecteurCouleur(activite, fond.couleur, recentes) { choisirPapier(it) }
                }
            })
        })
    })
    montrerPapier()
    montrerCouleur()

    AlertDialog.Builder(activite)
        .setTitle("Nouvelle note")
        .setView(ScrollView(activite).apply { addView(colonne) })
        .setNegativeButton("Annuler", null)
        .setPositiveButton("Créer") { _, _ ->
            reglages.edit()
                .putInt("nouv_type", type.code)
                .putInt("nouv_modele", fond.modele.code)
                .putInt("nouv_papier", fond.couleur)
                .putInt("nouv_couverture", couverture)
                .apply()
            quandCreee(Bibliotheque.creer(titre.text.toString().trim(), couverture, fond, type, dossier))
        }
        .show()
}
