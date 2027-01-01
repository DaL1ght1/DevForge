# 0004. Templates as a base plus composable features (schema v2)

- **Status:** Accepted
- **Date:** 2026-10-30 (all 13 templates migrated on 2026-12-21)

## Context

The original template format was a folder of files with `{{SERVICE_NAME}}`-style placeholders. Each template was one fixed project. That worked for "a Spring Boot service", but not for "a Spring Boot service with PostgreSQL, Kafka and Flyway":

- Every combination of options would need its own copy of the project. With a few databases, brokers and extras, the copies multiply quickly, and a fix has to be repeated in each one.
- A build file such as `pom.xml` has to change for every option. Keeping those changes in sync by hand across copies is where mistakes happen.
- The frontend had no way to know which options a template offers, or which ones conflict.

## Decision

A template is a **base skeleton plus optional features**, described by a manifest, `template.yaml`, with `schemaVersion: 2`.

- `base/` is always rendered. `features/<optionId>/` is overlaid only when that option is selected.
- The manifest declares variables (with types and rules), feature groups (`choice` or `multi`), and for each option its dependencies, `requires` and `conflicts`. A database is simply a `choice` group.
- **Dependencies are data.** Options list the packages they need, and the build-file template writes them in. There is one `pom.xml.tmpl`, not one per combination.
- Only `.tmpl` files are rendered, with Go's `text/template` and `[[ ]]` delimiters, because the default `{{ }}` collides with GitHub Actions' `${{ }}`. All other files are copied byte for byte.
- Rendering is strict: a missing variable is an error, and templates have no access to files, the environment or commands. A rendered file that comes out empty is not written, so a base file can exist only for some combinations.
- The manifest drives everything else. The API validates selections against it (authoritative), the frontend builds its form from it and mirrors the rules for instant feedback, and the generator rechecks what it needs to render safely.
- Each synced version is stored as a deterministic zip addressed by its SHA-256 digest. The worker verifies the digest before rendering, so what is rendered is exactly the version the API recorded.

The old format kept working during the migration, so templates moved over one at a time.

## Consequences

- New stacks and options need no code change: they are manifest entries and files. The frontend form appears on its own.
- One renderer serves three uses: the file-by-file preview, real provisioning, and CI. What users preview is exactly what gets pushed.
- The combinations can still break in ways a single project cannot. CI therefore renders and builds every template against each of its declared `ci` profiles, and the validator statically checks every `.Vars` and `has` reference in every branch of every `.tmpl` file.
- The manifest format is now an API that must be validated strictly, on sync, on upload and in CI, because templates can come from users (see [0005](0005-workspace-owned-templates.md)).
- Template authors have to learn the manifest format and the `[[ ]]` syntax. `CONTRIBUTING.md` documents both.

## Alternatives considered

- **Cookiecutter or Copier as the engine.** Both are mature, but they are Python tools meant to run on a developer's machine, with Jinja templates that can run arbitrary filters. DevForge renders on a server from untrusted templates, in memory, inside a Go worker, and needs the option rules to be machine-readable for the UI.
- **A full Yeoman-style generator with code per template.** This is more flexible, but every template would be a program to review and sandbox.
- **One template per combination.** This is simple to render, but the number of copies grows multiplicatively with the options, and fixes must be repeated.
