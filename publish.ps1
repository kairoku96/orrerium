# Publish the current commit as the next version of Orrerium.
#
# Usage:  .\publish.ps1 patch      1.2.0 -> 1.2.1   fixes only
#         .\publish.ps1 minor      1.2.0 -> 1.3.0   new features
#         .\publish.ps1 major      1.2.0 -> 2.0.0
#         .\publish.ps1 minor -DryRun    run the checks and tests and show what would happen;
#                                        writes, commits and pushes nothing
#
# It checks the working tree, runs the tests, turns the changelog's Unreleased section into the new
# version (drafting it from the commit messages if it is empty) and lets you edit it. After you
# confirm, it commits the changelog, tags it v<version>, and pushes both to master. GitHub then
# builds the installers (.github/workflows/package.yml) and makes the release public once every
# build has passed; from then on installed copies update themselves.
param(
    [Parameter(Mandatory = $true, Position = 0)][ValidateSet("patch", "minor", "major")][string]$Bump,
    [switch]$DryRun
)
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot
$repoUrl = "https://github.com/kairoku96/orrerium"
$log = Join-Path $PSScriptRoot "CHANGELOG.md"
$jdk = "C:/Users/el960/.jdks/openjdk-24.0.2"     # as in run.ps1; Gradle here can't run on JDK 25

function Say($text) { Write-Host "==> $text" -ForegroundColor Cyan }
function Stop-Publish($text) { Write-Host "Not published: $text" -ForegroundColor Red; exit 1 }

# Run git, returning its output. Its progress goes to stderr, which PowerShell 5.1 would take for errors.
function Invoke-Git {
    $ErrorActionPreference = "Continue"
    $out = & git @args 2>&1 | ForEach-Object { "$_" }
    $script:gitOk = $LASTEXITCODE -eq 0
    return $out
}
function Get-GitText {
    $out = Invoke-Git @args
    if (-not $script:gitOk) { Stop-Publish "git $($args -join ' ') failed:`n$($out -join "`n")" }
    return $out
}

# ---- 1. The state of the repository ------------------------------------------------------------
Say "checking the repository"
$branch = "$(Get-GitText branch --show-current)"
if (-not $branch) { Stop-Publish "no branch is checked out" }
# An edited changelog is fine: it is committed below. .claude/ is Claude Code's own folder.
$dirty = @(Get-GitText status --porcelain "--" . ":(exclude)CHANGELOG.md" ":(exclude).claude")
if ($dirty) { Stop-Publish "commit or stash these first:`n$($dirty -join "`n")" }
$null = Get-GitText fetch origin --tags
$null = Invoke-Git merge-base --is-ancestor origin/master HEAD
if (-not $gitOk) { Stop-Publish "GitHub's master has commits that '$branch' lacks. Run: git merge origin/master" }

# ---- 2. The version ----------------------------------------------------------------------------
$text = [IO.File]::ReadAllText($log).Replace("`r`n", "`n")
$versions = @(Get-GitText tag --list "v*") + @([regex]::Matches($text, '(?m)^## \[(\d+\.\d+\.\d+)\]') | ForEach-Object { $_.Groups[1].Value })
$last = $versions | ForEach-Object { $_ -replace '^v', '' } | Where-Object { $_ -match '^\d+\.\d+\.\d+$' } |
    ForEach-Object { [version]$_ } | Sort-Object | Select-Object -Last 1
if (-not $last) { $last = [version]"1.0.0" }
$new = switch ($Bump) {
    "patch" { "$($last.Major).$($last.Minor).$($last.Build + 1)" }
    "minor" { "$($last.Major).$($last.Minor + 1).0" }
    "major" { "$($last.Major + 1).0.0" }
}
Say "$last -> $new, from branch '$branch'"

# ---- 3. The tests ------------------------------------------------------------------------------
Say "running the tests"
$gradle = @("test", "--console=plain")
if (Test-Path $jdk) { $gradle += "-Dorg.gradle.java.home=$jdk", "-Dorg.gradle.java.installations.paths=$jdk" }
$ErrorActionPreference = "Continue"
& "$PSScriptRoot\gradlew.bat" @gradle | Where-Object { $_ -match 'FAILED|BUILD|error:' } | Out-Host
$testsOk = $LASTEXITCODE -eq 0
$ErrorActionPreference = "Stop"
if (-not $testsOk) { Stop-Publish "the tests failed (details: build\reports\tests\test\index.html)" }

# ---- 4. The changelog --------------------------------------------------------------------------
$section = [regex]::Match($text, '(?ms)^## \[Unreleased\][^\n]*\n(.*?)(?=^## |\z)')
if (-not $section.Success) { Stop-Publish "CHANGELOG.md has no '## [Unreleased]' section" }
$notes = $section.Groups[1].Value.Trim()
if ($notes -notmatch '(?m)^- ') {
    Say "Unreleased is empty: drafting it from the commit messages (please reword them for users)"
    $tag = "$(Invoke-Git describe --tags --abbrev=0 --match 'v*')"
    $range = if ($gitOk) { "$tag..HEAD" } else { "origin/master..HEAD" }
    $notes = @(Get-GitText -c i18n.logOutputEncoding=utf-8 log --no-merges --reverse --format="- %s" $range) -join "`n"
    if (-not $notes) { Stop-Publish "there is nothing new since $last" }
}
$date = (Get-Date).ToString("yyyy-MM-dd", [Globalization.CultureInfo]::InvariantCulture)
$entry = "## [Unreleased]`n`n## [$new] - $date`n`n$notes`n`n"
$updated = $text.Substring(0, $section.Index) + $entry + $text.Substring($section.Index + $section.Length)

if ($DryRun) {
    Write-Host "`n## [$new] - $date`n`n$notes`n"
    Say "dry run: would commit this changelog, tag it v$new and push both to master at $repoUrl"
    Say "nothing was changed"
    exit 0
}

$original = [IO.File]::ReadAllBytes($log)
$utf8 = New-Object Text.UTF8Encoding($false)
[IO.File]::WriteAllText($log, $updated, $utf8)
function Get-Entry {
    $now = [IO.File]::ReadAllText($log).Replace("`r`n", "`n")
    return [regex]::Match($now, "(?ms)^## \[$([regex]::Escape($new))\][^\n]*\n(.*?)(?=^## |\z)").Groups[1].Value.Trim()
}
Say "opening the changelog: edit the $new section if you like, then save it"
Start-Process notepad.exe -ArgumentList "`"$log`""
$null = Read-Host "Press Enter here when it is saved"
$notes = Get-Entry
Write-Host "`nOrrerium $new`n`n$notes`n"
$answer = if ($notes -match '(?m)^- ') { Read-Host "Publish $new to everyone who has Orrerium? (y/N)" } else { "" }
if ($answer -notmatch '^(y|yes)$') {
    [IO.File]::WriteAllBytes($log, $original)
    Stop-Publish "cancelled; CHANGELOG.md is back as it was"
}

# ---- 5. Commit, tag, push ----------------------------------------------------------------------
Say "publishing $new"
$null = Get-GitText add CHANGELOG.md
$null = Get-GitText commit -m "Release Orrerium $new" "--" CHANGELOG.md
$null = Get-GitText tag -a "v$new" -m "Orrerium $new"
# Both or neither, so there is never a release that master lacks.
$out = Invoke-Git push --atomic origin "HEAD:refs/heads/master" "refs/tags/v$new"
if (-not $gitOk) {
    $null = Invoke-Git tag -d "v$new"
    $null = Invoke-Git reset --soft HEAD~1
    $null = Invoke-Git reset -q "--" CHANGELOG.md
    [IO.File]::WriteAllBytes($log, $original)
    Stop-Publish "the push failed, and everything here is back as it was:`n$($out -join "`n")"
}
if ($branch -ne "master") {
    $null = Invoke-Git fetch . "HEAD:master"       # fast-forward the local master too
    if (-not $gitOk) { Write-Host "Your local master was left alone: it has commits of its own, or is open in a worktree." -ForegroundColor Yellow }
}
Write-Host "`nPushed v$new. GitHub is building it now; the release goes public when every build passes." -ForegroundColor Green
Write-Host "Builds:   $repoUrl/actions"
Write-Host "Release:  $repoUrl/releases"
