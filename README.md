# Notes prépa

App Android de prise de notes manuscrites au S Pen (Galaxy Tab S7), faite avec Claude.

**Télécharger la dernière version :**
https://github.com/MaraisTortue235/Notes-prepa/releases/latest/download/notes-prepa.apk

## Version actuelle : V2.1
Une page à petits carreaux où l'on écrit au S Pen, **enregistrée automatiquement** sur la tablette.
- Barre d'outils : stylo (épaisseur 0,10 à 5,00 mm), gomme (trait entier ou zone, 1 à 30 mm, « Tout effacer »), annuler ↶ / rétablir ↷.
- La barre se déplace avec la poignée « ⠿ » : collée en haut, en bas, ou flottante.
- Maintenir le bouton du S Pen = gomme temporaire. Le doigt et la paume n'écrivent pas.

## Comment l'app est fabriquée
À chaque modification sur la branche `main`, GitHub Actions fabrique l'APK
(fichier `.github/workflows/fabriquer-apk.yml`), le signe avec la clé rangée dans le secret
`CLE_SIGNATURE`, puis le publie dans « Releases ».
