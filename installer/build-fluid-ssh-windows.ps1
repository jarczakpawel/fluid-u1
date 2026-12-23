$ErrorActionPreference = 'Stop'
if (-not $IsWindows -and $PSVersionTable.PSEdition -ne 'Desktop') {
    throw 'Build on Windows x86_64.'
}
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$out = Join-Path $root 'build/fluid-ssh-installer'
$work = Join-Path $root 'build/fluid-ssh-windows-work'
$asset = Join-Path $PSScriptRoot 'fluid-installer-art.webp'
$locales = Join-Path $PSScriptRoot 'fluid-installer-locales.json'
$icon = Join-Path $PSScriptRoot 'fluid-installer.ico'
$music = Join-Path $root 'build/fluid-ssh-installer-media/installer-music.wav'
$media = @('--add-data', "${asset}:.", '--add-data', "${locales}:.")
if (Test-Path -LiteralPath $music -PathType Leaf) {
    $media += '--add-data', "${music}:.", '--hidden-import', 'miniaudio'
}
$python = if ($env:FLUID_BUILD_PYTHON) { $env:FLUID_BUILD_PYTHON } else { 'python' }
& $python -m PyInstaller --noconfirm --onefile --windowed --noupx --name FluidU1-SSH-Installer --distpath $out --workpath $work --specpath $work --icon $icon --hidden-import PIL._imagingtk --hidden-import PIL._tkinter_finder @media (Join-Path $PSScriptRoot 'fluid-install-ssh.py')
if ($LASTEXITCODE -ne 0) { throw 'PyInstaller build failed.' }
$exe = Join-Path $out 'FluidU1-SSH-Installer.exe'
if (-not (Test-Path -LiteralPath $exe -PathType Leaf)) { throw 'Missing Windows executable.' }
$hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $exe).Hash.ToLowerInvariant()
[IO.File]::WriteAllText("$exe.sha256", "$hash  FluidU1-SSH-Installer.exe`n")
Write-Output "Windows installer SHA256 $hash"

$version = if ($env:GITHUB_REF_NAME -match '^installer-v([0-9]+\.[0-9]+\.[0-9]+)$') { $Matches[1] } elseif ($env:FLUID_INSTALLER_VERSION) { $env:FLUID_INSTALLER_VERSION } else { (Get-Content (Join-Path $root 'release/fluid-version.txt') -Raw).Trim() }
if ($version -notmatch '^[0-9]+\.[0-9]+\.[0-9]+$') { throw 'Invalid SSH installer version.' }
$setup = Join-Path $out "FluidU1-SSH-Setup-$version-x64.exe"
$makensis = if ($env:FLUID_MAKENSIS) { $env:FLUID_MAKENSIS } else {
    $cmd = Get-Command makensis -ErrorAction SilentlyContinue
    if ($cmd) { $cmd.Source } else { Join-Path ${env:ProgramFiles(x86)} 'NSIS/makensis.exe' }
}
if (-not (Test-Path -LiteralPath $makensis -PathType Leaf)) { throw "NSIS makensis not found: $makensis" }
& $makensis "/DAPP_EXE=$exe" "/DAPP_ICON=$icon" "/DAPP_VERSION=$version" "/DOUT_FILE=$setup" (Join-Path $PSScriptRoot 'fluid-ssh-installer.nsi')
if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $setup -PathType Leaf)) { throw 'NSIS build failed.' }
$setupHash = (Get-FileHash -Algorithm SHA256 -LiteralPath $setup).Hash.ToLowerInvariant()
[IO.File]::WriteAllText("$setup.sha256", "$setupHash  $(Split-Path -Leaf $setup)`n")
Write-Output "Windows NSIS setup SHA256 $setupHash"
