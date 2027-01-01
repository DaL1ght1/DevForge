# 0002. Publish provisioning requests through a transactional outbox

- **Status:** Accepted
- **Date:** 2026-10-29

## Context

Creating a service writes rows to Postgres (the service, its provisioning job) and sends a request to Kafka so the Go provisioner can build the repository. These are two systems, and there is no transaction that covers both.

The first version sent the Kafka message from an after-commit listener. That closed one gap, since a message was never sent for a transaction that rolled back, but it left the other: if the API process died between the commit and the send, or Kafka was unavailable at that moment, the service stayed in `CREATING` forever. Nothing would ever retry it, and the user had no way to tell a slow job from a lost one.

The request also must not wait for Kafka. A create call should return in milliseconds whether the broker is healthy or not.

## Decision

Write the Kafka message into an `outbox_event` table in the same transaction as the service and the job, and send it from a relay afterwards.

- `ProvisioningOutbox` inserts the row before commit, so the row exists exactly when the service does.
- After commit, the relay is woken immediately, so the normal path has no polling delay. It also runs on a schedule, which picks up anything a crash left behind.
- The relay claims rows with `SELECT ... FOR UPDATE SKIP LOCKED`, so several API instances can run it without sending the same row twice at the same time.
- On a successful send, the job moves from `PENDING` to `GENERATING` and the row is marked sent.
- The row also stores the request's W3C `traceparent`, so the trace that started with the HTTP request continues through the relay and into the worker, even though the send happens later on another thread.

## Consequences

- A committed service always produces a message, eventually. A crash at any point either leaves the row unsent, in which case it is sent later, or sent, in which case the job was already moved forward.
- Delivery is **at least once**: the relay can crash after the send but before marking the row. Every consumer must therefore be idempotent. The worker claims each job through `POST /internal/provisioning/jobs/{id}/claim` before calling GitHub. The claim refuses jobs that are already finished, and returns the repository an earlier attempt recorded, so a redelivered message reuses that repository instead of creating a second one.
- The outbox is one more thing to monitor. The Grafana dashboard tracks its backlog and the age of its oldest unsent row, which is the first number to look at when jobs seem stuck.
- Sent rows are kept for `OUTBOX_RETENTION` (7 days by default) as a record of what was sent, then `OutboxCleanup` deletes them every hour, in batches, under an advisory lock so only one instance purges at a time. Unsent rows are never deleted.
- Messages can leave in a different order than they were written when several relay instances run. This does not matter here: each message is keyed by service ID, so all messages about one service land on one partition, and the claim step rejects any that arrive after the job finished.

## Alternatives considered

- **Send to Kafka inside the transaction.** The send could succeed and the commit then fail, producing a job for a service that does not exist. It also makes every create call depend on broker latency.
- **Kafka transactions.** These make Kafka writes atomic with each other, not with a Postgres commit, so they do not solve this problem.
- **Change data capture (Debezium) on the outbox table.** It avoids the relay code, but adds a Kafka Connect cluster to run and operate. That is too much for a project this size; the outbox writer and relay together are about 125 lines of Java, covered by integration tests against real Postgres and Kafka.
- **Call the provisioner over HTTP.** This is simpler, but it couples the API's availability to the worker's and loses buffering: a burst of creations would have to be absorbed by the API instead of waiting in a topic.
