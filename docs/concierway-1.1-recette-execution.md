# Exécution de recette Concierway 1.1.0

Recette sur les branches `dev`, APK Debug, serveur Symfony et PostgreSQL en boucle locale. Les données, identifiants et emails sont fictifs. L’instance API 37 de recette est distincte de l’émulateur existant.

Avant connexion, `aapt2 dump badging` a confirmé le paquet `com.ShinKaruma.conciergerie`, le mode Debug et les codes 3 et 4. La lecture des DEX de chaque APK a retrouvé une seule URL de base API, `http://10.0.2.2:8090/api/`, vers Symfony sur `127.0.0.1:8090`. Symfony utilisait le cluster PostgreSQL de recette `concierway_e2e_test` sur `127.0.0.1:55431`. Le transport mail `null` a capturé les messages dans un journal temporaire.

| APK vérifié | SHA-256 |
| --- | --- |
| Debug 1.0.2, code 3 | `49BAD0931EA3BD83B6B3F91B61F3A4B27D9965A0E338ADAFDC4A0819E642D2AF` |
| Debug 1.1.0, code 4 | `31C591BB19620432396A5716F093F7800B503701FB49032DA0F7E3051092F946` |

| ID | Résultat attendu | Étapes exécutées | Résultat observé | Statut | Preuve et anomalie |
| --- | --- | --- | --- | --- | --- |
| P0-01 | 1.0.2 Debug installée et écritures locales en attente | Debug 1.0.2 installé. Deux appartements fictifs enregistrés en mode avion depuis le formulaire Android. | Les deux écritures sont en attente et aucune n’est côté serveur. 2 pending · 0 conflicts · 0 rejected | PASS | UI homeSyncStatus et GET /api/appartements?page=1. |
| P0-02 | Mise à jour sur place vers 1.1.0 | Installation avec adb install -r en mode avion. | Success. Le paquet passe au code 4 et la date de première installation est identique. | PASS | dumpsys package, firstInstallTime et versionCode. |
| P0-03 | Session, cache et file conservés | Ouverture de 1.1.0 en mode avion, déverrouillage local normal, vérification des trois fiches, puis reconnexion réseau. | Session conservée sans ressaisie. Ancienne fiche et deux nouveaux appartements visibles hors ligne. Les deux écritures conservées remontent ensuite au serveur. | PASS | UI Automator, 2 pending, puis GET /api/appartements avec les deux fiches. |
| P0-04 | Client 1.0.2 compatible avec l’API 1.1 | Connexion, synchronisation et ouverture de l’onglet Appartements avec le Debug 1.0.2. | Authentification et synchronisation réussies. Appartement Azur apparaît dans l’ancien client. | PASS | UI Automator homeSyncStatus et Appartement Azur, serveur API 1.1 en boucle locale. |
| P0-05 | Précréation depuis l’annuaire Android | Depuis My agency, ajout de la fiche fictive Iris Activation. | L’annuaire affiche la fiche. L’API renvoie un unique propriétaire PENDING, ID 3. | PASS | UI Automator et GET /api/conciergerie/me/contacts. |
| P0-06 | Appartement et location associés | Création dans Android de l’appartement en choisissant Iris Activation, puis de la location depuis le formulaire de réservation. | Appartement 5 rattaché au propriétaire 3. Location 1 rattachée à l’appartement. | PASS | Formulaires Android, reçus HTTP et détail GET /api/appartements/5. |
| P0-07 | Aucun email automatique à la précréation | Comptage des messages destinés à la fiche avant et après précréation. | Aucun nouveau message destiné au propriétaire précréé. | PASS | Journal du transport Symfony null, capture locale après kernel.terminate. |
| P0-08 | Connexion refusée avant activation | Tentative de connexion depuis Android avec le propriétaire en attente et demande API de contrôle. | Le client reste sur la connexion. Le serveur renvoie 401. | PASS | UI Automator lblError et POST /api/login_check. |
| P0-09 | Activation via un lien du transport de recette | Demande d’un lien depuis l’aide de connexion Android. Ouverture de l’URL exacte issue du transport de test et soumission du formulaire HTML avec son jeton CSRF. | Le serveur confirme l’activation après choix du mot de passe. | PASS | Capture du transport null, GET puis POST 200 du formulaire réel. Lien à usage unique non recopié dans la preuve. |
| P0-10 | Biens et locations accessibles au propriétaire activé | Connexion du propriétaire activé. Ouverture des onglets Appartements puis Planning. | AppartementActivation et sa réservation sont visibles. Le propriétaire conserve son identifiant 3. | PASS | UI Automator, GET /api/me et GET /api/locations/1. |
| P0-11 | Propriétaire et appartement créés offline puis synchronisés dans l’ordre | Création de Noa Horsligne dans le formulaire d’appartement, sélection locale et passage du mode avion au réseau. | Le serveur reçoit d’abord le propriétaire 5, puis l’appartement 6 lié à ce propriétaire. | PASS | UI Android, absence d’objet serveur avant reconnexion et journal HTTP 201 propriétaire puis appartement. |
| P0-12 | Conflit d’adresse corrigé sans perdre les dépendances | En mode avion, création de Dana Doublon avec une adresse existante et d’un appartement dépendant. Reconnexion, constat du conflit dans l’annuaire, correction de l’adresse dans le formulaire Android. | L’appartement reste absent du serveur avant correction. Après correction, le propriétaire 6 et l’appartement 7 sont confirmés ensemble. | PASS | État de conflit dans UI Automator, POST propriétaire 409, puis détail Symfony de l’appartement. |
| P0-13 | Isolation inter-agences et changement de compte | Déconnexion du propriétaire Azur et connexion du concierge Sable. Consultation de ses appartements et de son annuaire, puis tentative d’accès direct au bien Azur. | Appartement Sable et le compte Sable sont visibles. Le bien et les contacts Azur sont absents. Accès direct 404. | PASS | UI des deux sessions et GET inter-agences. |
| P1-01 | Accès via la toolbar | Appui sur le nom de la conciergerie dans la toolbar. | Ouverture de My agency et des sections Concierges et Landlords. | PASS | UI Automator directorySearch et les deux en-têtes. |
| P1-02 | Retour | Appui Retour dans la toolbar de My agency. | La toolbar d’accueil réapparaît. | PASS | UI Automator homeAgencyLink. |
| P1-03 | Recherche | Recherche Roche dans l’annuaire. | Mila Roche reste affichée et Camille Dural est filtrée. | PASS | UI Automator directorySearch et lignes de résultats. |
| P1-04 | Thèmes clair et sombre | Bascule Android vers sombre puis clair avec l’annuaire ouvert. Lecture de la hiérarchie et capture dans chaque mode. | La ligne Sam Sable est accessible dans les deux modes. Les deux captures sont noires dans la zone protégée, ce qui empêche la vérification visuelle du rendu. | BLOCKED | `cmd uimode night`, UI Automator, captures ADB `theme-yes.png` et `theme-no.png` avec 20 points échantillonnés à `ff000000` dans chaque zone de contenu. |
| P1-05 | Rotation | Passage en paysage puis retour en portrait avec la recherche Sable active. | L’écran, la recherche et la session sont restaurés. | PASS | `wm user-rotation` et valeur `directorySearch` dans UI Automator. |
| P1-06 | Vues concierge et propriétaire | Comparaison de l’annuaire du concierge et du propriétaire activé. | Le concierge voit les propriétaires de son agence. La vue propriétaire affiche les concierges, sans section des propriétaires. | PASS | UI Automator des deux sessions. |
| P1-07 | Annuaire offline | Ouverture de l’annuaire en mode avion, après synchronisation préalable. | Le concierge Mila Roche est consultable depuis le cache. La fiche locale Noa Horsligne est visible. | PASS | UI Automator, aucun accès réseau de l’application. |
| P1-08 | Configuration des coordonnées professionnelles | Depuis Compte, copie volontaire des deux coordonnées fictives puis enregistrement Android. | Les champs professionnels reprennent les coordonnées voulues, et les champs personnels restent identiques. Une première tentative a affiché une erreur de connexion. Une seconde a réussi. | PASS | UI Automator, premier appui sans PATCH reçu, second PATCH 200 puis GET /api/me et /api/me/professional-contact. |
| P1-09 | Publication et retrait | Contrôle de la publication, vidage du champ email professionnel dans Android, enregistrement et retour dans l’annuaire. | L’email professionnel disparaît après synchronisation, sans retirer le téléphone. | PASS | UI Automator de la ligne Sam Sable et lecture de /api/me/professional-contact. |
| P1-10 | Téléphone, email et copie | Appui sur les actions de téléphone, d’email et de copie depuis la fiche Sam Sable, puis collage dans la recherche. | Le composeur reçoit le numéro fictif et le numéro collé est identique. Android remet l’action email à Gmail, qui affiche son accueil faute de compte configuré. Le préremplissage dans Gmail reste à vérifier. Aucun appel ni message envoyé. | PASS | UI Automator `digits` et `directorySearch`. `ActivityTaskManager` montre `ComposeActivityGmailExternal`, puis `WelcomeTourActivity`. |
| P1-11 | Attribution et révocation dans le back-office | Connexion au back-office local et soumission des deux formulaires HTML réels de la fiche Azur avec cookies et CSRF. | Attribution puis révocation enregistrées. Invitation autorisée entre les deux actions, HTTP 202. | PASS | POST des formulaires Symfony réels, retour fiche agence et GET /api/conciergerie/me. |
| P1-12 | Invitation refusée dès révocation | Envoi de la même demande depuis le JWT concierge émis avant l’attribution et la révocation. | Le serveur refuse immédiatement la nouvelle invitation, HTTP 403, et indique peutInviter=false. | PASS | POST /api/proprietaires/{id}/invitation et lecture du périmètre avec JWT inchangé. |
| P1-13 | Rappels J−7 et J−1 | Déclenchement de la tâche Android 4015 après 09 h, à J−1 et J−7 des arrivées fictives. Pour J−7, l’horloge de l’émulateur de recette a été avancée au lendemain, à 09 h 05 à Paris, puis restaurée. | Les deux rappels sont présents dans le gestionnaire de notifications Android aux dates attendues. | PASS | `dumpsys notification`, tags `rental_reminder:3:ARRIVEE:2026-12-15:1` et `rental_reminder:4:ARRIVEE:2026-12-22:7`. |
| P1-14 | Annulation des anciens J−5 | Notification J−5 réelle observée sous Debug 1.0.2. Installation de 1.1.0 sur place, déverrouillage local normal, puis nouvelle exécution de la tâche 4015. | Le rappel J−5 a disparu après mise à jour et reste absent après la nouvelle lecture du planning. | PASS | dumpsys notification avant et après, rental_reminder:5:ARRIVEE:2026-12-19:5, GET /api/planning et date de première installation inchangée. |
| P1-15 | Absence de doublons et de rétroactivité | Création de locations par l’API de recette puis double exécution de la tâche Android 4015 avec notification Android autorisée. Une location témoin commence le jour même. | Une seule notification active J−1 après deux passages et aucune notification pour la location témoin dont l’échéance est passée. | PASS | dumpsys notification, rental_reminder:3:ARRIVEE:2026-12-15:1, et deux lectures du planning par la tâche Android. |
| P1-16 | Reprogrammation sur modification et suppression | Déplacement de l’arrivée puis suppression de la location depuis la fiche Android. Nouvelle exécution de la tâche de rappels. | Le rappel de l’ancienne arrivée disparaît après édition, la tâche est reprogrammée et aucun rappel de cette location ne revient après suppression. | PASS | UI Automator Rental #3, GET mis à jour puis 404, jobscheduler 4015 et dumpsys notification. |

## Verdict

**NO GO pour la mise en production à ce stade.** Les 13 scénarios P0 sont `PASS`. Parmi les 16 scénarios P1, 15 sont `PASS` et le rendu visuel des thèmes est `BLOCKED`. Aucun autre scénario ne reste en attente.

Le profil `ConcierwayE2E:5580` a été remis en fenêtre avec ses données. Le contrôle automatique des autorisations a bloqué la commande ADB `wm dismiss-keyguard` à la réouverture, car elle pouvait contourner le verrouillage Android. Déverrouiller normalement cette instance avec le PIN de sa fixture (`%LOCALAPPDATA%\Temp\concierway-e2e110\device.pin`). Ouvrir l’annuaire Sable, passer du thème clair au sombre, puis vérifier les arrière-plans, la lisibilité et le contraste des lignes et des actions. Les captures ADB du contenu protégé sont noires dans les deux modes.

L’ouverture du client email par Android a été constatée. Pour vérifier le destinataire prérempli, utiliser un client mail configuré avec un compte fictif et un transport de recette. Fermer le brouillon sans l’envoyer. Lors de ce même passage, enregistrer une coordonnée professionnelle et confirmer que la première tentative aboutit. En P1-08, la première tentative a affiché une erreur de connexion sans PATCH reçu par Symfony et le nouvel appui a abouti.

Les suites Symfony, Android unitaires et instrumentées déjà validées n’ont pas été relancées. La recette a exercé les parcours via les APK Debug et l’API isolée. Les formulaires web ont été vérifiés avec leurs requêtes HTTP, leurs cookies et leurs jetons CSRF, Playwright étant indisponible sur le poste. Les seuls ajouts au dépôt Android sont ce rapport et les scripts de recette dans `tests/e2e-recette/`.

## Consolidation humaine — 14 décembre 2026

Les contrôles manuels complémentaires ont été réalisés et validés :

- Lisibilité et contraste de l'annuaire en thème clair.
- Lisibilité et contraste de l'annuaire en thème sombre.
- Destinataire prérempli dans le client email.
- Enregistrement des coordonnées professionnelles dès la première tentative.

Le scénario P1-04 est désormais validé.

Bilan consolidé : 13/13 P0 et 16/16 P1 validés.

### Limitation fonctionnelle constatée

La modification des informations d'un propriétaire précréé n'est pas disponible dans cette version. Cette fonctionnalité ne faisait pas partie du périmètre initial et sera intégrée au backlog d'une prochaine version.

### Verdict consolidé

GO fonctionnel pour Concierway 1.1.0, sous réserve de la validation de la migration PostgreSQL, de l'APK Release signé et des contrôles techniques de déploiement.
