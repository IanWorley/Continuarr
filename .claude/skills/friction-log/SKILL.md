---
name: friction-log
description: File a friction issue for a durable papercut you hit while working on Continuarr, with a priority. Use after every PR you ship, or when a tool, doc, or check cost you time.
---

# Log friction

File one issue per papercut that is still true tomorrow, reproducible, and fixable in this repo. A flaky network, a one-off typo, or your own mistake is not friction.

1. Search first: `gh issue list --label friction --state open --search "<keywords>"`. When one matches, comment with your case instead of filing a new one.
2. File it with the fields from `.github/ISSUE_TEMPLATE/friction.yml`:

   ```sh
   gh issue create --title "Friction: <the papercut>" --label friction --label P2 --body-file <file>
   ```

   The body has What happened, What you expected, How to reproduce, Cost, and Relevant files or commands. Keep secrets, tokens, and server URLs out.
3. Pick the priority from [`docs/agents/triage-labels.md`](../../../docs/agents/triage-labels.md#priority). Add `needs-decision` when fixing it needs a product or one-way-door call from Ian.
4. When a PR had no friction, add the `friction-skipped` label to it: `gh pr edit <number> --add-label friction-skipped`.
