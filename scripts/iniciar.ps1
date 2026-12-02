# Sobe todos os processos do sistema, cada um em uma janela propria.
# Execute a partir da raiz do projeto.
$java = "C:\Users\rian3\.jdks\ms-21.0.11\bin\java.exe"
if (-not (Test-Path $java)) { $java = "java" }
$saida = (Resolve-Path "$PSScriptRoot\..\out\production\praticaoff2").Path

function Iniciar($titulo, $classe, $argumentos) {
    Start-Process cmd -ArgumentList "/k title $titulo && $java -Xmx64m -cp $saida $classe $argumentos"
}

Iniciar "Servico Unificado" "auth.ServicoUnificado" ""
Start-Sleep -Seconds 1
foreach ($n in 1..3) { Iniciar "Storage-$n" "storage.StorageNode" "$n" }
Start-Sleep -Seconds 2
foreach ($n in 1..3) { Iniciar "Server-$n" "compute.ServidorCompute" "$n" }
Start-Sleep -Seconds 2
Iniciar "Borda-Norte" "borda.Borda" "Norte 10000"   # deriva de +10 s injetada (CT-04)
Iniciar "Borda-Sul" "borda.Borda" "Sul"
Start-Sleep -Seconds 1
foreach ($zona in "Norte", "Sul") {
    foreach ($n in 1..5) {
        Iniciar "Sensor $zona $n" "sensor.Sensor" "$zona $n"
    }
}
Iniciar "Sensor intruso" "sensor.Sensor" "Norte 99 senhaerrada"
Iniciar "Dashboard" "dashboard.DashboardServer" ""