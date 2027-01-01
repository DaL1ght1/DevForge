# DevForge

**An internal developer platform that turns a few choices into a ready-to-run GitHub repository.**

Pick a stack, choose a database, broker and extras, preview every generated file, and DevForge pushes a private repository with working code, CI and a Dockerfile. It can also generate a multi-service application in one repository, with a shared `compose.yaml`.

![Java](https://img.shields.io/badge/Java_25-Spring_Boot_4.1-6DB33F)
![Go](https://img.shields.io/badge/Go-provisioner-00ADD8)
![Next.js](https://img.shields.io/badge/Next.js_16-React_19-000000)
![Kafka](https://img.shields.io/badge/Apache_Kafka-4.0-231F20)
![Postgres](https://img.shields.io/badge/PostgreSQL-18-336791)
![Keycloak](https://img.shields.io/badge/Keycloak-26-4D4D4D)

![Creating a Spring Boot service with PostgreSQL, Kafka and Flyway: the preview updates as options are picked, live status goes from requested to on GitHub in a few seconds, and the pushed repository opens with its README](docs/media/demo.gif)

## Highlights

- **Composable templates:** 13 stacks, with feature selection (database, messaging, extras) on the Spring Boot templates.
- **Exact preview:** browse every file before creating the repository, rendered by the same code that does the real push.
- **Multi-service applications:** several services in one repository, with shared infrastructure and one database per service.
- **Reliable provisioning:** a transactional outbox, idempotent workers and rate-limit retries, so crashes and duplicate messages do not lose jobs or create duplicate repositories.
- **Built for concurrency:** partitioned Kafka consumers, per-tenant limits, and in-memory Git with no temporary files.
- **Multi-tenant and secure:** workspaces with roles, Keycloak with Google and GitHub login, `httpOnly` cookie sessions, and GitHub App integration.
- **Tested output:** CI builds generated projects and boots a four-service application with Docker Compose.
- **API tokens and a CLI:** workspace-scoped access tokens with permissions, and a `devforge` command for scripts and CI.

## Why DevForge?

Plenty of tools generate projects. DevForge sits between a project generator and a full developer portal: it takes a template from choice to a pushed, working GitHub repository, and keeps that repository connected to its template afterwards.

| | DevForge | [Backstage](https://backstage.io) | [Spring Initializr](https://start.spring.io) | [Cookiecutter](https://github.com/cookiecutter/cookiecutter) | [Copier](https://github.com/copier-org/copier) |
|---|---|---|---|---|---|
| What it is | Self-hosted service with a web UI, API and CLI | Framework for building your own developer portal | Web service and API for Spring Boot projects | Command-line project generator | Command-line project generator |
| Stacks | Any, from templates (13 built in) | Any, from templates | Spring Boot only | Any | Any |
| Creates the GitHub repository | Yes, through a GitHub App, in the workspace's org or account | Yes, with scaffolder actions you configure | No, you download a zip | No, it writes a local folder | No, it writes a local folder |
| Option rules (requires, conflicts) | Declared in the manifest, enforced by UI and API | JSON Schema form per template | Built into the service | Prompts; checks need hook scripts | Questions with `when` conditions and validators |
| Preview before creating | Every file, rendered by the same code that pushes | Dry run in the template editor, for template authors | Yes, browse the generated project | No | No (a `--pretend` run lists the files) |
| Several services in one repository | Yes, with a shared `compose.yaml` and per-service CI | If the template is written that way | No | If the template is written that way | If the template is written that way |
| Updates after creation | Template updates opened as pull requests, with a three-way merge | Not built in | No | No ([cruft](https://github.com/cruft/cruft) adds it) | Yes, `copier update` |
| Teams and templates per team | Workspaces with roles, private templates, review before sharing | Yes, through plugins and permissions you configure | No | No | No |
| Effort to run | One `docker compose up` plus a GitHub App | A TypeScript project you build, host and maintain | None (hosted) or one service | None (local tool) | None (local tool) |

**When to choose something else:** if you need a service catalog, documentation hub and plugin ecosystem, Backstage is the better platform, and its scaffolder can do much of what DevForge does. For a single Spring Boot project, Spring Initializr is quicker. For generating a project on your own machine, Cookiecutter or Copier are lighter; Copier's update support is especially good. DevForge is for teams that want golden-path repositories created for them, consistently and safely, without assembling a portal.

## Architecture

```mermaid
flowchart LR
    subgraph clients [Clients]
        U[Browser]
        CLI[devforge CLI]
    end

    subgraph platform [DevForge]
        FE[Next.js frontend]
        BE[Spring Boot API]
        OB[(Outbox table)]
        GO[Go provisioner]
    end

    subgraph data [State]
        PG[(PostgreSQL)]
        RD[(Redis)]
        K[[Kafka]]
    end

    subgraph external [External]
        KC[Keycloak]
        GH[GitHub]
    end

    U --> FE
    FE -->|REST, httpOnly cookies| BE
    CLI -->|REST, API token| BE
    BE --> PG
    BE -->|same transaction| OB
    OB -->|relay| K
    BE -->|login state, previews| RD
    BE -->|JWT validation| KC
    K -->|provision request| GO
    GO -->|response, live progress| K
    K --> BE
    GO -->|claim job, fetch template| BE
    BE -->|render preview| GO
    GO -->|create repo, push| GH
    GH -->|webhooks| BE
    BE -.->|server-sent events| FE
```

The Spring API owns business rules and data. The Go provisioner does the rendering and all Git work, asynchronously through Kafka. A create request ends at the database commit: the outbox relay hands the job to Kafka, the worker claims it, renders it in memory and pushes it, and progress streams back to the browser over server-sent events. Prometheus, Grafana and Tempo (optional, see [Observability](#observability)) follow each request across both programs.

**The [Architecture Guide](docs/ARCHITECTURE.md) covers the full design:** the request lifecycle, failure handling, the template engine, security, the patterns used and their trade-offs, and known limitations. The **[decision records](docs/adr/README.md)** explain the main choices and the alternatives that were rejected: [splitting the API and the provisioner](docs/adr/0001-split-api-and-provisioner.md), the [transactional outbox](docs/adr/0002-transactional-outbox.md), the [GitHub App per workspace](docs/adr/0003-github-app-per-installation.md), [composable templates](docs/adr/0004-schema-v2-templates.md) and [workspace-owned templates](docs/adr/0005-workspace-owned-templates.md).

## Run it locally

### Prerequisites

- Docker with Docker Compose
- Node.js 22
- A [GitHub App](https://docs.github.com/en/apps/creating-github-apps), which DevForge uses to create repositories

Go and Java are only needed to run tests outside Docker. Those use Go 1.26 and Java 25.

### 1. Create a GitHub App

In GitHub, go to **Settings → Developer settings → GitHub Apps → New GitHub App**, then:

| Setting | Value |
|---|---|
| Callback URL | `http://localhost:8080/api/v1/github/callback` |
| Webhook URL | Your [smee.io](https://smee.io) channel, or disable webhooks for a first run |
| Repository permissions | **Administration:** read and write, **Contents:** read and write, **Pull requests:** read and write (template update pull requests) |

Generate a private key and save it as `backend/github-app.private-key.pem`. The `*.pem` pattern is ignored by Git. To keep a different filename, set `GITHUB_APP_KEY_FILE` in `backend/.env`.

### 2. Configure the backend

```bash
cp backend/.env.example backend/.env
```

On PowerShell, use `Copy-Item backend\.env.example backend\.env`.

Fill in `backend/.env`:

| Variables | What to set |
|---|---|
| `POSTGRES_*` | Any database name, user and password |
| `KEYCLOAK_*` | Admin credentials, client secret and database settings |
| `DEVFORGE_ADMIN_*` | The administrator account you will log in with |
| `GITHUB_APP_*` | Values from your GitHub App |
| `GITHUB_APP_PRIVATE_KEY_PATH` | Leave empty if `compose.yaml` supplies it; only needed outside Docker |
| `GITHUB_WEBHOOK_SECRET` | The webhook secret from your GitHub App |
| `INTERNAL_API_TOKEN` | **Required.** Any long random value, shared by the API and provisioner |
| `GITHUB_TOKEN_ENCRYPTION_KEY` | **Required for GitHub user tokens.** Base64 of 16, 24 or 32 random bytes |

Generate the two secrets with:

```bash
openssl rand -hex 32
openssl rand -base64 32
```

### 3. Start everything

One command builds and starts the whole stack, frontend included:

```bash
cd backend
docker compose up --build -d
```

(`make run` from the repository root does the same.) The frontend image is a multi-stage build of the Next.js standalone output, running as a non-root user. The browser calls the API at `http://localhost:8080/api/v1`; if you serve the API somewhere else, set `PUBLIC_API_URL` in `backend/.env` before building, because Next.js bakes it into the browser bundle.

To work on the frontend with hot reload, start everything except its container and run the dev server:

```bash
make dev
```

or by hand:

```bash
cd backend
docker compose up --build -d --scale frontend=0

cd ../frontend
cp .env.local.example .env.local
npm install
npm run dev
```

### 4. First-time setup

1. Open <http://localhost:3000> and log in with your `DEVFORGE_ADMIN_*` account.
2. Click the **template sync** button in the navbar. Templates are not loaded automatically, and this stores each one in the database.
3. Open your workspace settings and connect GitHub.
4. Create a service, or an application with several services.

| Service | URL |
|---|---|
| Frontend | <http://localhost:3000> |
| API docs (Swagger, `dev` and `test` profiles) | <http://localhost:8080/api/v1/swagger-ui/index.html> |
| Keycloak admin | <http://localhost:8180> |
| Provisioner health | <http://localhost:8081/health> |

To receive GitHub webhooks locally, set `SMEE_URL` in `backend/.env` and run:

```bash
cd backend
docker compose --profile webhooks up -d
```

To stop the stack, run `docker compose down` from `backend/`.

### Troubleshooting

| Symptom | Fix |
|---|---|
| Template not found, or "no stored artifact" | Run template sync as an administrator |
| Provisioner exits on startup | Set `INTERNAL_API_TOKEN` in `backend/.env` |
| "Connect a GitHub account" | Link a GitHub installation in workspace settings |
| Sync says to bump `version` | The template changed: raise `version` in its `template.yaml` |

## Tests

```bash
# API, fast tests
cd backend && ./mvnw -Dtest='!DevForgeApplicationTests' test

# API, everything (needs Docker for Testcontainers)
cd backend && ./mvnw test

# Provisioner
cd backend/provisioner && go test ./... && golangci-lint run --config ../.golangci.yml

# Frontend
cd frontend && npm run lint && npm run typecheck && npm test
```

GitHub Actions runs checks for the stack that changed, builds generated templates across feature combinations, and boots a sample multi-service application.

## Observability

Start Prometheus, Tempo and Grafana next to the stack:

```bash
cd backend
docker compose --profile observability up -d
```

Grafana opens on http://localhost:3001 with the **DevForge overview** dashboard (anonymous read access; the admin password is `GRAFANA_ADMIN_PASSWORD`, `admin` by default). Both ports listen on localhost only.

| Source | Endpoint (inside the compose network) | Highlights |
|---|---|---|
| Spring backend | `backend:8090/actuator/prometheus` (`MANAGEMENT_PORT`) | `devforge_provisioning_duration_seconds` (queue to push, by outcome), `devforge_outbox_pending` and `devforge_outbox_oldest_age_seconds`, `devforge_preview_render_seconds`, `devforge_preview_cache_total`, GitHub calls and rate-limit headroom, Kafka client lag, HTTP latency |
| Go provisioner | `provisioner:9091/metrics` (`METRICS_ADDR`, `off` to disable) | `devforge_worker_job_duration_seconds`, `devforge_worker_jobs_in_flight`, `devforge_worker_consumer_lag`, `devforge_render_duration_seconds`, GitHub calls and rate-limit headroom |

The metrics ports are not published to the host, and the backend serves metrics only on its management port, so they never appear on the public API.

**Traces.** Add `OTEL_EXPORTER_OTLP_ENDPOINT=http://tempo:4318` to `backend/.env` (use `http://localhost:4318` for a backend run outside Docker) and restart the backend and provisioner. About 10% of requests are traced (`TRACING_SAMPLING` for the backend, `OTEL_TRACES_SAMPLER_ARG` for the provisioner; the provisioner follows the backend's decision). One trace follows a service from the HTTP request through the transactional outbox (the `traceparent` is stored with the outbox row and restored when the relay sends), the Kafka request, the worker's render, repository, push and configure steps and its calls back to the API, to the Kafka response handled by the backend. Leave the variable unset and nothing is exported.

## Scaling the worker

Provision requests are keyed by service ID, so every message about one service lands on the same partition and is handled in order. The request topic has `KAFKA_PARTITIONS` partitions (12), and each provisioner replica runs `PROVISION_CONCURRENCY` consumers (4) in one consumer group. Kafka gives each partition to exactly one consumer, and a consumer handles one job at a time, so capacity grows with replicas only until there is one consumer per partition: 3 replicas here.

Scale the compose worker with `docker compose up -d --scale provisioner=3`. On Kubernetes, [`backend/deploy/k8s/provisioner.yaml`](backend/deploy/k8s/provisioner.yaml) has a Deployment and a KEDA `ScaledObject` that adds a replica for every 8 messages of consumer lag, between 1 and 3 replicas, and scales down after 5 quiet minutes. Raise the partition count before the replica cap; the worker adds partitions to an existing topic when `KAFKA_PARTITIONS` grows.

**Load test.** `go run ./cmd/loadtest` (from `backend/provisioner`, with Kafka running) starts an in-memory GitHub mock and the given number of worker replicas in one process, publishes 50 provision requests of the Spring Boot template spread over 10 GitHub installations, and times each one until its response arrives. It exercises the real worker: Kafka, rendering, the GitHub REST client and git pushes over HTTP. Results on a laptop (12 partitions, 4 consumers and 2 jobs per installation per replica):

| GitHub latency | Replicas | Wall time | Throughput | p50 | p95 |
|---|---:|---:|---:|---:|---:|
| 150 ms per call | 1 | 2.95 s | 17.0 jobs/s | 1.77 s | 2.78 s |
| | 2 | 2.02 s | 24.7 jobs/s | 1.17 s | 1.90 s |
| | 3 | 1.88 s | 26.7 jobs/s | 1.18 s | 1.87 s |
| | 4 | 1.85 s | 27.1 jobs/s | 0.84 s | 1.68 s |
| 500 ms per call | 1 | 8.38 s | 6.0 jobs/s | 4.73 s | 7.85 s |
| | 2 | 8.35 s | 6.0 jobs/s | 3.55 s | 7.30 s |
| | 3 | 4.13 s | 12.1 jobs/s | 2.56 s | 3.61 s |
| | 4 | 3.73 s | 13.4 jobs/s | 2.15 s | 3.57 s |

All 400 jobs completed. With slow GitHub calls the work waits on the network, and the numbers follow the partition rule: 2 replicas (8 consumers, some owning two partitions) finish no sooner than 1, because the run ends when the busiest consumer does; 3 replicas give every partition its own consumer and double throughput; a 4th adds little. With fast calls the replicas compete for the same laptop CPU, so the gains are smaller. Flags such as `-jobs`, `-replicas 1,3`, `-latency 800ms` and `-partitions 24` change the setup.

The test found three problems that are fixed: the worker's topic check connected to partition 0, which made Kafka auto-create a missing topic with one partition (the dead-letter topic had one); responses and dead letters were sent without acknowledgement, so a lost write looked like a success and was never retried; and each response waited up to a second in the writer's batch before it was sent.

## Hosting a public demo

Demo mode turns a deployment into a sandbox that strangers can try without connecting their own GitHub account.

1. Create a GitHub organization for demo repositories, and install your GitHub App on it.
2. Add to `backend/.env`:

   ```bash
   DEMO_MODE=true
   DEMO_GITHUB_ORG=your-demo-org
   DEMO_GITHUB_INSTALLATION_ID=12345678   # the App's installation on that organization
   DEMO_DAILY_LIMIT=3                     # optional, repositories per user per 24 hours
   DEMO_RETENTION=24h                     # optional, how long a repository stays live
   ```

3. Restart the backend. It refuses to start if the organization or installation is missing.

What changes:

- **Every repository goes to the demo organization**, whatever the visitor's workspace. The name gets a six-character suffix from the service ID (`orders-1a2b3c`), so visitors who pick the same name do not collide. The generated code keeps the name the visitor typed.
- **A daily cap per user.** Each user can create `DEMO_DAILY_LIMIT` repositories in any rolling 24 hours; the next request gets `429` with a `Retry-After` header. The count lives in its own table, so deleting services or workspaces does not reset it, and it is taken under a per-user Postgres advisory lock, so parallel requests cannot slip past the limit.
- **Repositories are archived after `DEMO_RETENTION`.** A job runs every 10 minutes on one instance at a time (another advisory lock), archives expired repositories through the normal teardown path, and removes their services. Services that failed before getting a repository are simply removed.
- **A banner on every page** names the demo organization and the retention, and shows signed-in visitors how many repositories they have left.
- **Single services only.** Applications cannot be deleted yet, so they could not be cleaned up; the page still lets visitors design one and preview every file.

## Try the generator without the app

Generate a project or a whole application locally, with no GitHub or database:

```bash
cd backend/provisioner

go run ./cmd/template-gen -templates-root ../templates -template spring_Boot_Maven \
  -output /tmp/out -feature database=postgresql -feature extras=flyway

go run ./cmd/template-gen -templates-root ../templates \
  -spec testdata/application.json -output /tmp/app
```

## Command-line tool

Create an access token on your profile page (it works in one workspace, with the permissions you pick), then:

```bash
cd backend/provisioner
go install ./cmd/devforge

devforge login --url http://localhost:8080/api/v1      # paste the token when asked
devforge template list
devforge new orders -t "Spring Boot · Maven" --feature database=postgresql --dry-run
devforge new orders -t "Spring Boot · Maven" --feature database=postgresql --wait
devforge list
devforge validate ../templates/spring_Boot_Maven
devforge template push ./my-template
```

In CI, set `DEVFORGE_URL` and `DEVFORGE_TOKEN` instead of running `login`. Tokens are sent as `Authorization: Bearer dfp_…`, so plain `curl` works too. Pushing a `v*` tag builds release binaries for Linux, macOS and Windows with GoReleaser.

## Project structure

```text
backend/
  src/            Spring Boot API
  provisioner/    Go worker and template engine
  templates/      Template catalog
  keycloak/       Realm configuration
frontend/         Next.js application
docs/             Architecture guide
.github/          CI workflows
```

## Contributing

Git hooks format code on commit and run tests on push:

```bash
go install github.com/evilmartians/lefthook@latest
lefthook install
```

See [CONTRIBUTING.md](CONTRIBUTING.md) for how to add templates and features.
