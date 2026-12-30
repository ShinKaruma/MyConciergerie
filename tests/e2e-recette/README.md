# Recette E2E Concierway 1.1

Les sélecteurs des actions de formulaire sont adaptés à la candidate 1.1.1.
Pour reproduire la recette historique 1.1.0, utiliser les scripts du commit
`91271899`.

- Lancer `Start-Fixture.ps1` avec PowerShell 7 sur un poste équipé de PHP et
  PostgreSQL. Il ouvre les ports 8090 et 55431 sur la boucle locale et crée un
  cluster temporaire dans `%TEMP%\concierway-e2e110`. Il refuse de réutiliser un
  port ou une base. Le transport Symfony `null` conserve les messages envoyés
  en test dans le journal temporaire `mail.jsonl`, sans serveur SMTP.
- Créer une instance jetable de Medium Phone API 37 nommée `ConcierwayE2E`
  sur le port ADB 5580. Les scripts contrôlent le nom du profil avant de l’utiliser.
- Pour 1.0.2, exporter le commit Android `441bb88` dans une copie temporaire.
  Configurer `concierway.debug.api.url=http\://10.0.2.2\:8090/api/` dans le
  `local.properties` de la copie et compiler avec
  `.\gradlew.bat --no-daemon :app:assembleDebug`.
- Importer `Recette.ps1` avec `. .\tests\e2e-recette\Recette.ps1`. Appeler
  `Confirm-E2eApk` pour chaque APK avec sa version et son code. Le contrôle
  lit le manifeste Debug et les adresses de base API présentes dans le bytecode.
  N’installer aucun des deux APK si ce contrôle échoue.
- Pour la migration, installer le 1.0.2 Debug, connecter le concierge fictif,
  attendre la première synchronisation, puis créer deux appartements en mode
  avion. Avec le même package et le même certificat Debug, installer 1.1.0 par
  `adb install -r` sans rétablir le réseau. Déverrouiller normalement, vérifier
  la file et le cache, puis reconnecter et confirmer les reçus.
- Depuis la session Android du concierge Azur, exécuter les phases
  `Owner`, `Offline`, `Conflict` et enfin `Activation` avec
  `Invoke-Scenarios.ps1 -Phase <phase>`. Chaque phase écrit ses constats
  dans le rapport. Après un incident, utiliser les fonctions de `Recette.ps1`
  pour reprendre à l’étape bloquante avant de passer à la phase suivante.
- `Invoke-Platform.ps1` vérifie les formulaires administratifs réels avec
  cookies et CSRF, ainsi que l’effet de la révocation avec le même JWT.
- Depuis la session Android du concierge Sable, `Invoke-Directory.ps1` couvre
  l’affichage, la publication, les actions et le retrait. `-Phase Display`,
  `Publish`, `Actions` ou `Withdraw` permet de reprendre indépendamment.
  Les actions nécessitent des coordonnées déjà publiées. Pour le retrait,
  conserver l’email fictif publié jusqu’au début de la phase.
- Toujours depuis la session Sable, `Invoke-Reminders.ps1 -Phase Seed` prépare
  trois locations fictives par l’API de recette. Exécuter `DayOne` après 09 h,
  heure de Paris, puis `EditDelete` tant que le rappel J−1 est actif.
  `DaySeven` s’exécute après 09 h le lendemain de la préparation. Pour accélérer
  ce dernier contrôle, utiliser la date simulée sur `ConcierwayE2E` uniquement.
  Consigner puis restaurer l’heure et le réglage de date automatique.
- Pour `Invoke-LegacyReminder.ps1`, démarrer une seconde instance isolée de
  Medium Phone API 37 nommée `ConcierwayLegacyE2E` sur le port 5582, sans
  application préexistante. Le script contrôle les deux APK, déclenche un
  rappel J−5 sous 1.0.2, puis installe 1.1.0 avec `adb install -r`.
- `View-E2e` restitue des lignes ciblées de l’arbre Android sans texte des
  champs éditables. Les dumps bruts, les messages d’activation et les paramètres
  générés restent dans les espaces temporaires. Ne pas les versionner.
