$java = "C:\Users\rian3\.jdks\ms-21.0.11\bin\java.exe"
if (-not (Test-Path $java)) { $java = "java" }
$saida = (Resolve-Path "$PSScriptRoot\..\out\production\praticaoff2").Path

function Iniciar($titulo, $classe, $argumentos) {
    Start-Process cmd -ArgumentList "/k title $titulo && $java -cp $saida $classe $argumentos"
}

Iniciar "Servico Unificado" "auth.ServicoUnificado" ""
Iniciar "Datacenter (falso)" "datacenter.ReceptorFalso" ""
Start-Sleep -Seconds 1
Iniciar "Borda-Norte" "borda.Borda" "Norte"
Iniciar "Borda-Sul" "borda.Borda" "Sul"
Start-Sleep -Seconds 1
foreach ($zona in "Norte", "Sul") {
    foreach ($n in 1..5) {
        Iniciar "Sensor $zona $n" "sensor.Sensor" "$zona $n"
    }
}
Iniciar "Sensor intruso" "sensor.Sensor" "Norte 99 senhaerrada"