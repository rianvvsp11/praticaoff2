# Prática Offline 2: Monitoramento Meteorológico e Alerta de Tempestades

Disciplina de Sistemas Distribuídos, UFERSA


Sistema distribuído que simula o monitoramento de uma cidade dividida em Zona Norte
e Zona Sul, com sensores, servidores de borda e um datacenter replicado. O projeto
é feito em Java, com sockets TCP e UDP, threads e RMI.

## Arquitetura

```
Sensores (5 Norte + 5 Sul) --UDP--> Borda-Norte / Borda-Sul --TCP--> Datacenter
        |                                                              (Compute + Storage via RMI)
        +--TCP--> Serviço Unificado (autenticação e localização)
```

| Componente | Função | Protocolo e porta |
|---|---|---|
| Serviço Unificado | Autentica sensores, emite token e informa a Borda da zona | TCP 6000 |
| Sensor | Envia leituras a cada 2 ou 3 segundos | UDP, para a Borda |
| Borda-Norte e Borda-Sul | Recebem leituras, validam o token, votam e geram alertas | UDP 7001 e 7002 |
| Datacenter (Compute e Storage) | Análises globais e armazenamento replicado | Em desenvolvimento |
| Dashboard | Painel da Defesa Civil | Em desenvolvimento |

## Estrutura do projeto

```
src/
  comum/    Config, Log e Leitura
  auth/     ServicoUnificado
  sensor/   Sensor
  borda/    Borda
scripts/    fase1.ps1 (roda processos) e parar.ps1 (encerra processos)
```

## Como executar

Requisitos: JDK 21 e IntelliJ IDEA.

1. Abra o projeto no IntelliJ e faça Build, em Build > Build Project.
2. No terminal, na raiz do projeto:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\fase1.ps1
```

3. Para encerrar todos os processos:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\parar.ps1
```

Cada processo abre em uma janela própria, e o log dela é a evidência dos testes.

## Protocolos

Serviço Unificado (TCP, uma linha por mensagem):

| Mensagem | Resposta |
|---|---|
| `AUTH id senha` | `OK token host:porta` ou `ERRO credencial invalida` |
| `VALIDAR token` | `OK sensorId zona` ou `ERRO token invalido` |

Sensor para Borda (UDP):

```
LEITURA|token|sensorId|zona|timestamp|chuva|vento|pressao|temperatura|umidade|raios|rio
```

## Casos de teste

| Caso | Descrição | Estado |
|---|---|---|
| CT-01 | Bootstrap e autenticação, com sensor inválido rejeitado | Concluído |
| CT-02 | Votação por maioria e descarte de leitura bizantina