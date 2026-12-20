$ErrorActionPreference = 'Continue'
$log = 'D:\environment\Trae CN\newproject\tools\wsl-install.log'
Start-Transcript -Path $log -Force | Out-Null

Write-Host '=== [1] wsl --install --no-distribution ==='
cmd /c "echo. | wsl.exe --install --no-distribution"
Write-Host "exit=$LASTEXITCODE"

Write-Host '=== [2] wsl --update ==='
cmd /c "echo. | wsl.exe --update"
Write-Host "exit=$LASTEXITCODE"

Write-Host '=== [3] set default version 2 ==='
wsl.exe --set-default-version 2
Write-Host "exit=$LASTEXITCODE"

Write-Host '=== [4] status ==='
cmd /c "echo. | wsl.exe --status"
Write-Host "exit=$LASTEXITCODE"

Stop-Transcript | Out-Null
