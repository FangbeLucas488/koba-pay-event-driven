# KobaPay event-driven

## RabbitMQ wallet movements

RabbitMQ is included in the root `docker-compose.yaml`. Add `RABBITMQ_USER` and
`RABBITMQ_PASSWORD` to the existing `.env` file before starting the stack. The broker
management UI is available at `http://localhost:15672` (credentials are those two
environment variables).

Transaction creation, transfers and transfer reversals are asynchronous:

1. `transaction-management-service` records the affected transaction leg(s) as `PENDING`
   and publishes a wallet movement command.
2. `user-wallet-service` consumes the command, applies the movement idempotently using the
   transaction reference, then publishes a success or failure result.
3. `transaction-management-service` consumes the result, updates the transaction status and
   continues a transfer, reversal or compensating movement when required.

The write endpoints respond with `202 Accepted` and a `Location` for the transaction resource.
Clients can retrieve that resource to observe `PENDING`, `SUCCESS` or `FAILED` and, on failure,
the `failureReason`. Wallet lookups remain synchronous because transaction management needs
wallet identity and recipient validation before recording a movement.

The current implementation publishes after committing the transaction rows and does not use a
transactional outbox. A process failure in that gap can leave a transaction `PENDING` without a
queued command; use an outbox and reconciliation before relying on this flow for production money
movement.
