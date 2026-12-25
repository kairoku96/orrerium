# Orrerium

## Changelog
When a change is something a user of the app would notice (a feature, a fix, a visible or speed
change), add a line under `## [Unreleased]` in `CHANGELOG.md` as part of the same work.

- One bullet per line (no wrapped lines), under `### New`, `### Improved` or `### Fixed`.
- Plain words for students and teachers: what they can now do or see, not how the code does it.
- Skip refactors, tests, build scripts and docs. If it changes something still under Unreleased,
  edit that line instead of adding another.
- Don't touch the sections of released versions, and don't add version headings: `publish.ps1` does.

## Releasing
Only the user publishes, with `.\publish.ps1 patch|minor|major` (`-DryRun` changes nothing). Never run
it without `-DryRun`, and never push a `v*` tag: that updates every installed copy.
`scripts/test_update.sh` tests a real update of a packaged app on this computer.
