# PowerShell Script: scripts/seed-catalog-books.ps1
# Idempotently seeds the catalog database with the 20 benchmark technical books

$ContainerName = "bookstore-ai-systems-catalog-db-primary-1"
$DbUser = "postgres"
$DbName = "bookstore_catalog_service_db"
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$SqlFile = Join-Path $ScriptDir "seed-catalog-books.sql"

Write-Host "Seeding catalog database in container: $ContainerName..." -ForegroundColor Cyan

if (-not (Test-Path $SqlFile)) {
    Write-Error "SQL seed file not found at: $SqlFile"
    exit 1
}

# Run psql in container via docker exec
Get-Content $SqlFile -Raw | docker exec -i $ContainerName psql -U $DbUser -d $DbName

if ($LASTEXITCODE -eq 0) {
    Write-Host "Successfully seeded catalog books!" -ForegroundColor Green
    # Display count of books in DB
    docker exec $ContainerName psql -U $DbUser -d $DbName -c "SELECT count(*) AS total_books FROM book;"
} else {
    Write-Error "Failed to seed catalog books. Please ensure $ContainerName is running."
}
