$ErrorActionPreference = 'Continue'
$root = 'D:\environment\Trae CN\newproject\tools'
New-Item -ItemType Directory -Force -Path $root | Out-Null
Start-Transcript -Path (Join-Path $root 'setup.log') -Force | Out-Null

Write-Host '=== [1/3] enable WSL ==='
dism.exe /online /enable-feature /featurename:Microsoft-Windows-Subsystem-Linux /all /norestart
Write-Host "exit=$LASTEXITCODE"

Write-Host '=== [2/3] enable VirtualMachinePlatform ==='
dism.exe /online /enable-feature /featurename:VirtualMachinePlatform /all /norestart
Write-Host "exit=$LASTEXITCODE"

Write-Host '=== [3/3] install Docker Desktop ==='
winget install --id Docker.DockerDesktop --accept-package-agreements --accept-source-agreements --silent --disable-interactivity
Write-Host "exit=$LASTEXITCODE"

Write-Host '=== docker files ==='
Get-ChildItem 'C:\Program Files\Docker\Docker\Docker Desktop.exe' -ErrorAction SilentlyContinue | Select-Object FullName
Write-Host '=== done ==='

Stop-Transcript | Out-Null
