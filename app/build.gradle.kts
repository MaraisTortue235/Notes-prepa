plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Numéro de version = numéro de fabrication sur GitHub (1, 2, 3…).
val numeroFabrication = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "fr.notesprepa"
    compileSdk = 36

    defaultConfig {
        applicationId = "fr.notesprepa"
        minSdk = 26
        targetSdk = 35
        versionCode = numeroFabrication
        versionName = "0.1.$numeroFabrication"
    }

    // Clé de signature : toujours la même, pour que chaque version s'installe par-dessus l'ancienne.
    // Elle n'est PAS dans le dépôt (public) : GitHub Actions la sort du coffre « Secrets »
    // (secret CLE_SIGNATURE) et l'écrit dans app/cle.p12 juste avant la fabrication.
    val fichierCle = file("cle.p12")
    signingConfigs {
        create("notes") {
            storeFile = fichierCle
            storeType = "pkcs12"
            storePassword = "notesprepa"
            keyAlias = "notesprepa"
            keyPassword = "notesprepa"
        }
    }

    buildTypes {
        getByName("debug") {
            if (fichierCle.exists()) signingConfig = signingConfigs.getByName("notes")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Bibliothèques d'encre de Google (faible latence au stylet).
    implementation("androidx.ink:ink-authoring:1.0.0")
    implementation("androidx.ink:ink-brush:1.0.0")
    implementation("androidx.ink:ink-geometry:1.0.0")
    implementation("androidx.ink:ink-rendering:1.0.0")
    implementation("androidx.ink:ink-strokes:1.0.0")
    // Enregistrement des traits dans un fichier.
    implementation("androidx.ink:ink-storage:1.0.0")
    // Prédiction du mouvement : devine où va le stylet pour réduire le retard perçu.
    implementation("androidx.input:input-motionprediction:1.0.0")
}
