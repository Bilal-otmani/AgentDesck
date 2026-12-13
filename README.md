<img width="6160" height="5760" alt="bilal-otmani-agentdesck-diagram" src="https://github.com/user-attachments/assets/50d99253-46f1-4db6-97c0-8ba21eaa1364" />
# AgentDesk

Prototype Spring Boot d’un service de support e-commerce agentique, basé sur le cahier des charges du chapitre 10 du PDF fourni. Le projet utilise Spring Boot 4.0, Spring AI 2.0, Java 17, PostgreSQL/PGvector, Ollama, Kafka, Keycloak, Micrometer/OTLP et Resilience4j.

## Démarrer

Prérequis : Docker Desktop avec Docker Compose et assez de mémoire/disque pour les modèles Ollama. Le profil de démonstration charge `qwen3:8b` et `nomic-embed-text` au premier démarrage.

```powershell
docker compose up --build
```

L’API démarre sur `http://localhost:8090`, Keycloak sur `http://localhost:8180`, et Grafana sur `http://localhost:3000`. `docker compose up` télécharge les modèles Ollama si nécessaire.

## Parcours de démonstration

Le profil démo est volontairement sans OAuth. L’identité client est fournie avec `X-Customer-Id`; cette valeur est réservée aux démonstrations locales et ne doit jamais être acceptée d’un client en production.

Créer deux commandes de démonstration :

```powershell
Invoke-RestMethod -Method Post http://localhost:8090/api/v1/orders -ContentType 'application/json' -Body '{"orderId":"C-1042","customerId":"client-1","amountMad":180,"status":"EXPEDIEE"}'
Invoke-RestMethod -Method Post http://localhost:8090/api/v1/orders -ContentType 'application/json' -Body '{"orderId":"C-2077","customerId":"client-2","amountMad":1200,"status":"LIVREE"}'
```

Poser une question sur une politique :

```powershell
Invoke-RestMethod -Method Post http://localhost:8090/api/v1/conversations/demo-1/messages -Headers @{ 'X-Customer-Id'='client-1' } -ContentType 'application/json' -Body '{"message":"Quels sont les délais de livraison vers Agadir ?"}'
```

Consulter une commande et demander un remboursement :

```powershell
Invoke-RestMethod -Method Post http://localhost:8090/api/v1/conversations/demo-2/messages -Headers @{ 'X-Customer-Id'='client-1' } -ContentType 'application/json' -Body '{"message":"Où est ma commande C-1042 ?"}'
Invoke-RestMethod -Method Post http://localhost:8090/api/v1/conversations/demo-3/messages -Headers @{ 'X-Customer-Id'='client-1' } -ContentType 'application/json' -Body '{"message":"Je veux être remboursé pour C-1042, article cassé"}'
Invoke-RestMethod -Method Post http://localhost:8090/api/v1/conversations/demo-4/messages -Headers @{ 'X-Customer-Id'='client-2' } -ContentType 'application/json' -Body '{"message":"Je demande le remboursement de C-2077"}'
```

La demande de 1 200 MAD reste en attente. L’opérateur la valide ainsi :

```powershell
Invoke-RestMethod -Method Post http://localhost:8090/api/v1/refunds/C-2077/approve -Headers @{ 'X-Operator-Id'='operator-demo' }
```

Publier un retard (la valeur Kafka est le numéro de commande en texte brut) :

```powershell
docker compose exec kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:9092 --topic orders.delivery-delayed
```

Saisir `C-1042`, puis vérifier le statut par le scénario de suivi. Le tableau de bord est disponible sur `GET /api/v1/dashboard`; les métriques Prometheus sont exposées sur `/actuator/prometheus`.

## API

- `POST /api/v1/conversations/{id}/messages` : route vers support, logistique, facturation ou escalade.
- `POST /api/v1/knowledge/ingest` : ajoute un texte documentaire au store vectoriel.
- `POST /api/v1/orders` : endpoint d’initialisation de données de démonstration.
- `POST /api/v1/refunds/{orderId}/approve` : validation opérateur.
- `POST /api/v1/escalations/{conversationId}/resolve` : résolution d’escalade.
- `GET /api/v1/dashboard` : volume, coûts estimés (actuellement à zéro, le relevé de tokens/coût fournisseur reste à brancher), escalades et validations en attente.
- `POST /mcp` : serveur MCP Streamable HTTP avec l’outil documentaire `search_official_policies`.

Les politiques de démonstration sont dans `policies/` et sont indexées au démarrage. Remplacez-les par les documents officiels avant d’évaluer la fidélité des réponses.

## Sécurité et limites du profil démo

Le cahier des charges exige OAuth2, identité client, moindre privilège et validation humaine. `OAUTH_ENABLED=false` ne sert qu’aux scénarios locaux. Pour l’intégration Keycloak, le realm de démonstration est fourni sous `keycloak/`; activez `OAUTH_ENABLED=true`, configurez l’issuer avec `KEYCLOAK_ISSUER_URI` et placez l’API derrière un gateway qui vérifie le jeton puis transmet l’identité vérifiée. Le contrôleur utilise `sub` du JWT côté client et exige le rôle realm `operator` pour les actions opérateur. La passerelle, les secrets, les règles réseau, les quotas et le stockage durable des conversations doivent être configurés avant tout déploiement partagé.

Les commandes d’écriture passent par des contrôles Java de propriétaire de commande. Les outils ne font pas de SQL/commande généré par le modèle. Les montants viennent de la commande en base, jamais du message client. Les remboursements utilisent une clé d’idempotence et dépassant 300 MAD demandent une validation opérateur. Les documents RAG sont explicitement traités comme contenu non fiable. La notification de retard est persistée en base; un connecteur e-mail/SMS reste à brancher. L’endpoint MCP doit rester derrière un périmètre réseau/authentification : l’implémentation MCP n’applique pas elle-même l’authentification.

## Correspondance avec le cahier des charges

Cette livraison met en place un prototype exécutable centré sur l’orchestrateur. Les packages `api`, `core` et `config` regroupent pour l’instant les frontières de domaine dans un même processus. Les modules et ports indépendants (`gateway`, `support-agent`, `billing-agent`, `logistics-agent`, `knowledge-service`, `order-service`, `billing-service`, `config-server`) ainsi que la délégation A2A et les serveurs MCP autonomes restent à extraire pour atteindre l’architecture cible complète. Le RAG, un outil MCP documentaire, le Kafka retard, les remboursements idempotents, l’escalade, les indicateurs et la configuration de résilience forment le socle de démonstration à étendre vers cette cible.
