# encerra os processos e apaga os dados dos storages
& "$PSScriptRoot\parar.ps1"
Start-Sleep -Seconds 1
Remove-Item "$PSScriptRoot\..\dados\storage-*.txt" -ErrorAction SilentlyContinue
Write-Host "dados apagados"