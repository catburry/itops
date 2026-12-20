# 一键启动本地开发环境
# 用法：在项目根目录执行 .\tools\start-all.ps1

$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$javaExe = 'C:\Program Files\Java\jdk-21.0.12.1\bin\java.exe'
$jarPath = Join-Path $root 'backend\target\itops-backend-0.1.0.jar'
$pythonExe = Join-Path $root 'ai-service\.venv\Scripts\python.exe'
$backendDir = Join-Path $root 'backend'
$aiDir = Join-Path $root 'ai-service'
$frontendDir = Join-Path $root 'frontend'

function Test-PortInUse {
    param([int]$Port)
    $null -ne (Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue)
}

if (-not (Test-Path $jarPath)) {
    Write-Host "未找到后端 jar：$jarPath" -ForegroundColor Red
    Write-Host '请先执行：mvn -s tools\maven-settings.xml -f backend\pom.xml clean package -DskipTests' -ForegroundColor Yellow
    exit 1
}

if (Test-PortInUse 8080) {
    Write-Host '8080 已被占用，跳过 Java 后端' -ForegroundColor Yellow
} else {
    Start-Process -FilePath $javaExe -ArgumentList '-jar', $jarPath -WorkingDirectory $backendDir
    Write-Host 'Java 后端已启动 → http://127.0.0.1:8080/api/health' -ForegroundColor Green
}

if (Test-PortInUse 8000) {
    Write-Host '8000 已被占用，跳过 AI 服务' -ForegroundColor Yellow
} else {
    Start-Process -FilePath $pythonExe -ArgumentList '-m', 'uvicorn', 'app.main:app', '--host', '127.0.0.1', '--port', '8000' -WorkingDirectory $aiDir
    Write-Host 'AI 服务已启动 → http://127.0.0.1:8000/docs' -ForegroundColor Green
}

if (Test-PortInUse 5173) {
    Write-Host '5173 已被占用，跳过前端' -ForegroundColor Yellow
} else {
    Start-Process -FilePath 'npm.cmd' -ArgumentList 'run', 'dev' -WorkingDirectory $frontendDir
    Write-Host '前端已启动 → http://127.0.0.1:5173' -ForegroundColor Green
}

Start-Sleep -Seconds 10
Start-Process 'http://127.0.0.1:5173'
