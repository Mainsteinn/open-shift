# Downloads and prepares the conversion engines into ./engines (Windows).
# The installer bundles this folder, so the app never needs the internet.
$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"
$root = Split-Path -Parent $PSScriptRoot
$out = Join-Path $root "engines"
$tmp = Join-Path $env:RUNNER_TEMP "engines-dl"
New-Item -ItemType Directory -Force $out, $tmp | Out-Null

function Get-Zip($url, $name) {
  $zip = Join-Path $tmp "$name.zip"
  Invoke-WebRequest $url -OutFile $zip
  $dir = Join-Path $tmp $name
  Remove-Item -Recurse -Force $dir -ErrorAction SilentlyContinue
  Expand-Archive $zip $dir
  return $dir
}

# FFmpeg (static GPL build: x264, VP9, Opus, Vorbis, LAME)
if (-not (Test-Path "$out\ffmpeg\ffmpeg.exe")) {
  $d = Get-Zip "https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-win64-gpl-shared.zip" "ffmpeg"
  New-Item -ItemType Directory -Force "$out\ffmpeg" | Out-Null
  # The shared build lets ffmpeg and ffprobe use one set of DLLs (half the size of two static exes).
  Get-ChildItem $d -Recurse -Include ffmpeg.exe, ffprobe.exe, *.dll | Copy-Item -Destination "$out\ffmpeg"
}

# Pandoc
if (-not (Test-Path "$out\pandoc\pandoc.exe")) {
  $rel = Invoke-RestMethod "https://api.github.com/repos/jgm/pandoc/releases/latest" -Headers @{ Authorization = "Bearer $env:GH_TOKEN" }
  $asset = $rel.assets | Where-Object { $_.name -like "*windows-x86_64.zip" } | Select-Object -First 1
  $d = Get-Zip $asset.browser_download_url "pandoc"
  New-Item -ItemType Directory -Force "$out\pandoc" | Out-Null
  Get-ChildItem $d -Recurse -Filter pandoc.exe | Copy-Item -Destination "$out\pandoc"
}

# LibreOffice (administrative extract of the official MSI, no installation)
if (-not (Test-Path "$out\libreoffice\program\soffice.com")) {
  $base = "https://download.documentfoundation.org/libreoffice/stable/"
  $ver = (Invoke-WebRequest $base).Links.href |
    Where-Object { $_ -match '^\d+\.\d+\.\d+/$' } |
    ForEach-Object { $_.TrimEnd('/') } |
    Sort-Object { [version]$_ } | Select-Object -Last 1
  $msi = Join-Path $tmp "lo.msi"
  Invoke-WebRequest "$base$ver/win/x86_64/LibreOffice_${ver}_Win_x86-64.msi" -OutFile $msi
  $x = Join-Path $tmp "lo"
  Start-Process msiexec.exe -Wait -ArgumentList "/a `"$msi`" /qn TARGETDIR=`"$x`""
  $soffice = Get-ChildItem $x -Recurse -Filter soffice.com | Select-Object -First 1
  $loRoot = $soffice.Directory.Parent.FullName
  Remove-Item -Recurse -Force "$out\libreoffice" -ErrorAction SilentlyContinue
  Move-Item $loRoot "$out\libreoffice"
  # Keep the installer under the 2 GB NSIS limit: drop what headless conversion never uses
  # (help, galleries, templates, wizards, dictionaries, extra icon themes, UI translations, bundled Python).
  $lo = "$out\libreoffice"
  foreach ($p in "help", "readmes", "share\gallery", "share\template", "share\wizards", "share\autotext",
                 "share\extensions", "share\Scripts", "share\basic", "share\tipoftheday", "program\wizards",
                 "program\resource", "program\help") {
    Remove-Item -Recurse -Force (Join-Path $lo $p) -ErrorAction SilentlyContinue
  }
  Get-ChildItem "$lo\program" -Directory -Filter "python-core-*" | Remove-Item -Recurse -Force
  Get-ChildItem "$lo\program" -File -Filter "python*.exe" | Remove-Item -Force
  Get-ChildItem "$lo\share\config" -File -Filter "images_*.zip" | Where-Object { $_.Name -ne "images_colibre.zip" } | Remove-Item -Force
  Get-ChildItem $lo -Directory | ForEach-Object {
    $mb = [math]::Round(((Get-ChildItem $_.FullName -Recurse -File | Measure-Object Length -Sum).Sum / 1MB), 1)
    Write-Host "  libreoffice\$($_.Name): $mb MB"
  }
  # The MSI normally installs the VC++ runtime system-wide; ship it app-local.
  foreach ($dll in "vcruntime140.dll", "vcruntime140_1.dll", "msvcp140.dll", "msvcp140_1.dll", "msvcp140_2.dll", "concrt140.dll") {
    $src = Join-Path $env:WINDIR "System32\$dll"
    if (Test-Path $src) { Copy-Item $src "$out\libreoffice\program" }
  }
  Set-Content "$out\libreoffice\VERSION.txt" $ver
}

# Helper engine: images, PDF rendering, PDF -> Word (PyInstaller, one folder = fast start)
if (-not (Test-Path "$out\convorra-engine\convorra-engine.exe")) {
  python -m pip install --disable-pip-version-check -q -r "$root\engine\requirements.txt"
  python -m PyInstaller --noconfirm --onedir --console --name convorra-engine `
    --distpath "$tmp\pyi-dist" --workpath "$tmp\pyi-build" --specpath "$tmp" `
    --collect-all pillow_heif --collect-all rawpy --collect-submodules fontTools.ttLib.tables `
    --hidden-import brotli --exclude-module tkinter "$root\engine\convorra_engine.py"
  Remove-Item -Recurse -Force "$out\convorra-engine" -ErrorAction SilentlyContinue
  Move-Item "$tmp\pyi-dist\convorra-engine" "$out\convorra-engine"
}

Get-ChildItem $out | ForEach-Object {
  $mb = [math]::Round(((Get-ChildItem $_.FullName -Recurse -File | Measure-Object Length -Sum).Sum / 1MB), 1)
  Write-Host "$($_.Name): $mb MB"
}
