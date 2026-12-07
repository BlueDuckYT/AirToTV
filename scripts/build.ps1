# Builds the Windows installer: dist\AirToTV-Setup-<version>.exe
#
#   powershell -ExecutionPolicy Bypass -File scripts\build.ps1 [-FFmpeg C:\path\to\ffmpeg.exe]
#
# Needs .venv (scripts\setup.ps1) and Inno Setup 6 (winget install JRSoftware.InnoSetup).
# Without -FFmpeg, the "essentials" FFmpeg build from gyan.dev is downloaded once into
# build\cache and checked against its published SHA-256.

param(
    [string]$FFmpeg
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$python = Join-Path $root '.venv\Scripts\python.exe'
if (-not (Test-Path $python)) { throw 'No .venv. Run scripts\setup.ps1 first.' }

$version = (& $python -c "import sys; sys.path.insert(0, 'src'); import airtotv; print(airtotv.__version__)").Trim()
Write-Host "AirToTV $version"

# --- PyInstaller ---------------------------------------------------------------
& $python -m pip install --quiet --disable-pip-version-check 'pyinstaller>=6'
if ($LASTEXITCODE) { throw 'Installing PyInstaller failed.' }
& $python -m PyInstaller --noconfirm --clean --log-level WARN `
    --distpath (Join-Path $root 'dist') --workpath (Join-Path $root 'build\pyinstaller') `
    (Join-Path $root 'packaging\airtotv.spec')
if ($LASTEXITCODE) { throw 'PyInstaller failed.' }

# --- FFmpeg --------------------------------------------------------------------
$stage = Join-Path $root 'build\ffmpeg'
if (Test-Path $stage) { Remove-Item -Recurse -Force $stage }
New-Item -ItemType Directory -Force $stage | Out-Null

if ($FFmpeg) {
    if (-not (Test-Path $FFmpeg)) { throw "No such file: $FFmpeg" }
    Copy-Item $FFmpeg (Join-Path $stage 'ffmpeg.exe')
    $buildDir = Split-Path -Parent (Split-Path -Parent (Resolve-Path $FFmpeg))
} else {
    $cache = Join-Path $root 'build\cache'
    New-Item -ItemType Directory -Force $cache | Out-Null
    $zip = Join-Path $cache 'ffmpeg-release-essentials.zip'
    $url = 'https://www.gyan.dev/ffmpeg/builds/ffmpeg-release-essentials.zip'
    $ProgressPreference = 'SilentlyContinue'  # Invoke-WebRequest is very slow with the progress bar
    $expected = ((Invoke-WebRequest "$url.sha256" -UseBasicParsing).Content | Out-String).Trim().Split()[0].ToLower()
    if (-not (Test-Path $zip) -or (Get-FileHash $zip -Algorithm SHA256).Hash.ToLower() -ne $expected) {
        Write-Host "Downloading $url"
        Invoke-WebRequest $url -OutFile $zip -UseBasicParsing
        if ((Get-FileHash $zip -Algorithm SHA256).Hash.ToLower() -ne $expected) { throw 'FFmpeg download failed its SHA-256 check.' }
    }
    $unpacked = Join-Path $cache 'ffmpeg'
    if (Test-Path $unpacked) { Remove-Item -Recurse -Force $unpacked }
    Expand-Archive $zip $unpacked
    $buildDir = (Get-ChildItem $unpacked -Directory | Select-Object -First 1).FullName
    Copy-Item (Join-Path $buildDir 'bin\ffmpeg.exe') $stage
}
foreach ($doc in 'LICENSE', 'README.txt') {
    $src = Join-Path $buildDir $doc
    if (Test-Path $src) { Copy-Item $src (Join-Path $stage $doc) }
}
$ffVersion = (& (Join-Path $stage 'ffmpeg.exe') -hide_banner -version | Select-Object -First 1)
Write-Host "Bundling $ffVersion"

# --- Installer -----------------------------------------------------------------
$iscc = @(
    "$env:LOCALAPPDATA\Programs\Inno Setup 6\ISCC.exe",
    "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe",
    "$env:ProgramFiles\Inno Setup 6\ISCC.exe"
) | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $iscc) { throw 'Inno Setup 6 not found. Install it with: winget install JRSoftware.InnoSetup' }
& $iscc /Q "/DAppVersion=$version" (Join-Path $root 'packaging\installer.iss')
if ($LASTEXITCODE) { throw 'Inno Setup failed.' }

$out = Join-Path $root "dist\AirToTV-Setup-$version.exe"
$size = [math]::Round((Get-Item $out).Length / 1MB, 1)
$hash = (Get-FileHash $out -Algorithm SHA256).Hash.ToLower()
Write-Host ""
Write-Host "Built $out ($size MB)"
Write-Host "SHA-256 $hash"
