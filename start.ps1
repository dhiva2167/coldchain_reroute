# ColdChain Guard - One-Command Windows Startup (Spring Boot + React)
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$backendDir = Join-Path $root "backend"
$frontendDir = Join-Path $root "frontend"

# Load optional .env variables into child processes if `.env` exists
$envFile = Join-Path $root ".env"
if (Test-Path $envFile) {
    Get-Content $envFile | ForEach-Object {
        if ($_ -match '^\s*([^#][^=]+)=(.*)$') {
            [Environment]::SetEnvironmentVariable($matches[1].Trim(), $matches[2].Trim(), "Process")
        }
    }
}

Write-Host "Starting ColdChain Guard Java Spring Boot API on http://127.0.0.1:8000 ..." -ForegroundColor Green
Start-Process -FilePath (Join-Path $backendDir "mvnw.cmd") `
    -ArgumentList "spring-boot:run" `
    -WorkingDirectory $backendDir

Write-Host "Starting ColdChain Guard React UI on http://localhost:5173 ..." -ForegroundColor Green
Start-Process -FilePath "npm.cmd" `
    -ArgumentList "run", "dev" `
    -WorkingDirectory $frontendDir

Write-Host ""
Write-Host "Dashboard ready at: http://localhost:5173" -ForegroundColor Cyan
Write-Host "API Health check:   http://127.0.0.1:8000/api/health" -ForegroundColor Cyan
