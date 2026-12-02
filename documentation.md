# Résilience des créations utilisateur et du routage Gateway

## Objectif

Cette implémentation ajoute une tolérance simple aux pannes transitoires :

- le `user-wallet-service` retente la création complète d'un compte, avec une limite de temps par tentative ;
- le Gateway retente certaines requêtes de lecture et protège chaque microservice avec un circuit breaker et une limite de temps ;
- les erreurs métier ne sont pas retentées ;
- un identifiant de provisionnement stable permet de retrouver dans Keycloak un compte créé dont la réponse HTTP a été perdue.

## Création d'un compte dans user-wallet-service

1. `UserProvisioner` génère un UUID une seule fois pour cette opération.
2. `ResilientUserProvisioner` transmet le même UUID à chaque tentative Resilience4j.
3. `TransactionalUserProvisioner` vérifie d'abord si cet UUID est déjà présent en base. Si oui et que le téléphone et l'email correspondent, il retourne le compte existant.
4. L'UUID est envoyé à Keycloak dans l'attribut privé `provisioning_id`. Si la création répond par une erreur temporaire ou si la réponse est perdue, le service recherche le nom d'utilisateur exact dans Keycloak et compare cet attribut avant de réutiliser l'identifiant Keycloak.
5. Le profil et le portefeuille sont enregistrés dans la transaction. L'identifiant de provisionnement est également conservé dans `users.provisioning_id`.
6. La mise à jour du profil Keycloak conserve cet attribut afin qu'une tentative suivante puisse encore réconcilier la même opération.

Les erreurs Keycloak transitoires sont regroupées dans `KeycloakUnavailableException`. La configuration Resilience4j ne retente que cette exception et les timeouts. Les réponses 400, 401, 403, 404 et 409 restent des erreurs non retentées, sauf qu'un 409 est d'abord vérifié contre l'UUID de provisionnement : seul le compte créé par la même opération peut être réutilisé.

La colonne `provisioning_id` est nullable pour les comptes existants et unique pour les nouvelles opérations. Le projet utilise `spring.jpa.hibernate.ddl-auto: update`; Hibernate ajoute donc la colonne et son unicité au démarrage. L'attribut `provisioning_id` est aussi déclaré dans le profil utilisateur du realm Keycloak avec une visibilité réservée aux administrateurs. Si le realm existe déjà, vérifier que sa configuration de profil utilisateur a été mise à jour : l'import initial du realm ne remplace pas nécessairement la configuration d'un realm déjà créé.

### Limite d'idempotence

Cette protection couvre les retries internes d'une même invocation du service. L'UUID n'est pas reçu du client ni conservé comme clé d'idempotence durable au-delà de cette invocation. Si le processus s'arrête après la création Keycloak et avant de renvoyer la réponse, une nouvelle requête client génère un nouvel UUID. Le nom d'utilisateur unique empêche une seconde création du même compte, mais cette nouvelle requête peut recevoir un conflit plutôt que rejouer le résultat original. Un contrat public `Idempotency-Key` avec stockage durable de la réponse n'est pas inclus.

## Routage Gateway

Les routes construites depuis Eureka appliquent, dans l'ordre :

1. `StripPrefix` ;
2. `CircuitBreaker`, nommé par identifiant de service, avec fallback et TimeLimiter ;
3. `Retry`, uniquement sur les méthodes configurées (GET par défaut).

Le Retry Gateway couvre les erreurs de connexion et timeout, ainsi que les statuts 429, 500, 502, 503 et 504. Les POST, PUT, PATCH et DELETE ne sont pas rejoués, afin de ne pas répéter des opérations avec effet de bord. Le circuit breaker compte les erreurs de connexion, les timeouts et les statuts 500, 502, 503 et 504. Le statut 429 est retenté, mais ne fait pas ouvrir le circuit : il peut représenter une limitation de débit plutôt qu'une indisponibilité du service.

Le TimeLimiter Gateway englobe la requête routée et ses retries. Il s'applique aux routes des microservices, pas aux routes de relais direct vers Keycloak.

## Propriétés de configuration

### `user-wallet-service/src/main/resources/application.yaml`

| Propriété | Valeur | Signification |
|---|---:|---|
| `koba-pay.keycloak.timeout` | `1s` | Timeout de connexion et de réponse de chaque appel HTTP Keycloak. Une création effectue plusieurs appels séquentiels ; cette valeur est maintenue courte par rapport à la limite de 8 s d'une tentative. |
| `resilience4j.retry.instances.user-provisioning.max-attempts` | `3` | Nombre maximal d'appels, tentative initiale comprise. |
| `resilience4j.retry.instances.user-provisioning.wait-duration` | `300ms` | Pause avant le premier retry. |
| `resilience4j.retry.instances.user-provisioning.enable-exponential-backoff` | `true` | Active le délai exponentiel. |
| `resilience4j.retry.instances.user-provisioning.exponential-backoff-multiplier` | `2` | Double le délai ; les deux pauses sont donc 300 ms et 600 ms. |
| `resilience4j.retry.instances.user-provisioning.retry-exceptions` | exception Keycloak temporaire et timeout | Seules ces exceptions déclenchent un retry ; les erreurs métier ne sont pas dans cette liste. |
| `resilience4j.timelimiter.instances.user-provisioning.timeout-duration` | `8s` | Durée maximale d'une tentative pour l'ensemble du provisionnement. |
| `resilience4j.timelimiter.instances.user-provisioning.cancel-running-future` | `true` | Demande l'annulation de la tâche de la tentative lorsqu'elle dépasse sa limite. |

### `kobapay-gateway/src/main/resources/application.yaml`

| Propriété | Valeur | Signification |
|---|---:|---|
| `koba-pay.gateway.resilience.retry.retries` | `${GATEWAY_RETRY_RETRIES:2}` | Nombre de retries après l'appel initial, soit trois tentatives au maximum par route. |
| `koba-pay.gateway.resilience.retry.methods` | `GET` | Méthodes autorisées au retry ; les écritures HTTP ne sont pas rejouées. |
| `koba-pay.gateway.resilience.retry.statuses` | 429, 500, 502, 503, 504 | Statuts HTTP qui déclenchent le retry. |
| `koba-pay.gateway.resilience.retry.exceptions` | `IOException`, `TimeoutException` | Erreurs de transport et timeouts qui déclenchent le retry. |
| `koba-pay.gateway.resilience.retry.first-backoff` | `300ms` | Pause avant le premier retry. |
| `koba-pay.gateway.resilience.retry.max-backoff` | `600ms` | Plafond du délai exponentiel. |
| `koba-pay.gateway.resilience.retry.factor` | `2` | Multiplicateur du backoff ; avec deux retries, les pauses sont 300 ms et 600 ms. |
| `koba-pay.gateway.resilience.circuit-breaker.sliding-window-size` | `20` | Nombre d'appels récents considérés par service. |
| `koba-pay.gateway.resilience.circuit-breaker.minimum-number-of-calls` | `10` | Nombre minimal d'appels avant d'évaluer le taux d'échec. |
| `koba-pay.gateway.resilience.circuit-breaker.failure-rate-threshold` | `50` | Pourcentage d'échecs qui ouvre le circuit. |
| `koba-pay.gateway.resilience.circuit-breaker.wait-duration-in-open-state` | `15s` | Durée avant de laisser passer des appels de vérification. |
| `koba-pay.gateway.resilience.circuit-breaker.permitted-calls-in-half-open-state` | `5` | Nombre d'appels de vérification autorisés en état semi-ouvert. |
| `koba-pay.gateway.resilience.circuit-breaker.status-codes` | 500, 502, 503, 504 | Statuts qui comptent comme échecs du circuit breaker. |
| `koba-pay.gateway.resilience.time-limiter.timeout` | `${GATEWAY_TIME_LIMITER_TIMEOUT:40s}` | Limite totale d'une requête Gateway, retries inclus. |
| `spring.cloud.gateway.server.webflux.httpclient.connect-timeout` | `3000` ms | Durée maximale d'ouverture d'une connexion vers un service. |
| `spring.cloud.gateway.server.webflux.httpclient.response-timeout` | `60s` | Timeout HTTP client ; le TimeLimiter à 40 s borne normalement la requête avant cette limite. |

### Budgets de temps

Pour le user-wallet, le budget configuré est `3 × 8 s + 0,3 s + 0,6 s = 24,9 s` au maximum pour le provisionnement. La connexion et la réponse Keycloak ont chacune une limite de 1 s ; une première authentification d'administration et une réconciliation peuvent ajouter des appels séquentiels. Le TimeLimiter de 8 s demeure la limite effective d'une tentative : si Keycloak ou la base ne répond pas assez vite, la tentative est annulée et le retry repart avec le même UUID.

Le Gateway laisse 40 s à une requête, ce qui dépasse le budget de provisionnement de 24,9 s et laisse environ 15 s pour le login qui suit une inscription et le traitement HTTP. Les retries Gateway des GET ont au plus 900 ms de backoff cumulé. La limite Gateway reste supérieure à la limite du service appelée.

## Tests

Depuis la racine du dépôt, avec Java 21 :

```powershell
Set-Location user-wallet-service
mvn '-Dtest=KeycloakAdminClientTest,TransactionalUserProvisionerTest,UserProvisionerTest,UserServiceImplTest' test

Set-Location ..\kobapay-gateway
mvn '-Dtest=ServiceIdRouteDefinitionLocatorTest' test
```

Les tests ciblés vérifient la récupération après réponse de création Keycloak perdue, la classification des statuts temporaires et métier, la réutilisation d'un provisionnement déjà enregistré et les arguments exacts des filtres Gateway.

## Références officielles

- [Spring Cloud Gateway — Retry GatewayFilter](https://docs.spring.io/spring-cloud-gateway/reference/spring-cloud-gateway-server-webflux/gatewayfilter-factories/retry-factory.html)
- [Spring Cloud Gateway — CircuitBreaker GatewayFilter](https://docs.spring.io/spring-cloud-gateway/reference/spring-cloud-gateway-server-webflux/gatewayfilter-factories/circuitbreaker-filter-factory.html)
- [Resilience4j — Retry](https://resilience4j.readme.io/docs/retry)
- [Keycloak Admin REST API](https://www.keycloak.org/docs-api/latest/rest-api/index.html)
