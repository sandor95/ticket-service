---
title: draw.io diagrams — storage, drawing rules, agent interpretation
date: 2026-11-26
status: decided
source: Tickr ADR-0005 (proposed format) and specs/diagrams/README.md (decided workflow)
---

# draw.io diagrams — storage, drawing rules, agent interpretation

## 1. Storage

- Source `<kind>-<subject>.drawio`, saved **uncompressed** (File → Properties → Compressed off) for readable diffs and agent editing.
- Export `<kind>-<subject>.svg` next to it via the draw.io command line; documents embed the `.svg`. Both committed; the `.svg` must not be older than the `.drawio`.
- Kinds: `context`, `component`, `flow`, `sequence`, `er`, `state`, `deployment`.
- Product-wide diagrams in `specs/diagrams/`, slice diagrams in `specs/NNN-<slice>/diagrams/`.
- Rejected alternative: single-file `.drawio.svg` (no drift, but the model sits in an attribute: unreadable diffs, unsafe for agents).

## 2. How an agent reads a draw.io file

- The file is XML; every element is an `mxCell`.
  - vertex → shape: `value` = label, `style` → kind (rhombus = decision, terminator, swimlane, …), `parent` → container membership;
  - edge → connector: `source` → `target` = direction, `value` = edge label;
  - `<object>` / `<UserObject>` attributes → custom properties from *Edit Data*.
- Compressed diagrams are base64 + raw deflate (+ URL encoding) and can be decoded before reading.
- A PNG export (draw.io CLI) shows layout, grouping, colour and reading direction; the agent inspects the image too.

## 3. Drawing rules for interpretable diagrams

- Attach both ends of every connector (otherwise only coordinates exist, no `source`/`target`).
- Text as the shape's own label, not an overlaid text box.
- Standard shapes; swimlanes/containers for actors or components.
- Label every decision branch.
- One page, one question; meaningful page names.
- Glossary terms in labels; colour never the only meaning carrier (legend).
- Requirement IDs as an *Edit Data* property `ref`.
- No embedded screenshots for content that must be interpreted.

## 4. Workflow for diagrams drawn by a person

1. Save the `.drawio` into the right folder.
2. Agent reads XML + PNG.
3. Agent writes a textual interpretation: steps, decisions, actors, ambiguities (unattached edges, unlabelled decisions, overlapping text).
4. Person confirms or corrects; **only a confirmed interpretation is used**.
5. Agent generates the `.svg` and references it.

## 5. Tooling note

draw.io desktop on Windows: `C:\Program Files\draw.io\draw.io.exe`; export with `-x -f svg|png -o <out> <in>` (verify flags with `--help` on first use).
