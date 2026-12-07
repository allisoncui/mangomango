#!/usr/bin/env bash
# Generated using Claude Code.
# Saves a GitHub Actions CI run into reports/ci/<name>/: the run summary, the full job log and
# the uploaded JaCoCo/SpotBugs artifacts. Needs the GitHub CLI (gh), logged in.
#
#   scripts/save-ci-report.sh <run-id> <name>      e.g. scripts/save-ci-report.sh 47755375758 main-c7fb92b
#   scripts/save-ci-report.sh --tag <tag>          the CI run for the commit a tag points at
set -euo pipefail

if [[ "${1:-}" == "--tag" ]]; then
  tag="${2:?usage: $0 --tag <tag>}"
  sha="$(git rev-list -n 1 "$tag")"
  run_id="$(gh run list --workflow CI --commit "$sha" --limit 1 --json databaseId --jq '.[0].databaseId')"
  [[ -n "$run_id" ]] || { echo "No CI run found for $tag ($sha)" >&2; exit 1; }
  name="$tag"
else
  run_id="${1:?usage: $0 <run-id> <name> | --tag <tag>}"
  name="${2:?usage: $0 <run-id> <name> | --tag <tag>}"
fi

out="reports/ci/$name"
rm -rf "$out"
mkdir -p "$out/artifacts"
gh run view "$run_id" > "$out/summary.txt"
gh run view "$run_id" --json url,headSha,headBranch,event,conclusion,createdAt,jobs \
  > "$out/run.json"
gh run view "$run_id" --log > "$out/log.txt"
gh run download "$run_id" --dir "$out/artifacts"
echo "Saved CI run $run_id to $out"
