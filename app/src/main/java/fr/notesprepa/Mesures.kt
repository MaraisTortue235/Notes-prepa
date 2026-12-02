package fr.notesprepa

import android.content.Context

/** Nombre de pixels dans 1 mm, d'après la densité réelle de l'écran (1 pouce = 25,4 mm). */
fun Context.calculerPixelsParMm(): Float {
    val mesures = resources.displayMetrics
    val dpi = mesures.xdpi.takeIf { it > 100f } ?: mesures.densityDpi.toFloat()
    return dpi / 25.4f
}

/** Convertit une taille « dp » (unité Android pour les boutons) en pixels. */
fun Context.dp(valeur: Float): Int = (valeur * resources.displayMetrics.density).toInt()
