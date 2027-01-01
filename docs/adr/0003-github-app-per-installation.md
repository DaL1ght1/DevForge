# 0003. Use a GitHub App, with one installation per workspace

- **Status:** Accepted
- **Date:** 2026-10-29 (GitHub App first adopted 2026-10-07)

## Context

The first version pushed repositories with a single personal access token, configured on the server. That had three problems:

- **One account owned everything.** Every generated repository landed in the same place, whoever asked for it.
- **The token was long-lived and broad.** A leak would expose every repository the account could reach, until someone noticed and revoked it.
- **One rate limit for everyone.** All users shared the quota of a single account.

DevForge also needed teams: an organization workspace should get repositories in its own GitHub organization, and a personal workspace in its owner's account.

## Decision

Authenticate as a **GitHub App**, and link each workspace to its own **installation** of that App.

- A workspace admin installs the App on their organization or account through GitHub's own flow. The callback checks that the installation ID appears in the user's `/user/installations`, and that its type matches the workspace: an organization installation for an organization workspace, the user's own installation for a personal one.
- The destination of every repository comes from the verified installation stored on the server, never from the client request.
- The worker mints a short-lived installation token per installation through a cached client factory. No token ever travels in a Kafka message; the message carries only the installation ID.
- The worker limits how many jobs run at once per installation (`PROVISION_PER_INSTALLATION`), so one busy organization cannot starve the others.
- Webhooks from GitHub are verified with `X-Hub-Signature-256` and de-duplicated by delivery ID. Uninstalling the App or revoking it disconnects the workspace.

One exception: an installation token cannot create a repository in a **personal** account. For personal workspaces, the worker asks the API for the owner's user access token through an authenticated internal endpoint. The API stores those tokens encrypted with AES-GCM and refreshes them when needed.

## Consequences

- Each workspace gets repositories in the right place, with GitHub-side permissions its admins control and can revoke at any time.
- Installation tokens expire after an hour and are scoped to one installation, so a leaked token is far less dangerous than a leaked personal token.
- Rate limits apply per installation instead of to one shared account.
- The App's private key is the one critical secret, and it is held only by the provisioner.
- Setup is heavier: running DevForge means creating a GitHub App first. The README walks through it.
- The personal-account path needs the extra user-token exchange, which is one more credential to store and refresh.

## Alternatives considered

- **Keep a server-wide personal access token.** This is the simplest option, and it fails on every problem above.
- **OAuth apps with user tokens only.** Every repository would be created as the user, with the user's full scope, and tokens would need to be stored for everyone. Organizations also cannot manage access centrally the way they can with App installations.
- **Each user pastes a personal token.** This is worse for security, since users would hand over long-lived broad tokens, and worse for usability.
