# Recette et mise en service de Concierway 1.1.0

## Base de développement

Les branches locales `dev` d’Android et de Symfony ont été avancées jusqu’aux
commits de production respectifs `441bb88` et `5c03a70`. Le correctif
d’inscription et de thème ainsi que l’icône 1.0.2 font partie de la base Android.
Les travaux juridiques locaux du dépôt Symfony sont indépendants de cette version.

## Contrat et stockage

- La précréation conserve le `User` obligatoire du profil Doctrine et utilise
  le même identifiant propriétaire avant et après l’activation. Les tickets
  d’activation réutilisent le service de liens de compte et nécessitent le choix
  d’un mot de passe par le propriétaire.
- La création Android passe par la file existante. Si l’appartement référence
  un propriétaire local, il attend son reçu avant de remplacer l’IRI temporaire.
  En cas de doublon email, corriger la fiche locale conserve l’identifiant local
  et ses dépendances et soumet une nouvelle clé idempotente.
- L’annuaire remplace un instantané Room chiffré existant après réception de toutes
  les pages. L’instantané est lié à l’agence, au type de compte et à la session.
  La rotation de session invalide les anciennes coordonnées. Le schéma Room reste
  en version 6. Les migrations existantes restent utilisables.
- Le serveur utilise des champs dédiés pour les coordonnées professionnelles et
  limite l’annuaire propriétaire aux concierges actifs. Les champs sont vides
  tant qu’une publication n’a pas été autorisée par la conciergerie.

## Checklist sur données fictives

- [ ] Mettre à jour un appareil Android 1.0.2 avec des écritures locales encore
  en file. Ouvrir la même session, vérifier que les données et le journal ont
  survécu et que les écritures peuvent être synchronisées.
- [ ] Ouvrir **Ma conciergerie** depuis le nom de l’agence. Contrôler le retour à
  l’onglet initial et le menu du compte. Répéter en clair, en sombre et après
  rotation de l’écran avec une recherche en cours.
- [ ] Côté concierge, chercher une personne par prénom puis par nom. Contrôler
  les sections et statuts, le composeur sans appel, le brouillon email et la copie
  d’une coordonnée. Côté propriétaire, vérifier la liste des concierges actifs et
  l’absence de la section des autres propriétaires.
- [ ] Précréer un propriétaire depuis l’annuaire, vérifier l’absence de mail
  automatique, puis lui associer un appartement et une location. Tester
  l’invitation avec un concierge explicitement habilité.
- [ ] Passer hors connexion. Vérifier la date du cache, créer un autre
  propriétaire depuis le formulaire d’appartement, sélectionner cette fiche
  et enregistrer. Revenir en ligne et vérifier la création du profil avant
  l’appartement et la présence d’un seul profil serveur.
- [ ] Provoquer un doublon avec une adresse de fixture. Corriger la fiche depuis
  l’annuaire, garder les opérations en attente et vérifier le rattachement au
  nouvel identifiant serveur après synchronisation.
- [ ] Depuis la connexion, demander un lien d’activation avec une adresse
  fictive. Vérifier les réponses pour un lien expiré et un lien utilisé. Choisir
  un mot de passe avec un lien valide, puis vérifier les biens déjà rattachés.
- [ ] Changer de compte et retester en mode avion. Retirer un contact ou changer
  les permissions sur la base de recette, synchroniser puis vérifier que les
  données ne réapparaissent pas en mode avion.
- [ ] Préparer des rappels fictifs de début et de fin de location aux échéances
  J−7 et J−1, avec un ancien rappel J−5 déjà affiché. Vérifier l’annulation de J−5,
  la conservation de J−1 et l’absence de rattrapage des journées écoulées.
  Déplacer puis supprimer une location, synchroniser et redémarrer l’appareil.

## Ordre de mise en service

1. Faire valider le diff de chaque branche `dev` et la recette. Inclure les
   nouveaux fichiers dans la revue Git. Les travaux juridiques nécessitent leur
   propre validation.
2. Préparer une sauvegarde et un point de restauration selon la procédure
   d’exploitation habituelle. Appliquer la migration Doctrine
   `Version20261214100000` avant d’activer le code serveur 1.1.
3. Mettre à disposition l’API 1.1 sur la préproduction. Vérifier l’accès avec le
   client 1.0.2, puis le client 1.1. Confirmer l’envoi des liens par le transport
   mail de préproduction avant la publication.
4. Mettre en service l’API validée avant la distribution de l’APK 1.1 signé.
   Garder le client 1.0.2 compatible pendant la période de mise à jour. Effectuer
   la signature et la mise en ligne manuellement selon la procédure Android.

La migration de schéma est additive. En cas de retour au code serveur précédent,
conserver les colonnes ajoutées. Les profils déjà en attente conserveront leurs
données métier, mais le parcours d’activation 1.1 devra être à nouveau disponible
pour activer ces profils.

## Décisions à valider

- Pour chaque conciergerie, confirmer les coordonnées professionnelles qui
  peuvent être publiées et le ou les concierges habilités à inviter.
- Pour les droits administratifs futurs, conserver le type métier de `User`
  et séparer les habilitations par agence et utilisateur. Une attribution
  future enregistrera une permission nommée, l’auteur, la date d’attribution
  et la révocation. Elle ne modifie ni le type métier ni le pare-feu de
  l’administration globale.
- Représenter le référent contractuel par une relation distincte de l’agence
  vers un concierge actif de cette agence. Initialiser la relation à vide.
  Après décision humaine, enregistrer le choix de la conciergerie, le faire
  confirmer par l’administration de plateforme et auditer son remplacement.
  Une désignation de référent ne confère pas d’habilitation par elle-même.
  Les droits métier actuels sont conservés sans nomination automatique.

## Fichiers de la mission

### Android — MyConciergerie

- Version et recette — `app/build.gradle.kts`, `docs/concierway-1.1-recette.md`.
- Sous `app/src/main/java/com/ShinKaruma/conciergerie/` — `HomeFragment.java`,
  `LoginFragment.java`, `account/AgencyDirectoryFragment.java`,
  `account/OwnerForm.java`, `adders/AddAppartmentActivity.java`,
  `pojo/AgencyDirectory.java`, `pojo/OwnerDraft.java`.
- Réseau et session — `network/APIInterface.java`, `network/SessionManager.java`,
  `network/SessionVault.java`.
- Cache et synchronisation — `database/OfflineOperationDao.java`,
  `repository/BusinessSyncRepository.java`, `repository/DirectoryRepository.java`,
  `repository/OfflineWrites.java`, `repository/OutboundSync.java`,
  `sync/BusinessSync.java`, `sync/OfflineActivityDialog.java`.
- Rappels — `notifications/RentalReminderJobService.java`,
  `notifications/RentalReminderPlan.java`, `notifications/RentalReminders.java`.
- Sous `app/src/main/res/` — `layout/activity_add_appartment.xml`,
  `layout/fragment_home.xml`, `layout/fragment_agency_directory.xml`,
  `layout/item_directory_section.xml`, `values/strings.xml`,
  `values-fr/strings.xml`.
- Tests — `app/src/test/java/com/ShinKaruma/conciergerie/notifications/RentalReminderPlanTest.java`,
  `app/src/androidTest/java/com/ShinKaruma/conciergerie/notifications/ReminderUpgradeTest.java`,
  `app/src/androidTest/java/com/ShinKaruma/conciergerie/repository/BusinessSyncRepositoryTest.java`.

### Symfony — api-conciergerie

- Contrat et migration — `docs/concierway-1.1-api.md`,
  `migrations/Version20261214100000.php`.
- Contrôleurs — `src/Controller/AccountLinkController.php`,
  `src/Controller/AgencyDirectoryController.php`,
  `src/Controller/OwnerProvisioningController.php`.
- Entités et services — `src/Entity/Conciergerie.php`, `src/Entity/User.php`,
  `src/Service/AccountActions.php`, `src/EventSubscriber/OfflineWriteSubscriber.php`.
- Sécurité — `config/packages/security.yaml`, `src/Security/BusinessAccountChecker.php`.
- Formulaires existants — `templates/site/account-action.html.twig`,
  `templates/site/account-link.html.twig`.
- Qualification — `tests/management_api_smoke.php`.
