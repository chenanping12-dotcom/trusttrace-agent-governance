[CmdletBinding(SupportsShouldProcess)]
param([switch]$KeepPostgresVolume)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$docker = Get-Command docker -ErrorAction SilentlyContinue
if ($null -eq $docker) {
    Write-Error 'Docker CLI was not found. Install Docker Desktop before running reset.ps1.'
    exit 1
}

Push-Location $root
try {
    if ($KeepPostgresVolume) {
        $action = 'Stop TrustTrace containers and keep the PostgreSQL volume'
        if ($PSCmdlet.ShouldProcess($root, $action)) {
            & $docker.Source compose stop backend frontend postgres
            if ($LASTEXITCODE -ne 0) {
                Write-Error ("docker compose stop failed with exit code {0}" -f $LASTEXITCODE)
                exit 1
            }
            & $docker.Source compose rm --force backend frontend postgres
            if ($LASTEXITCODE -ne 0) {
                Write-Error ("docker compose rm failed with exit code {0}" -f $LASTEXITCODE)
                exit 1
            }
            Write-Host 'Stopped TrustTrace containers. PostgreSQL volume was kept.'
        }
    }
    else {
        $action = 'Remove TrustTrace containers and the PostgreSQL volume'
        if ($PSCmdlet.ShouldProcess($root, $action)) {
            & $docker.Source compose down --volumes --remove-orphans
            if ($LASTEXITCODE -ne 0) {
                Write-Error ("docker compose down failed with exit code {0}" -f $LASTEXITCODE)
                exit 1
            }
            Write-Host 'Removed TrustTrace containers and PostgreSQL volume.'
        }
    }
}
finally {
    Pop-Location
}
