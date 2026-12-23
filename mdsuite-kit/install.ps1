# Installs the MdSuite orchestrator (agents, /feature /fix /refactor, standard) into this repo's .claude/.
# Run from anywhere:  powershell -ExecutionPolicy Bypass -File <repo>\mdsuite-kit\install.ps1
$ErrorActionPreference = 'Stop'
$kit  = $PSScriptRoot
$repo = Split-Path $kit -Parent
$dest = Join-Path $repo '.claude'

foreach ($sub in 'agents', 'commands', 'mdsuite') {
    New-Item -ItemType Directory -Force -Path (Join-Path $dest $sub) | Out-Null
    Copy-Item -Force -Path (Join-Path $kit "claude\$sub\*") -Destination (Join-Path $dest $sub)
}

# Leftovers from a failed remote write test (MdHabits only); harmless elsewhere.
Remove-Item -Force -ErrorAction SilentlyContinue (Join-Path $dest 'agents\x'), (Join-Path $dest 'agents\y.md')

# Hand-off files and release artifacts never go into git.
$gi = Join-Path $repo '.gitignore'
$lines = if (Test-Path $gi) { Get-Content $gi } else { @() }
$add = @('.claude/work/', '/dist/') | Where-Object { $lines -notcontains $_ }
if ($add) { Add-Content -Path $gi -Value (@('', '# MdSuite orchestrator') + $add) }

Write-Host "MdSuite orchestrator installed in $dest"
Write-Host "Commands: /feature  /fix  /refactor   (restart Claude Code in this folder)"
Write-Host "You can now delete $kit"
