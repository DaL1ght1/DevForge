# Architecture decision records

Each record explains one decision that shapes DevForge: what problem forced it, what was chosen, what it costs, and which alternatives were rejected. Records are not rewritten when the code moves on; a later record supersedes an earlier one instead.

| # | Decision | Status | Date |
|---|---|---|---|
| [0001](0001-split-api-and-provisioner.md) | Split the system into a Spring Boot API and a Go provisioner | Accepted | 2026-10-05 |
| [0002](0002-transactional-outbox.md) | Publish provisioning requests through a transactional outbox | Accepted | 2026-10-29 |
| [0003](0003-github-app-per-installation.md) | Use a GitHub App, with one installation per workspace | Accepted | 2026-10-29 |
| [0004](0004-schema-v2-templates.md) | Templates as a base plus composable features (schema v2) | Accepted | 2026-10-30 |
| [0005](0005-workspace-owned-templates.md) | Let workspaces own templates, with drafts and review | Accepted | 2026-12-27 |

New records use the next number and the same sections: Context, Decision, Consequences, Alternatives considered.
