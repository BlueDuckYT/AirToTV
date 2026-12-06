# Installs Python and FFmpeg (via winget) if missing, then creates .venv with AirToTV in it.
# Run from the repository root:  powershell -ExecutionPolicy Bypass -File scripts\setup.ps1

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

function Test-Command($name) { $null -ne (Get-Command $name -ErrorAction SilentlyContinue) }

function Find-Python {
    foreach ($cmd in @('py', 'python')) {
        if (Test-Command $cmd) {
            try {
                $ver = & $cmd -c "import sys; print(sys.version_info >= (3, 11))" 2>$null
                if ($ver -eq 'True') { return $cmd }
            } catch { }
        }
    }
    $local = Get-ChildItem "$env:LOCALAPPDATA\Programs\Python\Python3*\python.exe" -ErrorAction SilentlyContinue |
        Sort-Object FullName -Descending | Select-Object -First 1
    if ($local) { return $local.FullName }
    return $null
}

$python = Find-Python
if (-not $python) {
    Write-Host 'Installing Python 3.12 with winget...'
    winget install --id Python.Python.3.12 -e --scope user --accept-package-agreements --accept-source-agreements
    $python = Find-Python
    if (-not $python) { throw 'Python was installed but not found. Open a new terminal and run this script again.' }
}
Write-Host "Python: $python"

$ffmpegFound = (Test-Command 'ffmpeg') -or (Test-Path "$env:LOCALAPPDATA\Microsoft\WinGet\Links\ffmpeg.exe")
if (-not $ffmpegFound) {
    Write-Host 'Installing FFmpeg with winget...'
    winget install --id Gyan.FFmpeg -e --accept-package-agreements --accept-source-agreements
}

if (-not (Test-Path '.venv')) {
    & $python -m venv .venv
}
& .\.venv\Scripts\python.exe -m pip install --upgrade pip
& .\.venv\Scripts\python.exe -m pip install -e '.[dev]'

Write-Host ''
Write-Host 'Done. Next steps:'
Write-Host '  .\.venv\Scripts\airtotv doctor'
Write-Host '  .\.venv\Scripts\airtotv pair'
Write-Host '  .\.venv\Scripts\airtotv stream'
