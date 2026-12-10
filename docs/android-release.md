# Générer l’APK Concierway signée

Partir du commit validé sur `dev`. L’identifiant d’application est
`com.ShinKaruma.conciergerie`. Avant une nouvelle publication, augmenter
`versionCode` et modifier `versionName` dans `app/build.gradle.kts`.
La première version configurée est `1.0`, code `1`, avec Android 8.0
(API 26) minimum.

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

Transférer uniquement le fichier signé à l’opérateur du workshop. Publier
l’APK et son manifeste avec le script du dépôt Symfony, en fournissant
l’empreinte publique du certificat approuvé.
