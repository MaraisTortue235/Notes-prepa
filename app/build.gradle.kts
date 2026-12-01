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

    // Clé de signature fixe : chaque nouvelle version peut s'installer
    // par-dessus l'ancienne. (Clé de test, à remplacer par une clé secrète avant la V2.)
    signingConfigs {
        getByName("debug") {
            storeFile = file("cle-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debug")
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
    // Prédiction du mouvement : devine où va le stylet pour réduire le retard perçu.
    implementation("androidx.input:input-motionprediction:1.0.0")
}
