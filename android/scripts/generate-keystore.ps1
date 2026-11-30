<#
.SYNOPSIS
  Genera un Keystore fijo (.jks) para firmar LumenPDF Android y prepara los 4 Secrets de GitHub Actions.
.DESCRIPTION
  Con un keystore fijo, cada versión nueva de LumenPDF (compilada en tu PC o en GitHub Releases)
  se instala encima de la versión anterior en tu celular/tablet SIN tener que desinstalar ni perder datos.
  NOTA: Nunca subas el archivo .jks ni sus contraseñas al repositorio (ya están en .gitignore).
#>

$ErrorActionPreference = 'Stop'

# Buscar keytool (JDK 17 instalado)
$keytool = (Get-Command keytool -ErrorAction SilentlyContinue)?.Source
if (-not $keytool) {
    $candidates = @(
        'C:\Users\carru\AppData\Local\Programs\temurin-17\jdk-17.0.21.1+2\bin\keytool.exe',
        "$env:JAVA_HOME\bin\keytool.exe"
    )
    $keytool = $candidates | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
}
if (-not $keytool) {
    Write-Error "No se encontró keytool.exe. Instalá JDK 17 o definí JAVA_HOME."
}

$outDir = Join-Path $env:USERPROFILE '.lumenpdf-signing'
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$jksPath = Join-Path $outDir 'lumenpdf-release.jks'
$alias = 'lumenpdf'

if (Test-Path $jksPath) {
    Write-Host "Ya existe un keystore en: $jksPath" -ForegroundColor Yellow
} else {
    $pass = Read-Host "Elegí una contraseña segura para tu keystore (mínimo 6 caracteres)"
    if ($pass.Length -lt 6) {
        Write-Error "La contraseña debe tener al menos 6 caracteres."
    }
    Write-Host "Generando keystore RSA 4096 bits (válido por 25 años)..." -ForegroundColor Cyan
    & $keytool -genkeypair -v `
        -keystore $jksPath `
        -keyalg RSA -keysize 4096 -validity 10000 `
        -alias $alias `
        -storepass $pass -keypass $pass `
        -dname "CN=LumenPDF, OU=Personal, O=carrub-py, C=AR"
}

$b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes($jksPath))
$b64File = Join-Path $outDir 'LUMEN_KEYSTORE_BASE64.txt'
Set-Content -NoNewline -Encoding ASCII -Path $b64File -Value $b64

Write-Host ""
Write-Host "=== LISTO! Guardá una copia segura de $jksPath ===" -ForegroundColor Green
Write-Host "En GitHub -> Settings -> Secrets and variables -> Actions -> New repository secret, cargá estos 4 secrets:" -ForegroundColor Cyan
Write-Host "  1. LUMEN_KEYSTORE_BASE64   -> contenido exacto de: $b64File"
Write-Host "  2. LUMEN_KEYSTORE_PASSWORD -> tu contraseña elegida"
Write-Host "  3. LUMEN_KEY_ALIAS         -> $alias"
Write-Host "  4. LUMEN_KEY_PASSWORD      -> la misma contraseña elegida"
Write-Host ""
Write-Host "A partir del próximo tag v*, GitHub Actions firmará todos tus APKs con esta misma firma fija." -ForegroundColor Green
