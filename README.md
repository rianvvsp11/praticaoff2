# Prática Offline 2: Monitoramento Meteorológico e Alerta de Tempestades

Disciplina de Sistemas Distribuídos, UFERSA

Sistema distribuído que simula o monitoramento de uma cidade dividida em Zona Norte
e Zona Sul, com sensores, servidores de borda, um datacenter replicado e um painel
web para a Defesa Civil. O projeto é feito em Java 21, com sockets TCP e UDP,
threads, Java RMI e o servidor HTTP do próprio JDK.



| Componente | Função |  |
|---|---|---|
| Serviço Unificado | Autentica sensores, valida tokens, informa a Borda da zona, serve a hora de referência e guarda o líder atual 
| Sensor | Envia leituras a cada 2 a 3 segundos 
| Borda-Norte e Borda-Sul | Validam o token, fecham janelas de 10 s, votam por maioria, geram alertas locais e guardam lotes em fila se o datacenter cair 
| Compute (Server-1 a 3) | Réplicas do datacenter. Uma é líder (eleição do valentão), recebe os lotes e replica nos Storages 
| Storage (Nó 1 a 3) | Guardam o histórico em arquivo. Escrita confirmada com 2 de 3 
| Dashboard | Painel web da Defesa Civil, com login e consultas


## Como executar

Requisitos: JDK 21 e IntelliJ IDEA. Os comandos abaixo são para o PowerShell, na raiz do projeto.

1. Compilar:

```powershell
javac -encoding UTF-8 -d out\production\praticaoff2 (Get-ChildItem -Recurse src -Filter *.java).FullName
```

2. Subir tudo (cada processo abre em uma janela própria, e o log dela é a evidência dos testes):

```powershell
powershell -ExecutionPolicy Bypass -File scripts\iniciar.ps1
```

3. Abrir o painel em `http://127.0.0.1:8080`. Login: `defesacivil` e senha `alerta123`.

4. Para encerrar tudo: `scripts\parar.ps1`. Para encerrar e apagar o histórico dos Storages: `scripts\resetar.ps1`.

O `iniciar.ps1` abre 20 processos: Serviço Unificado, 3 Storages, 3 Computes,
2 Bordas, 10 sensores e o Dashboard.

### Comandos de console

| Processo | Comandos |
|---|---|
| Sensor | `normal`, `bizantino`, `tempestade`, `desconectar` |
| Borda | `cortar <segundos>`, `restaurar`, `fila` |
| Compute | `historico`, `reparar`, `status` |


