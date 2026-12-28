---
name: ship-pr
description: Drive an open Continuarr pull request to merge or to a parked state, one decided step at a time. Use after you open a PR, when asked to ship, land, or merge a PR, or when CI or a review changes on a PR you own.
---

# Ship a PR

`kcd-skills` decides each next step from the PR's state and `.github/ship-pr.json`. You do the step, then ask again. Don't decide merges yourself.

```sh
corepack pnpm dlx kcd-skills@1.7.0 autopilot ship-pr <number> --risk <low|medium|high> --json
```

Use `corepack pnpm dlx`, which needs no global pnpm because corepack ships with Node. `npx` fails on this package's `devEngines`.

## Pick the risk

Use the tiers in [Open a PR in `AGENTS.md`](../../../AGENTS.md#open-a-pr). When a PR fits two tiers, take the higher one. Put the tier in the PR's System recap.

## Loop

1. Run the command above and do the `step` it returns: fix failing checks, answer or resolve review threads, update the branch, or mark the PR ready.
2. Medium risk: before merge, the PR body must cite a verify-continuarr run ID and the commands that drove the change.
3. When it returns a merge step, rerun with `--merge`. It merges only the tiers `autoMergeFor` allows. High risk parks until Ian approves.
   - The adapter reads formal reviews and check names only. When the Codex connector finds nothing, it posts a summary comment and a thumbs-up reaction instead of a formal review, so the command keeps returning `wait-for-review`. Don't wait for it. Check the comment yourself: the author is `chatgpt-codex-connector[bot]`, it names the PR's current head SHA in full, it says the review is complete, and it lists no findings. Reject a comment for an older SHA or an unfinished review. Then rerun with the verified comment through `--input`. It stands in for the connector review only. It never counts as human approval, and every other merge requirement still applies.
4. Resolve a thread you fixed with `corepack pnpm dlx kcd-skills@1.7.0 autopilot ship-pr resolve <threadId>`.
5. Stop at `done` or `parked`. A parked PR says why in `reason`. Tell Ian.

Don't poll. In T3 Code, call `watch_pull_request` and end your turn. T3 wakes you on checks, comments, or conflicts.

## When the connector review is missing

The adapter reads formal reviews and check names. The Codex connector can finish a clean review as a summary comment with a thumbs-up reaction, so `wait-for-review` may never clear. Before you keep waiting, check the comment yourself:

1. The author is `chatgpt-codex-connector[bot]`.
2. It names the PR's current head commit, in full. Compare it with `gh pr view <number> --json headRefOid`. Reject a review of an older commit.
3. It says the review is complete, and it lists no findings.

When all three hold, pass that comment to the command with `--input` and let it check every other requirement. This is the connector's review only. It never counts as Ian's approval for high risk. When any check fails, or the comment looks partial, keep waiting.

## After merge

File friction with the `friction-log` skill, one issue per durable papercut. When there was none, add the `friction-skipped` label to the PR.
