---
title: Tickr — Product Specification
status: proposed
version: 0.1
date: 2026-11-26
---

# Tickr — Product Specification

This document describes **what** Tickr does and **why**. It names no technology; that belongs in the plans. Items marked `[NEEDS CLARIFICATION: Q-nn]` wait for an answer in §9.

## 1. Vision

A collector keeps a complete, trustworthy record of their watches: what they own, what it is, what they paid, what it is worth, how it was serviced, and the documents and photos that prove it. Today this lives in spreadsheets, photo galleries and paper folders, scattered and hard to search. Tickr puts it in one place.

## 2. Users

| Persona | Description | Status |
|---|---|---|
| Collector | Owns the collection; creates and maintains all records. | `proposed` |
| Viewer | Read-only access to a collection shared by its collector (for example a family member or an insurer). | `open` [NEEDS CLARIFICATION: Q-01, Q-08] |

## 3. Domain glossary

| Term | Meaning |
|---|---|
| Watch | One physical timepiece in the collection, identified by Tickr; may be owned, sold or wished for. |
| Brand | Manufacturer (for example the maison or the company). |
| Model | Commercial product line of a brand. |
| Reference | Manufacturer's reference number identifying a specific model variant. |
| Serial number | Number of the individual piece. Sensitive. |
| Caliber | Movement identifier, with its properties (type, power reserve, frequency, jewels). |
| Movement type | Automatic, manual winding, quartz, other. |
| Complication | Function beyond hours, minutes, seconds (date, chronograph, GMT, moon phase…). |
| Full set | The watch with its original box and papers. |
| Acquisition | How, when, from whom and for how much a watch was obtained. |
| Valuation | Estimated market value at a given date, with its source. |
| Service event | Maintenance performed on a watch (full service, regulation, battery change, polish, repair). |
| Attachment | Photo or document (warranty card, invoice, service receipt) linked to a watch or an event. |
| Status | Lifecycle state of a watch: wishlist → ordered → owned → sold / gifted / lost. |

## 4. User stories

Priorities: **P1** = MVP, **P2** = next, **P3** = later. Each story is an independently deliverable slice.

### US-01 Record a watch (P1) — `proposed`

As a collector I want to add a watch with its identity and specification, so that my collection is recorded in one place.

Acceptance scenarios:

1. **Given** no watch exists, **when** I add a watch with brand and model, **then** it appears in my collection with status `owned`.
2. **Given** I add a watch without a brand or model, **when** I save it, **then** it is rejected and I am told which field is missing.
3. **Given** a watch exists, **when** I change its specification, **then** the change is saved and visible immediately.
4. **Given** a watch exists, **when** I delete it and confirm, **then** it no longer appears in the collection. [NEEDS CLARIFICATION: Q-05 hard or soft delete]

### US-02 Browse and find watches (P1) — `proposed`

As a collector I want to list, search, filter and sort my watches, so that I find a piece quickly.

Acceptance scenarios:

1. **Given** watches exist, **when** I open the collection, **then** I see each with a primary photo, brand, model, reference and status.
2. **Given** watches exist, **when** I search for text, **then** only watches whose brand, model, reference, nickname or notes contain it are listed, case-insensitively.
3. **Given** watches exist, **when** I filter by status, brand or movement type, **then** only matching watches are listed.
4. **Given** watches exist, **when** I sort by acquisition date, brand or value, **then** the order follows the chosen key.

### US-03 Record acquisition and sale (P1) — `proposed`

As a collector I want to record what I paid, when, from whom, and later what I sold it for, so that I know my cost and result per watch.

Acceptance scenarios:

1. **Given** a watch, **when** I record an acquisition with date, source, price and currency, **then** it is shown on the watch.
2. **Given** an owned watch, **when** I record its sale with date and price, **then** its status becomes `sold` and the result (sale price minus acquisition price) is shown. [NEEDS CLARIFICATION: Q-04 currency handling]

### US-04 Photos and documents (P1) — `proposed`

As a collector I want to attach photos and documents to a watch, so that I can prove ownership and condition.

Acceptance scenarios:

1. **Given** a watch, **when** I upload a photo, **then** it is stored and shown on the watch; I can mark one photo as primary.
2. **Given** a watch, **when** I upload a document of an accepted type, **then** it is stored and downloadable.
3. **Given** a file above the size limit or of an unaccepted type, **when** I upload it, **then** it is rejected with a reason. [NEEDS CLARIFICATION: Q-03 limits and types]

### US-05 Service history (P2) — `proposed`

As a collector I want to record service events and see when the next service is due, so that I maintain my watches on time.

Acceptance scenarios:

1. **Given** a watch, **when** I add a service event with date, type, provider and cost, **then** it appears in the watch's history, newest first.
2. **Given** a service interval is set for a watch, **when** the next due date is within 30 days or past, **then** the watch is flagged as due.

### US-06 Valuation and collection value (P2) — `proposed`

As a collector I want to record valuations over time and see the total value of my collection, so that I can insure it adequately.

Acceptance scenarios:

1. **Given** a watch, **when** I add a valuation with date, amount and source, **then** the latest valuation is the watch's current value and earlier ones form its history.
2. **Given** owned watches with valuations, **when** I open the overview, **then** I see the total current value and total acquisition cost of owned watches.

### US-07 Insurance export (P2) — `proposed`

As a collector I want to export a list of owned watches with identity, serial number, current value and primary photo, so that I can hand it to an insurer.

1. **Given** owned watches, **when** I export, **then** I receive a document containing every owned watch and the total value. [NEEDS CLARIFICATION: Q-09 format]

### US-08 Wishlist (P3) — `proposed`

As a collector I want to keep watches I want to buy, with a target price, and promote one to `owned` when I buy it.

### US-09 Wear log (P3) — `proposed`

As a collector I want to log which watch I wore on which day and see wear statistics per watch.

### US-10 Accuracy log (P3) — `proposed`

As a collector I want to record accuracy measurements (rate in seconds per day, position) to track a watch's condition over time.

## 5. Functional requirements

| ID | Requirement | Story | Status |
|---|---|---|---|
| FR-001 | A watch MUST have a brand and a model; every other attribute is optional. | US-01 | `proposed` |
| FR-002 | A watch MUST have exactly one status from: wishlist, ordered, owned, sold, gifted, lost. | US-01 | `proposed` |
| FR-003 | Brands MUST be selected from or added to a shared list, so that the same brand is not recorded under different spellings. | US-01 | `proposed` |
| FR-004 | Specification attributes: reference, serial number, nickname, production year, case material, case diameter (mm), thickness (mm), lug width (mm), water resistance (m), crystal, dial colour, movement type, caliber, power reserve (h), frequency (vph), jewels, complications (multiple), bracelet or strap, condition, full set (box, papers), notes, tags. | US-01 | `proposed` |
| FR-005 | Search MUST cover brand, model, reference, nickname, notes and tags. | US-02 | `proposed` |
| FR-006 | Every monetary amount MUST be stored with its currency. | US-03, US-06 | `proposed` |
| FR-007 | Each watch MAY have any number of photos and documents; at most one photo is primary. | US-04 | `proposed` |
| FR-008 | A service event MUST have a date and a type; provider, cost and notes are optional. | US-05 | `proposed` |
| FR-009 | Status transitions MUST follow: wishlist → ordered → owned; owned → sold / gifted / lost; wishlist → owned directly. Other transitions are rejected. | US-01, US-03, US-08 | `proposed` |
| FR-010 | Changes to a watch's acquisition, sale and valuation data MUST be traceable (who, when, old and new value). | US-03, US-06 | `proposed` [NEEDS CLARIFICATION: Q-06] |

## 6. Non-functional requirements

| ID | Requirement | Status |
|---|---|---|
| NFR-01 | **Volume:** up to 1 000 watches and 20 000 attachments per collection; design limit, not a measurement. | `proposed` |
| NFR-02 | **Responsiveness:** the collection list and search answer within 1 s at NFR-01 volume on a typical home server. | `proposed` |
| NFR-03 | **Access control:** [NEEDS CLARIFICATION: Q-01, Q-02] | `open` |
| NFR-04 | **Confidentiality:** serial numbers, prices, values and storage location are sensitive; they never appear in URLs or logs. | `proposed` |
| NFR-05 | **Durability:** a documented backup and restore covers both records and attachments; a restore is tested before the first release. RPO 24 h, RTO 4 h. | `proposed` |
| NFR-06 | **Availability:** single instance, no high-availability requirement; planned downtime is acceptable. | `proposed` |
| NFR-07 | **Usability:** usable on desktop and mobile browsers (responsive). | `proposed` |
| NFR-08 | **Language:** [NEEDS CLARIFICATION: Q-07] | `open` |
| NFR-09 | **Portability:** runs on one host with a container runtime; no cloud-specific service required. | `proposed` |
| NFR-10 | **Data export:** the collector can export all their data in an open, machine-readable format (no lock-in). | `proposed` |

## 7. Success criteria

- SC-01: A collector records a new watch with brand, model, reference, acquisition and one photo in under 2 minutes.
- SC-02: A collector finds any watch by reference or nickname in under 10 seconds.
- SC-03: The insurance export (US-07) is produced in one action and needs no manual editing.

## 8. Out of scope (v1)

- Marketplace, buying or selling through Tickr.
- Automatic price feeds from external market data.
- Native mobile apps.
- Social features (public profiles, comments, following).
- Strap inventory as separate items.
- Multi-currency conversion with exchange rates (see Q-04).

## 9. Open questions

Each question has a recommendation; the product owner decides.

| ID | Question | Recommendation | Why it matters |
|---|---|---|---|
| Q-01 | Single user, or several users each with their own collection? | Single-tenant, but every record belongs to an owner from day one. | Multi-tenancy changes the data model, authorization and every query; adding it later is a one-way door. |
| Q-02 | How does the collector sign in? Local accounts, an external identity provider, or no login on a trusted home network? | Local account with password; external identity provider later if needed. | Value plus location is a theft risk (NFR-04); "no login" is acceptable only if the app is never exposed outside the home network. |
| Q-03 | Attachment types and limits? | Photos: JPEG, PNG, HEIC, WebP up to 20 MB; documents: PDF up to 20 MB; thumbnails generated. | Drives storage design and the backup volume. |
| Q-04 | One currency or several? | Store each amount with its currency; totals per currency; no conversion in v1. | Conversion needs a rate source and a rate date per figure. |
| Q-05 | Delete a watch: hard delete or soft delete (archive)? | Soft delete with an explicit "delete permanently" action. | Accidental deletion of records and attachments is not recoverable otherwise. |
| Q-06 | Is a change history (audit) required? For which data? | Yes for money fields (FR-010); not for descriptive attributes. | Affects the data model. |
| Q-07 | UI language: Hungarian, English, or both? | English UI with i18n prepared; Hungarian as second language. | Retrofitting i18n is costly. |
| Q-08 | Is a read-only Viewer needed in v1? | No; P3. | Depends on Q-01. |
| Q-09 | Insurance export format? | PDF for people, CSV for data (NFR-10). | — |
| Q-10 | Where does Tickr run: only locally, on a home server, or publicly reachable? | Home server, reachable only from the home network or VPN. | Sets the security and TLS requirements. |
| Q-11 | Should a watch record its storage location (safe, box, bank deposit)? | Optional, treated as sensitive. | It is the most theft-relevant field. |

## 10. Proposed slice order

| Slice | Content | Status |
|---|---|---|
| 001-walking-skeleton | One page lists watches from the database through the API; system starts with one command. Proves the whole chain. | `proposed` |
| 002-record-watch | US-01 | `proposed` |
| 003-browse-find | US-02 | `proposed` |
| 004-acquisition-sale | US-03 | `proposed` |
| 005-attachments | US-04 | `proposed` |
| 006+ | US-05 … US-10 in priority order | `proposed` |
