# License Options (Owner Decision Required)

> **Status: Unresolved placeholder.** MelonCore currently has **no final public license**. Per project decision DEC-007, development builds are held under an **All-Rights-Reserved source-available placeholder** until the owner selects and approves a license. **Do not publish or redistribute a public release until a final license file is added and approved by MelonDev.shop.**

This document summarizes common **source-available** licensing models for evaluation. It is **not legal advice** and intentionally contains no fabricated license text. For any chosen option, use the official license text published by its maintainer and confirm terms with a qualified legal professional.

## Key fact: none of these are OSI-approved open source

**Every option listed below is source-available, not OSI-approved open source.** FSL, BSL, PolyForm Noncommercial, Elastic License 2.0, and Custom/All-Rights-Reserved licenses all restrict rights (for example commercial use, competing use, or redistribution) in ways that do not meet the Open Source Definition. The only OSI-approved path would be adopting a standard OSI license such as MIT, Apache 2.0, or GPL, which is **not** among the source-available options requested here.

## Comparison summary

| Option | Source available | Commercial use | Key restriction | Converts to open source? | OSI-approved open source? |
|---|---|---|---|---|---|
| **FSL 1.1** (Functional Source License 1.1) | Yes | Usually permitted except competing use, subject to license text | Permitted Purpose grant excludes competing products/services; choose MIT or Apache 2.0 future license variant (`FSL-1.1-MIT` or `FSL-1.1-APACHE`) | Yes, each release converts after two years | No |
| **BSL 1.1** (Business Source License 1.1) | Yes | Depends on the per-version Additional Use Grant; production use may be restricted | Each version sets an Additional Use Grant, Change Date (up to four years), and Change License | Yes, on the Change Date to the designated Change License | No |
| **PolyForm Noncommercial 1.0.0** | Yes | No, commercial use requires a separate license | Noncommercial use only as defined in the license; commercial use needs separate permission | No | No |
| **Elastic License 2.0 (ELv2)** | Yes | Yes, subject to limitations | Prohibits providing the software as a managed service, circumventing license-key/feature restrictions, and removing notices | No | No |
| **Custom Source-Available / All Rights Reserved** | Only what the owner explicitly grants | Only with separate written permission | All rights reserved by default; public source access grants no license rights | No | No |

---

## 1. FSL 1.1 (Functional Source License 1.1)

**Model:** Source-available license that grants broad rights to use, copy, modify, and distribute the software for permitted purposes, while prohibiting use in a competing product or service. Each release automatically becomes open source under the chosen Future License (MIT or Apache 2.0) after two years.

**Common variants:** `FSL-1.1-MIT` or `FSL-1.1-APACHE`.

**Considerations for MelonCore:**
- Allows community use and modification while preventing a third party from reselling MelonCore or a derivative as a competing SMP core plugin.
- Time-delayed conversion to MIT/Apache 2.0 gives eventual open-source status.
- "Competing use" is a factual/legal determination; define expectations clearly in project policy.

**Official text source:** the Functional Source License project site (`fsl.software`). Do not paraphrase as license text.

**OSI-approved:** No.

---

## 2. BSL 1.1 (Business Source License 1.1)

**Model:** Source-available license from MariaDB. Each version designates an **Additional Use Grant**, a **Change Date** (no later than four years after release), and a **Change License** (typically Apache 2.0 or GPL). Before the Change Date, production use is limited by the Additional Use Grant; after it, the Change License applies.

**Required parameters to decide if chosen:**
- Additional Use Grant (what production/commercial use is permitted)
- Change Date
- Change License
- Licensed Work name and version

**Considerations for MelonCore:**
- Flexible: can allow free community server use while restricting paid hosting/resale, or allow broader use.
- Requires careful drafting of the Additional Use Grant; an empty grant can be very restrictive.
- Each release version carries its own terms.

**Official text source:** MariaDB's BSL 1.1 template (`mariadb.com/bsl11`). Use the official template with an explicit Additional Use Grant, Change Date, and Change License.

**OSI-approved:** No.

---

## 3. PolyForm Noncommercial 1.0.0

**Model:** Source-available license permitting use for noncommercial purposes. Commercial use requires a separate license from the licensor.

**Considerations for MelonCore:**
- Simple, well-known noncommercial boundary.
- Many server owners monetize servers (donations, ranks, paid hosting), which can make "noncommercial" ambiguous and limit adoption.
- No automatic conversion to an open source license.

**Official text source:** PolyForm Project (`polyformproject.org/licenses/noncommercial/1.0.0/`). Use the official SPDX text.

**OSI-approved:** No.

---

## 4. Elastic License 2.0 (ELv2)

**Model:** Source-available license allowing use, reproduction, distribution, and modification, subject to three main limitations: no providing the software as a managed service, no circumventing license keys/feature restrictions, and no removing copyright/license notices.

**Considerations for MelonCore:**
- Permissive for community and commercial server operators.
- Specifically blocks offering MelonCore as a hosted/managed service, which fits a plugin/ hosting business.
- No automatic open-source conversion.

**Official text source:** Elastic's official ELv2 text (`elastic.co/licensing/elastic-license`). Use the official SPDX identifier `Elastic-2.0`.

**OSI-approved:** No.

---

## 5. Custom Source-Available / All Rights Reserved

**Model:** Owner retains all rights. Public visibility of source code (for example on GitHub) does not grant rights to use, modify, or redistribute beyond what the owner explicitly permits in writing. This is the current placeholder position (DEC-007).

**Considerations for MelonCore:**
- Maximum control; requires the owner to publish clear permission terms (for example, a simple "source available for viewing; no redistribution or commercial use without permission" notice) to avoid confusion.
- Contributors and users need explicit terms before any public release or contribution acceptance.
- Unlikely to build community trust or contributions compared with a recognized source-available license.

**OSI-approved:** No.

---

## Decision checklist for the owner

Before public publication, the owner should:

1. **Select one model** (or approve a custom license).
2. **Confirm parameters** where required: BSL Additional Use Grant/Change Date/Change License, FSL Future License variant (MIT or Apache 2.0), or custom permissions.
3. **Obtain legal review** for the final wording and business impact.
4. **Add the official license text** as `LICENSE` (plus notices/SPDX metadata as applicable) in the repository root.
5. **Update** `README.md`, `pom.xml` metadata, `plugin.yml`, and source headers to reference the chosen license consistently.
6. **Communicate the decision** to contributors (see [CONTRIBUTING.md](../CONTRIBUTING.md)) and document any separate commercial licensing contact channel if offered.

Until steps 1–5 are complete, do not describe MelonCore as "open source," and do not add any license text to the repository without owner approval.

*This document summarizes publicly known licensing models for decision-making only and is not legal advice.*
