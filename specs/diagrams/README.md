# Diagrams

Conventions for draw.io diagrams (technical baseline T-08, ADR-0005).

## 1. Location

| Scope | Folder |
|---|---|
| Product-wide (system context, overall components, domain overview) | `specs/diagrams/` |
| One slice (its flows, sequences, data model) | `specs/NNN-<slice>/diagrams/` |
| One ADR | the folder of the scope it belongs to, referenced from the ADR |

## 2. Files and naming

- `<kind>-<subject>.drawio`: source, saved uncompressed (draw.io: *File → Properties → Compressed* off).
- `<kind>-<subject>.svg`: export of the source, same base name, embedded in documents.
- Kinds: `context`, `component`, `flow` (flowchart), `sequence`, `er` (data model), `state` (state machine), `deployment`.
- Example: `flow-record-watch.drawio` + `flow-record-watch.svg`.

## 3. Embedding

```markdown
![Record a watch](diagrams/flow-record-watch.svg)
```

The image link points to the `.svg`; the text near it names the `.drawio` source for editing.

## 4. Expected diagrams

| Diagram | When |
|---|---|
| `context-tickr` | product level, before the first plan |
| `component-tickr` | product level, updated by every plan that changes components |
| `deployment-local` | with the Docker Compose topology |
| `er-<slice>` | every slice that changes the schema |
| `flow-<use-case>` or `sequence-<use-case>` | every non-trivial use case |
| `state-watch-status` | with the status lifecycle (FR-009) |

## 5. Drawing rules (so that people and agents read the same thing)

- **Attached connectors:** both ends of every arrow are attached to a shape. A free-floating line has no `source`/`target` in the XML and its meaning is lost.
- **Text in the shape:** write the text as the shape's own label, not as a separate text box placed over or next to it.
- **Standard shapes per kind:** flowchart: terminator for start/end, rectangle for a step, rhombus for a decision; swimlanes or containers for actors or components (membership is read from the container, not from position).
- **Labelled decisions:** every outgoing edge of a decision carries a label (for example `yes` / `no`, or the condition).
- **One page, one question;** page names say what the page shows. Split rather than crowd.
- **Glossary terms:** labels use the domain glossary of `000-product/spec.md`.
- **Colour is never the only carrier of meaning;** add a legend when colour is used.
- **Traceability:** requirement or story IDs (for example `FR-009`, `US-01`) MAY be added to a shape with *Edit Data* as a property named `ref`.
- **No embedded screenshots** for content that has to be interpreted; an image is seen, not understood structurally.
- No secrets, hostnames or personal data.

## 6. Interpretation workflow for diagrams drawn by the product owner

1. The product owner saves the `.drawio` into the right `diagrams/` folder, uncompressed if possible (compressed files are decompressed before reading).
2. The agent reads the XML for semantics: shapes (`mxCell` vertices) with label, style-derived kind and container (`parent`); edges with direction (`source` → `target`) and label; custom properties from *Edit Data*.
3. The agent exports a PNG with the draw.io command line and inspects it for layout, grouping, colour and reading direction.
4. The agent writes back a textual interpretation: steps, decisions and branches, actors, open ambiguities (unattached edges, unlabelled decisions, overlapping text).
5. The product owner confirms or corrects it. **Only a confirmed interpretation is used** in a spec, plan or ADR.
6. The agent generates the `.svg` export (§2) and references it from the document that uses it.
