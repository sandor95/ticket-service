---
title: Watch collecting — domain notes
date: 2026-11-26
status: proposed
source: domain modelling for the Tickr product spec; general watch-collecting terminology
---

# Watch collecting — domain notes

## 1. Glossary

| Term | Meaning |
|---|---|
| Watch | one physical timepiece in a collection; owned, sold or wished for |
| Brand | manufacturer |
| Model | commercial product line of a brand |
| Reference | manufacturer's number identifying a model variant |
| Serial number | number of the individual piece; sensitive |
| Caliber | movement identifier with properties (type, power reserve, frequency, jewels) |
| Movement type | automatic, manual winding, quartz, other |
| Complication | function beyond hours/minutes/seconds: date, chronograph, GMT, moon phase, … |
| Full set | watch with original box and papers |
| Acquisition | how, when, from whom, for how much a watch was obtained |
| Valuation | estimated market value at a date, with its source |
| Service event | maintenance: full service, regulation, battery change, polish, repair |
| Attachment | photo or document (warranty card, invoice, service receipt) |
| Status | wishlist → ordered → owned → sold / gifted / lost |

## 2. Typical watch attributes

Reference, serial number, nickname, production year, case material, case diameter (mm), thickness (mm), lug width (mm), water resistance (m), crystal, dial colour, bezel, movement type, caliber, power reserve (h), frequency (vph), jewels, complications, bracelet or strap, condition, full set (box, papers), notes, tags.

## 3. Collector use cases

Record and browse the collection; acquisition and sale with result; photos and documents; service history with due dates; valuation history and total value; insurance export; wishlist; wear log ("wrist time"); accuracy log (rate in s/day, position).

## 4. Risk notes

- Value plus storage location is a theft risk: treat serial number, prices, values and location as sensitive (never in URLs or logs).
- Monetary amounts always carry a currency; conversion needs a rate source and date.
- Soft delete protects against accidental loss of records and attachments.

Worked example: [specs/000-product/spec.md](../../specs/000-product/spec.md).
