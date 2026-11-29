# Triage Labels

The skills speak in terms of five canonical triage roles. This file maps those roles to the actual label strings used in this repo's issue tracker.

| Label in mattpocock/skills | Label in our tracker | Meaning                                  |
| -------------------------- | -------------------- | ---------------------------------------- |
| `needs-triage`             | `needs-triage`       | Maintainer needs to evaluate this issue  |
| `needs-info`               | `needs-info`         | Waiting on reporter for more information |
| `ready-for-agent`          | `ready-for-agent`    | Fully specified, ready for an AFK agent  |
| `ready-for-human`          | `ready-for-human`    | Requires human implementation            |
| `wontfix`                  | `wontfix`            | Will not be actioned                     |

When a skill mentions a role (e.g. "apply the AFK-ready triage label"), use the corresponding label string from this table.

Edit the "Label in our tracker" column to match whatever vocabulary you actually use.

## Priority

Every issue an agent files, such as friction, cleanup, or a failed CI run on `main`, gets one priority label. Agents work the highest priority first, and skip any issue labelled `needs-decision` until Ian answers it and removes the label.

| Label            | Meaning                                                   |
| ---------------- | --------------------------------------------------------- |
| `P0`             | Broken for users or blocking agents now; work it next     |
| `P1`             | Costs real time on most PRs; this week                    |
| `P2`             | Worth fixing; when nothing higher is open                 |
| `P3`             | Nice to have; batch it with nearby work                   |
| `needs-decision` | A product or one-way-door call for Ian; agents wait       |

Two more labels track work agents file: `friction` for a papercut (see the `friction-log` skill) and `cleanup` for a `Cleanup:` issue with a "Ready when" condition. `friction-skipped` marks a PR whose author had no friction to file.
