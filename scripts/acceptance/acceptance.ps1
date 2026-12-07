# Read-only runner. No Docker start/stop, no DB write, no credential prompts.
[CmdletBinding()]
param(
    [string]$Source,
    [string]$IntegrationWorktree,
    [string]$AudioReport,
    [string]$CharacterReport,
    [string]$MediaRoot,
    [string]$Archive,
    [string]$ArchiveSha256,
    [string]$ReleaseId,
    [string]$ContentDigest,
    [switch]$ResearchTests,
    [Parameter(Mandatory=$true)][string]$Output
)
$ErrorActionPreference = "Stop"
$runner = Join-Path $PSScriptRoot "batch_runner.py"
$argv = @($runner, "--output", $Output)
foreach ($entry in @(
    @("source", $Source), @("integration-worktree", $IntegrationWorktree), @("audio-report", $AudioReport),
    @("character-report", $CharacterReport), @("media-root", $MediaRoot),
    @("archive", $Archive), @("archive-sha256", $ArchiveSha256),
    @("release-id", $ReleaseId), @("content-digest", $ContentDigest)
)) {
    if ($entry[1]) { $argv += @(("--" + $entry[0]), $entry[1]) }
}
if ($ResearchTests) { $argv += "--research-tests" }
& python @argv
exit $LASTEXITCODE
