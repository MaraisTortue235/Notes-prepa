# Notes prépa

App Android de prise de notes manuscrites au S Pen (Galaxy Tab S7), faite avec Claude.

**Télécharger la dernière version :**
https://github.com/MaraisTortue235/Notes-prepa/releases/latest/download/notes-prepa.apk

## Version actuelle : V1
Une seule page à petits carreaux où l'on écrit au S Pen, pour juger la fluidité.
Le doigt et la paume n'écrivent pas. Un curseur règle l'épaisseur du trait de 0,10 à 5,00 mm (mémorisée) ; le bouton « Tout effacer » vide la page.

## Comment l'app est fabriquée
À chaque modification sur la branche `main`, GitHub Actions fabrique l'APK
(fichier `.github/workflows/fabriquer-apk.yml`) et le publie dans « Releases ».
