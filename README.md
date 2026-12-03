# Notes prépa

App Android de prise de notes manuscrites au S Pen (Galaxy Tab S7), faite avec Claude.

**Télécharger la dernière version :**
https://github.com/MaraisTortue235/Notes-prepa/releases/latest/download/notes-prepa.apk

## Version actuelle : V3.1
Une page à petits carreaux où l'on écrit au S Pen, **enregistrée automatiquement** sur la tablette.
- **Zoom à deux doigts** (de 50 % à 1 000 %) et **défilement au doigt** ; double appui du doigt = retour à 100 %.
  Les traits sont enregistrés en millimètres (les anciennes pages sont converties toutes seules).
- Barre d'outils : stylo, surligneur (sous l'encre, épaisseur et opacité réglables), gomme (trait entier ou zone, « Tout effacer »), annuler ↶ / rétablir ↷.
- Cases de couleur dans la barre, propres à chaque outil (stylo et surligneur ; 1 à 8, 3 par défaut) : appui court = choisir, appui long = changer la couleur (échantillons, spectre, code hexa, couleurs récentes).
- 2 épaisseurs préréglées : appui court = appliquer, appui long = enregistrer l'épaisseur actuelle.
- 📄 Style de la page : carreaux, lignes, points ou vierge ; espacement de 3 à 12 mm ; couleur du fond libre (l'encre noire s'affiche en clair sur fond sombre).
- La barre se déplace avec la poignée « ⠿ ». Maintenir le bouton du S Pen = gomme temporaire.

## Comment l'app est fabriquée
À chaque modification sur la branche `main`, GitHub Actions fabrique l'APK
(fichier `.github/workflows/fabriquer-apk.yml`), le signe avec la clé rangée dans le secret
`CLE_SIGNATURE`, puis le publie dans « Releases ».
