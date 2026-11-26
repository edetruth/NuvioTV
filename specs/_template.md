---
type: template
title: Template for a feature spec (copy, then change type to feature-spec)
---

<!-- Copy to specs/<area>/<name>.md. Frontmatter below; delete this comment. Keep under ~150 lines.
---
type: feature-spec
title: <Name>
description: "<one sentence>"   # always double-quoted: an unquoted colon breaks the YAML
status: draft            # stable | draft | deprecated (OKF; absent = stable)
verified: { by: claude/<model>, at: "<YYYY-MM-DDTHH:MM:SSZ>" }   # human:<id> once a person confirmed
verified_against: <git sha of the code checked>
owners: none
sources:
  - resource: repo:app/src/main/java/...   # code paths; one per file the spec depends on
  - resource: issue:#123                   # evidence: an issue holding a decision or result
  - resource: notes:docs/design/<file>.md  # private notes: file NAME only, never contents, URLs, addon names or hosts
---
-->

# Purpose
Two lines: the user problem and what the feature does.

# Where it appears
Screens and entry points (how a user gets here).

# What it shows
Every state: normal, empty, loading, error, waiting. Sizes in Compose dp / sp only; design-board px are half of dp (board px / 2 = dp), so never copy them.

# System states
What the surface does under: empty, loading, error, Scores Off, ESPN down, profile switch, process death (in-memory request gone).

# Focus entry and return
Where focus lands on entry, and where it returns to after a dialog, menu or Back.

# Actions
| Key (basic D-pad) | State | Does |
|---|---|---|
| OK | ... | ... |
| Back | ... | ... |
| Up / Down / Left / Right | ... | ... |
| Hold OK | ... | ... |

# Rules
Status, spoiler, scores modes, timing. Reference the rule docs; do not restate them (one authoritative spec per rule).

# Hard invariants
The rules that must not regress (spoiler safety, make-before-break stream switches, key ownership between overlays).

# Decisions
One line per decision: what was decided, date, issue number(s). Builders read this before changing the feature and never
reverse a line without a new user decision; whoever records a decision updates this section and `sources` in the same change.
* Close finish only for profiles that chose sports; none under Hide (2026-11-25, #564 #566)

# Related specs
* [Name](/area/name.md)

# Known gaps
Mark "unverified" only what needs a TV or runtime check; anything in a file listed under `sources` is read, not left unverified. A spec with code-checkable gaps stays `status: draft`. Link issues.
