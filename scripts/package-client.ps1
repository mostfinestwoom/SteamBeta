<#
.SYNOPSIS
    Genera la version portable de SteamBeta para Windows (no requiere instalar Java).
.DESCRIPTION
    Crea dist\SteamBeta\SteamBeta.exe y dist\SteamBeta-portable.zip.
    El ejecutable es solo el cliente: necesita un backend encendido en la URL indicada.
.EXAMPLE
    .\scripts\package-client.ps1
.EXAMPLE
    .\scripts\package-client.ps1 -ApiUrl https://servidor.example
#>
param([string]$ApiUrl = 'http://127.0.0.1:8080')

$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$uri = $null
if (-not [Uri]::TryCreate($ApiUrl, [UriKind]::Absolute, [ref]$uri) -or $uri.Scheme -notin @('http', 'https') -or $ApiUrl -match '[\s"]') {
    throw 'ApiUrl debe ser una direccion http:// o https:// valida.'
}
$localJdk = Join-Path $projectRoot ".replica-work/jdk21/jdk-21.0.13+9"
if (Test-Path -LiteralPath $localJdk) { $env:JAVA_HOME = (Resolve-Path $localJdk).Path }
if (-not $env:JAVA_HOME -or -not (Test-Path -LiteralPath "$env:JAVA_HOME\bin\jpackage.exe")) {
    throw 'Configura JAVA_HOME con la carpeta de un JDK 21 (debe incluir bin\jpackage.exe).'
}

$libs = Join-Path $projectRoot 'target\package-input'
$dist = Join-Path $projectRoot 'dist'
$app = Join-Path $dist 'SteamBeta'
$zip = Join-Path $dist 'SteamBeta-portable.zip'

Push-Location $projectRoot
try {
    # Se eliminan solo los resultados de una ejecucion anterior de este script.
    foreach ($old in @($libs, $app, $zip)) {
        if (Test-Path -LiteralPath $old) { Remove-Item -LiteralPath $old -Recurse -Force }
    }
    & .\mvnw.cmd -B package dependency:copy-dependencies '-DincludeScope=runtime' '-DoutputDirectory=target/package-input'
    if ($LASTEXITCODE -ne 0) { throw 'La compilacion o las pruebas del cliente fallaron.' }
    $jar = Get-ChildItem -LiteralPath (Join-Path $projectRoot 'target') -Filter 'SteamBeta-*.jar' |
        Sort-Object LastWriteTime | Select-Object -Last 1
    Copy-Item -LiteralPath $jar.FullName -Destination $libs

    & "$env:JAVA_HOME\bin\jpackage.exe" --type app-image --name SteamBeta --input $libs --main-jar $jar.Name `
        --main-class com.example.steambeta.Launcher --java-options "-Dreplica.api.url=$ApiUrl" --dest $dist
    if ($LASTEXITCODE -ne 0) { throw 'jpackage no pudo crear el ejecutable.' }
    Compress-Archive -LiteralPath $app -DestinationPath $zip
} finally { Pop-Location }

Write-Host "[OK] $zip" -ForegroundColor Green
Write-Host "     Servidor configurado: $ApiUrl"
