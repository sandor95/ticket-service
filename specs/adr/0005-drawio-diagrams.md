# 0005. draw.io diagrams: source plus exported SVG

- Status: proposed
- Date: 2026-11-26
- Door: two-way

## Context

T-08 requires flowcharts and other diagrams drawn with draw.io, stored in the repository and used by the documents. Diagrams must be reviewable in diffs, editable by people and by agents, and visible in Markdown without draw.io installed. draw.io desktop is available on the development machine and has a command-line export.

## Decision

1. **Source:** each diagram is a `.drawio` file saved **uncompressed** (plain XML), so diffs are readable and agents can edit it.
2. **Rendering:** next to it, an exported `.svg` with the same base name, produced by the draw.io command-line export. Documents embed the `.svg`.
3. **Both files are committed.** The `.svg` is regenerated whenever the `.drawio` changes; a script in the repository exports all changed diagrams.
4. **Location and naming:** see [../diagrams/README.md](../diagrams/README.md).

## Alternatives

| Option | Pros | Cons |
|---|---|---|
| **`.drawio` + exported `.svg`** (chosen) | readable diffs; agent-editable; renders everywhere | two files; export can be forgotten |
| `.drawio.svg` single file | no drift; draw.io opens it directly | the model is embedded in an attribute, so diffs are unreadable and agents cannot edit it safely |
| Mermaid in Markdown | text-only, no export | contradicts T-08 |

## Consequences

- Forgetting the export leaves a stale image; the Definition of Done checks that every `.svg` is newer than its `.drawio`.
- Viewing needs nothing; editing needs draw.io (desktop, web or IDE plugin).

## Verification

The export script reports diagrams whose `.svg` is missing or older than the `.drawio`.
