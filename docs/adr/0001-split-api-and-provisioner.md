# 0001. Split the system into a Spring Boot API and a Go provisioner

- **Status:** Accepted
- **Date:** 2026-10-05

## Context

DevForge does two very different kinds of work.

- **Business logic:** users, workspaces and roles, template catalogs and validation, audit, tokens. This is transactional, changes often, and needs a mature security and persistence stack.
- **Provisioning:** rendering a template, creating a repository, building a Git commit and pushing it. This is I/O-bound, spends most of its time waiting on GitHub, and needs to run many jobs at once. It also holds the most sensitive credential in the system: the GitHub App private key.

Putting both in one process would make the API's latency depend on GitHub's, spread the GitHub key to every API instance, and force both workloads to scale together.

## Decision

Build two programs that talk through Kafka and a small internal HTTP API.

- **Spring Boot API (Java 25):** the source of truth. It owns the database, validates every request, and decides what should be provisioned.
- **Go provisioner:** a stateless worker. It consumes provision requests, claims each job from the API, renders in memory, and does all Git and GitHub work. It never touches the database.

The message contract lives as Java records in `ProvisionerClient.java` and as Go structs in `internal/model`, with contract tests on both sides. A `contractVersion` field lets a newer worker accept older messages during a rolling upgrade.

## Consequences

- The API stays fast: a create request ends at the database commit. GitHub latency only affects the worker.
- Each side scales on its own. Workers scale with the request backlog (see the load test and KEDA rule in the README); API instances scale with user traffic.
- Only the provisioner holds the GitHub App key. The API stores user tokens encrypted and hands one to the worker only through an authenticated internal endpoint, for the one case that needs it (see [0003](0003-github-app-per-installation.md)).
- Go suits the worker: goroutines make the consumer pool and per-tenant limits cheap, go-git builds commits fully in memory with no temporary directories, and the binary and container are small.
- The cost is a contract across two languages. It must change in both places at once, which the contract tests enforce. Local development also needs Kafka running.
- Operational visibility needs to cross the boundary. Metrics and traces cover both programs, and a trace follows one request from the HTTP call through Kafka into the worker and back.

## Alternatives considered

- **One Spring Boot application.** This is simpler to run, but GitHub calls would share the API's thread pool and failure modes, and the App key would live in every API instance.
- **Java for both programs.** This would remove the cross-language contract. It was rejected because the worker benefits from Go's concurrency model and from go-git's in-memory commits, and because a separate codebase keeps the boundary honest: the worker cannot reach into the database even by accident.
- **Serverless functions for provisioning.** Pushes can take tens of seconds and need a warm artifact cache and per-installation concurrency limits, which fit a long-running worker better than short-lived functions.
