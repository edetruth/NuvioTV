---
type: template
title: Template for a feature spec (copy, then change type to feature-spec)
---

<!-- Copy to specs/<area>/<name>.md. Frontmatter below; delete this comment. Keep under ~150 lines.
---
type: feature-spec
title: <Name>
description: "<one sentence>"
status: draft            # stable | draft | deprecated (OKF; absent = stable)
verified: { by: claude/<model>, at: "<YYYY-MM-DDTHH:MM:SSZ>" }   # human:<id> once a person confirmed
verified_against: <git sha of the code checked>
owners: none
sources:
  - resource: repo:app/src/main/java/...   # code paths; one per file the spec depends on
---
-->

# Purpose
Two lines: the user problem and what the feature does.

# Where it appears
Screens and entry points (how a user gets here).

# What it shows
Every state: normal, empty, loading, error, waiting.

# Actions
| Key (basic D-pad) | State | Does |
|---|---|---|
| OK | ... | ... |
| Back | ... | ... |
| Up / Down / Left / Right | ... | ... |
| Hold OK | ... | ... |

# Rules
Status, spoiler, scores modes, timing. Reference the rule docs; do not restate them.

# Related specs
* [Name](/area/name.md)

# Known gaps
Mark anything not checked in code as "unverified". Link issues.
