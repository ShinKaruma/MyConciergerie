# Générer l’APK Concierway signée

Partir du commit validé sur `dev`. L’identifiant d’application est
`com.ShinKaruma.conciergerie`. Avant une nouvelle publication, augmenter
`versionCode` et modifier `versionName` dans `app/build.gradle.kts`.
Conserver Android 8.0 (API 26) minimum. Pour le correctif des formulaires,
la version candidate est `1.1.1`, code `5`. Vérifier le manifeste stable avant
de publier : le code de la candidate doit être strictement supérieur.

## 1. Recette sur le commit candidat

- Vérifier le diff et lancer `./gradlew :app:testDebugUnitTest :app:assembleDebug`.
- Sur un appareil de recette, exécuter `./gradlew :app:connectedDebugAndroidTest`.
- Vérifier la création d’un appartement, d’un propriétaire depuis l’annuaire et
  depuis l’appartement, d’une location, d’un service et d’une prestation.
- Vérifier la modification d’un appartement, des dates d’une location et d’un
  service. La coche doit rester disponible dans la toolbar, y compris en paysage,
  avec clavier ouvert et sur un petit écran. Corriger les champs invalides sans
  que le formulaire se ferme; vérifier l’annulation sans création et l’absence
  de doublon après double appui.
- Vérifier les droits, la création en mode avion, puis la synchronisation à la
  reconnexion. La mise à niveau en place doit conserver le cache et la file
  offline.
- Faire valider le commit et fusionner sur `dev` avant le build de distribution.

## 2. Construire et vérifier la release

Renseigner les variables suivantes dans le gestionnaire de secrets de la CI
ou dans la session locale de build.

| Variable | Valeur |
| --- | --- |
| `CONCIERWAY_KEYSTORE` | Chemin absolu vers le keystore existant |
| `CONCIERWAY_STORE_PASSWORD` | Mot de passe du keystore |
| `CONCIERWAY_KEY_ALIAS` | Alias de la clé de distribution |
| `CONCIERWAY_KEY_PASSWORD` | Mot de passe de la clé |
| `CONCIERWAY_API_BASE_URL` | Adresse HTTPS de l’API cible, terminée par `/`, par exemple `https://api.example.test/api/` |

Construire avec `./gradlew :app:assembleRelease` ou
`gradlew.bat :app:assembleRelease` sur Windows. Vérifier la signature
de `app/build/outputs/apk/release/app-release.apk` avec
`apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk`
puis comparer le SHA-256 du certificat à la valeur de référence approuvée.
La variante release non configurée produit `app-release-unsigned.apk`.
La publication exige l’APK signée et vérifiée. Le build signé exige une URL HTTPS
explicite pour la connexion et les données métier. Vérifier l’accessibilité de
l’API cible avant publication. Le build debug utilise l’adresse LAN du workshop.

Conserver le même identifiant et la même clé de distribution à chaque version.
Android peut ainsi installer une version de code supérieur par-dessus la
version précédente et conserver les données locales. L’installation par-dessus
un build debug signé avec une autre clé demande un appareil ou un émulateur
de test distinct.

## 3. Publier après validation explicite

Tester l’installation par-dessus la version stable sur un appareil de recette,
avec `adb install -r app/build/outputs/apk/release/app-release.apk` (même
certificat). Ne pas désinstaller l’application pour effectuer ce test.

Transférer uniquement le fichier signé à l’opérateur du workshop, hors du
répertoire servi. Depuis le dépôt Symfony `api-conciergerie`, utiliser le
script existant (Python 3.11+, `aapt2` et `apksigner` disponibles) :

```sh
python3 tools/publish_android_release.py /chemin/de/depot/app-release.apk docker/workshop/downloads --certificate-sha256 EMPREINTE_PUBLIQUE_APPROUVEE
```

Remplacer `docker/workshop/downloads` par `CONCIERWAY_DISTRIBUTION_HOST_DIR`
si le workshop utilise un autre répertoire. Ne pas modifier le manifeste à la
main : le script vérifie la signature, le package et le code de version, puis
publie l’APK et le manifeste de façon atomique.

## 4. Vérifications après publication

- Vérifier `GET /api/app/version` sans JWT : version `1.1.1`, code `5`, URL,
  taille, SHA-256 et `mandatory: false`.
- Vérifier `GET /telechargement/android`, télécharger l’APK depuis l’URL stable,
  puis comparer son SHA-256 et le certificat avec la release validée.
- Conserver les APK précédentes (ne pas réutiliser une URL versionnée).
- Après validation, aligner `prod` sur le commit livré selon le flux Git habituel.

En cas de régression après publication, préparer une nouvelle release avec un
`versionCode` supérieur; ne pas redistribuer un ancien code ni remplacer les
fichiers versionnés déjà publiés. Aucun redéploiement Symfony ni migration SQL
n’est requis pour un correctif uniquement Android.
