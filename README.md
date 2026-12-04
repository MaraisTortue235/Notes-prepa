# Notes prépa

App Android de prise de notes manuscrites au S Pen (Galaxy Tab S7), faite avec Claude.

**Télécharger la dernière version :**
https://github.com/MaraisTortue235/Notes-prepa/releases/latest/download/notes-prepa.apk

## Version actuelle : V3.3b
**Écran d'accueil** : dossiers (en haut, par ordre alphabétique) puis notes en grille de vignettes (aperçu de la 1re page, titre, date), la plus récente en premier.
- **Dossiers et sous-dossiers** (ex. Maths › TD) : chemin cliquable en haut, geste retour = dossier parent. L'app rouvre le dernier dossier ouvert.
- « ＋ Nouveau » : une note ou un dossier (nom + couleur), créé dans le dossier ouvert.
- **Ranger** : appui long puis glisser la note (ou le dossier) sur un dossier, ou sur une étape du chemin pour la remonter ; ou appui long → « Déplacer ».
- Appui long puis lâcher : menu (renommer, couverture / couleur, déplacer, supprimer). Supprimer un dossier supprime tout son contenu (après confirmation).
- Nouvelle note : titre, couverture (tranche colorée), type (pages A4 / continu), papier (modèle + taille des carreaux), couleur du papier. Les choix sont retenus pour la note suivante.
- Appui long sur une note : renommer, changer la couverture, supprimer (la note va dans une corbeille cachée, rien n'est effacé pour de bon).
- Chaque note a son propre fichier et rouvre à l'endroit où l'on s'était arrêté. 🏠 dans la barre (ou le geste retour) ramène à l'accueil.
- L'ancienne page unique devient « Ma première note ».

Dans une note, on écrit au S Pen, **enregistré automatiquement** sur la tablette.
- **Pages A4** qui s'enchaînent (une page vide toujours prête après la dernière) ou **défilement continu** (bande de 21 cm) : au choix dans 📄.
- Zoom à deux doigts (de 50 % à 1 000 %), défilement au doigt avec élan ; double appui du doigt = page en pleine largeur.
  Les traits sont enregistrés en millimètres.
- Barre d'outils : stylo, surligneur (sous l'encre, épaisseur et opacité réglables), gomme (trait entier ou zone, « Tout effacer »), annuler ↶ / rétablir ↷.
- Cases de couleur dans la barre, propres à chaque outil (stylo et surligneur ; 1 à 8, 3 par défaut) : appui court = choisir, appui long = changer la couleur (échantillons, spectre, code hexa, couleurs récentes).
- 2 épaisseurs préréglées : appui court = appliquer, appui long = enregistrer l'épaisseur actuelle.
- 📄 Style de la page : carreaux, lignes, points ou vierge ; espacement de 3 à 12 mm ; couleur du fond libre (l'encre noire s'affiche en clair sur fond sombre).
- La barre se déplace avec la poignée « ⠿ ». Maintenir le bouton du S Pen = gomme temporaire.

## Comment l'app est fabriquée
À chaque modification sur la branche `main`, GitHub Actions fabrique l'APK
(fichier `.github/workflows/fabriquer-apk.yml`), le signe avec la clé rangée dans le secret
`CLE_SIGNATURE`, puis le publie dans « Releases ».
