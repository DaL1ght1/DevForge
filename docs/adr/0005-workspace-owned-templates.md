# 0005. Let workspaces own templates, with drafts and review

- **Status:** Accepted
- **Date:** 2026-12-27

## Context

Templates used to live only in the repository's `templates/` folder. An administrator synced them into the database, and every user saw the same catalog.

That limits DevForge to the stacks its maintainers ship. A real platform team wants its own golden paths: their logging setup, their CI, their base images. It should be able to add and change those without a pull request to DevForge, and without showing them to every other workspace. At the same time, a template is code that gets rendered on the server and pushed into other people's repositories, so it cannot be trusted blindly.

## Decision

Templates can belong to a **workspace**, as well as being built in.

- **Ownership.** `app_template.workspace_id` is null for built-in templates and set for workspace templates. A database constraint keeps the two consistent with the source: `BUILTIN` has no workspace, while `UPLOAD` and `GITHUB` templates always have one. Names and keys are unique per workspace.
- **Sources.** An admin can upload a zip, or import a folder from a GitHub repository at a given ref. Imports run as background jobs through the workspace's GitHub App installation, with progress shown in the UI.
- **Versions have a lifecycle:** `DRAFT`, then `PUBLISHED`, later `DEPRECATED`. A draft can be previewed file by file, with any selection, before it is published. Published versions are immutable, like built-in ones, and stored by digest.
- **Visibility:** `PRIVATE` (the owning workspace only), `REVIEW` (submitted to be shared), or `PUBLIC` (visible to every workspace, after a platform administrator approves it).
- **Validation is the same everywhere.** Every upload or import goes through the provisioner's validator, the same code that runs in CI and in the pre-commit hook. It checks manifest rules and layout, statically checks template references, enforces size limits (2,000 files and 20 MB by default), renders every declared profile, and rejects symlinks and paths that escape the template.
- Catalog queries return built-in templates, the public ones, and those of workspaces the caller belongs to, so one workspace cannot see another's private templates. An API token sees only the workspace it was created for.

## Consequences

- Teams can add their own stacks in minutes, through the UI, the API or the `devforge template push` command, without touching DevForge's code.
- The review step is a gate only for sharing. Private templates are the owning workspace's responsibility, and they run under the same sandbox as built-in ones: no file, environment or command access while rendering.
- Templates now come from people who are not maintainers, so the validator and the renderer's restrictions are a security boundary and are tested as one.
- Because versions are immutable, a service always records the exact version it came from. That is what makes template updates possible: DevForge can compute a three-way merge between the old version, the new version and the repository, and open it as a pull request.
- The catalog queries are more complex: each list merges built-in templates, the workspace's own, and public ones.

## Alternatives considered

- **Keep templates in the DevForge repository only.** This is the simplest and safest option, but every team would need a pull request and a DevForge release to add a stack.
- **Point DevForge at any Git repository at render time.** There would be nothing to store, but what gets rendered could change under a service without a new version, and every render would depend on that repository being reachable.
- **Publish immediately, without review.** This is faster for sharing, but one workspace could then put content in front of every other workspace with no check.
