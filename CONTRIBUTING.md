# Contributing

FareBridge is written mostly by an AI coding agent and reviewed by a person. This is how a change
gets from idea to `main` (FND-04). The reasons are in [D7](docs/decisions.md) and
[D12](docs/decisions.md).

1. **Issue.** Every change starts from a GitHub issue that names the requirement IDs and their
   acceptance criteria from [the backlog](docs/backlog.md).
2. **Branch.** Work on `<issue#>_<short_name>`. Nobody pushes to `main`: the `protect main` ruleset
   rejects direct pushes, force pushes and deletion.
3. **Commits.** Imperative subject with the requirement IDs, ending in `- closes #N` or `- part of #N`.
4. **Tests.** Each acceptance criterion gets an automated test that names its requirement ID. Run them
   before pushing; the commands are in the [README](README.md#tests). The exception is NFR-07's screen
   reader check: a person does it, and the pull request records the result.
5. **Pull request.** Fill in [the template](.github/pull_request_template.md). A pull request written
   by an AI agent also carries the `ai-generated` label and links to the prompt or the
   [decision record](docs/decisions.md) behind it.
6. **Checks.** [CI](.github/workflows/ci.yml) runs four jobs: `api`, `client`, `backlog` and `smoke`.
   The ruleset requires all four, so a failing one blocks the merge.
7. **Review and merge.** The owner reads every pull request and is the only one who merges. The agent
   opens pull requests under the owner's GitHub account, and GitHub doesn't let an account approve
   its own pull request, so the owner's merge is the recorded approval.

Requirements change through the backlog, not in code: edit
[`backlog/requirements.yaml`](backlog/requirements.yaml), regenerate the documents, and log the reason
in [`docs/decisions.md`](docs/decisions.md).
