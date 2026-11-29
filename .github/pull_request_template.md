## Intent

<!-- What the PR does, in one or two sentences. Link the issue it closes. -->

Door: <!-- two-way | one-way. One-way: a changeset, a public API or openapi.json change, auth or security, secret handling, or a release. -->

Cleanup: <!-- none | needed (#issue) | done -->

## Why

<!-- The problem and the approach, in 1 to 3 sentences. -->

## Testing

<!-- The tests you added or changed, and why any existing expectation changed. Then the verify-continuarr proof for a user-facing change: the run ID and the commands, such as `control.sh drive sign-in` or `control.sh request GET /api/v1/auth --contains ...`. Attach before/after images for UI, and a `drive --record` video for motion. Add a planted failure for any new check. Say what you could not verify. -->

### Verification

<!-- Replace the placeholder below with everything `python3 scripts/ci_local.py` prints after "--- Paste everything below into the PR body ---". Don't edit it. An agent's run ends with the attribution line, filled in. A person's run ends with "Run by: manual". -->

| Suite | Tests passed | Result |
|-------|--------------|--------|

Run by: <agent in harness, or manual>

This was written by an AI agent on behalf of <your GitHub user>. Model: <model> · Harness: <harness> · Effort: <effort>

## System recap

Risk: <!-- low | medium | high, from the tiers in AGENTS.md -->
Touches: <!-- the primitive from docs/internals/primitives.md, and composes | extends | adds -->

## Known gaps
