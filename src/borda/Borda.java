package borda;

import comum.Config;
import comum.Leitura;
import comum.Log;
import comum.Lote;
import comum.Relogio;
import comum.SincronizadorTempo;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.TreeMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

//Recebe as leituras dos sensores da sua zona, confere o token de cada um no
//Serviço Unificado e rejeita pacotes sem credencial válida.

public class Borda {

    private static String zona;
    private static String nome;

    //Relógio físico da Borda
    private static final Relogio relogio = new Relogio();

    //Cache de tokens já validados: token -> sensorId. Evita consultar o serviço a cada pacote
    private static final Map<String, String> tokensValidos = new ConcurrentHashMap<>();

    //Leituras aceitas na janela corrente
    private static final BlockingQueue<Leitura> fila = new LinkedBlockingQueue<>();

    //Contador de anomalias por sensor
    private static final Map<String, AtomicInteger> anomalias = new ConcurrentHashMap<>();

    //Fila local de lotes ainda não entregues ao Datacenter
    private static final BlockingQueue<Lote> filaPendente = new LinkedBlockingQueue<>();

    //Enquanto a hora do sistema for menor que esse valor, o enlace com o Datacenter está cortado
    private static volatile long cortadoAte = 0;

    //Indica que o fim de um corte ainda precisa ser registrado no log
    private static volatile boolean avisarRestabelecimento = false;

    // Endereço do líder, se nulo, obriga uma nova consulta
    private static volatile String liderCache = null;

    public static void main(String[] args) throws Exception {
        if (args.length < 1 || args.length > 2
                || !(args[0].equalsIgnoreCase("Norte") || args[0].equalsIgnoreCase("Sul"))) {
            System.out.println("Uso: Borda <Norte|Sul> [derivaMs]");
            return;
        }
        zona = args[0].toUpperCase();
        nome = "Borda-" + args[0].substring(0, 1).toUpperCase() + args[0].substring(1).toLowerCase();

        long deriva = 0;
        if (args.length == 2) {
            try {
                deriva = Long.parseLong(args[1]);
            } catch (NumberFormatException e) {
                System.out.println("A deriva deve ser um numero inteiro, em milissegundos.");
                return;
            }
        }

        int porta = Config.portaBorda(zona);
        DatagramSocket socket;
        try {
            socket = new DatagramSocket(porta);
        } catch (SocketException e) {
            System.out.println("Nao foi possivel abrir a porta UDP " + porta + ": " + e.getMessage());
            return;
        }
        Log.info(nome, "Escutando UDP na porta " + porta + " | janela de " + Config.JANELA_MS / 1000 + " s");

        // Relógio: injeta a deriva solicitada (simulação do CT-04) e sincroniza com o serviço de tempo.
        if (deriva != 0) {
            relogio.injetarDeriva(deriva);
            Log.info(nome, "DERIVA injetada no relogio local: " + deriva + " ms | hora local="
                    + Log.hora(relogio.agora()) + " | hora real=" + Log.hora(System.currentTimeMillis()));
        }
        try {
            SincronizadorTempo.sincronizar(nome, relogio);
        } catch (IOException e) {
            Log.info(nome, "Sincronizacao de relogio falhou (" + e.getMessage() + "); usando o relogio local");
        }

        // tentar fechar a janela de agregação e tentar esvaziar a fila local.
        ScheduledExecutorService agendador = Executors.newScheduledThreadPool(2);
        agendador.scheduleAtFixedRate(Borda::fecharJanela, Config.JANELA_MS, Config.JANELA_MS,
                TimeUnit.MILLISECONDS);
        agendador.scheduleAtFixedRate(Borda::esvaziarFila, 2000, 2000, TimeUnit.MILLISECONDS);

        iniciarConsole();

        //Thread principal: recebe pacotes UDP.
        byte[] buf = new byte[512];
        while (true) {
            DatagramPacket pacote = new DatagramPacket(buf, buf.length);
            socket.receive(pacote); // Chamada bloqueante.
            processar(new String(pacote.getData(), 0, pacote.getLength()).trim());
        }
    }

    // Thread que lê os comandos digitados na janela da Borda
    private static void iniciarConsole() {
        Thread console = new Thread(() -> {
            Scanner sc = new Scanner(System.in);
            while (sc.hasNextLine()) {
                String[] p = sc.nextLine().trim().toLowerCase().split("\\s+");
                switch (p[0]) {
                    case "cortar":
                        if (p.length != 2) {
                            Log.info(nome, "Uso: cortar <segundos>");
                            break;
                        }
                        try {
                            long segundos = Long.parseLong(p[1]);
                            cortadoAte = System.currentTimeMillis() + segundos * 1000;
                            avisarRestabelecimento = true;
                            Log.info(nome, "ENLACE COM O DATACENTER CORTADO por " + segundos
                                    + " s (simulado); os lotes ficam retidos na fila local");
                        } catch (NumberFormatException e) {
                            Log.info(nome, "Uso: cortar <segundos>");
                        }
                        break;
                    case "restaurar":
                        cortadoAte = 0;
                        avisarRestabelecimento = true;
                        Log.info(nome, "Enlace restaurado manualmente");
                        break;
                    case "fila":
                        Log.info(nome, "Fila local: " + filaPendente.size() + " lote(s) | enlace "
                                + (System.currentTimeMillis() < cortadoAte ? "CORTADO" : "normal"));
                        break;
                    default:
                        Log.info(nome, "Comandos: cortar <segundos> | restaurar | fila");
                }
            }
        });
        console.setDaemon(true); // Não impede o encerramento do processo.
        console.start();
    }

    //Valida e contabiliza uma leitura recebida
    private static void processar(String msg) {
        String[] p = msg.split("\\|");

        Leitura leitura;
        try {
            leitura = Leitura.parse(p);
        } catch (IllegalArgumentException e) {
            Log.info(nome, "Pacote descartado (" + e.getMessage() + ")");
            return;
        }

        // O token (p[1]) deve existir, pertencer a esta zona e ao sensor que o apresenta.
        String sensorId = sensorDoToken(p[1]);
        if (sensorId == null || !sensorId.equals(leitura.sensorId)) {
            Log.info(nome, "REJEITADO pacote de '" + leitura.sensorId + "': token invalido");
            return;
        }

        fila.offer(leitura);
        Log.info(nome, "Leitura de " + leitura);
    }

    //Fecha a janela corrente: tira a média por sensor, vota, descarta outliers,
    //emite alertas e envia o lote. Roda na thread agendada
    private static void fecharJanela() {
        try {
            long fim = relogio.agora(); // Timestamp de origem: relógio sincronizado.
            long inicio = fim - Config.JANELA_MS;

            List<Leitura> recebidas = new ArrayList<>();
            fila.drainTo(recebidas);
            if (recebidas.isEmpty()) {
                Log.info(nome, "Janela sem leituras");
                return;
            }

            Map<String, Leitura> medias = mediaPorSensor(recebidas, fim);
            Log.info(nome, "Janela fechada: " + recebidas.size() + " leituras de "
                    + medias.size() + " sensores");

            if (medias.size() < Config.SENSORES_MINIMOS) {
                Log.info(nome, "Janela descartada: sensores insuficientes para votar ("
                        + medias.size() + " de no minimo " + Config.SENSORES_MINIMOS + ")");
                return;
            }

            VotacaoMaioria.Resultado r = VotacaoMaioria.votar(medias);
            if (!r.haMaioria) {
                Log.info(nome, "SEM MAIORIA em '" + r.semMaioriaEm + "': nenhum alerta emitido");
                return;
            }

            for (String id : r.descartados) {
                int total = anomalias.computeIfAbsent(id, k -> new AtomicInteger()).incrementAndGet();
                Log.info(nome, "OUTLIER descartado pela votacao: " + medias.get(id)
                        + " | anomalia no " + total);
            }

            double[] c = r.consenso;
            String alerta = avaliarAlertas(c);
            Log.info(nome, "CONSENSO (" + r.validos + " de " + medias.size() + " sensores): chuva="
                    + c[0] + " mm/h, vento=" + c[1] + " km/h, pressao=" + c[2] + " hPa");
            if (!alerta.equals("NENHUM")) {
                Log.info(nome, "*** ALERTA LOCAL: " + alerta + " ***");
            }
            if (!anomalias.isEmpty()) {
                Log.info(nome, "AUDITORIA anomalias por sensor: " + new TreeMap<>(anomalias));
            }

            // Store-and-forward: o lote entra na fila local e só sai dela após o ACK do Datacenter.
            // o lote leva também quem enviou e quem foi descartado (auditoria no datacenter)
            filaPendente.offer(new Lote(zona, inicio, fim, r.validos, r.descartados.size(), c, alerta,
                    medias.keySet(), r.descartados));            Log.info(nome, "Lote consolidado (origem " + Log.hora(fim) + "); fila local: "
                    + filaPendente.size());
            esvaziarFila();
        } catch (Exception e) {
            Log.info(nome, "Erro ao fechar a janela: " + e);
        }
    }

    /**
     * Tenta entregar ao Datacenter os lotes da fila local, na ordem em que foram
     * gerados. A entrega é interrompida no primeiro erro
     * um lote só sai da fila depois de confirmado
     */
    private static synchronized void esvaziarFila() {
        try {
            if (System.currentTimeMillis() < cortadoAte) {
                return; // Enlace cortado (simulado): nada é enviado.
            }
            if (avisarRestabelecimento) {
                avisarRestabelecimento = false;
                Log.info(nome, "ENLACE RESTABELECIDO: " + filaPendente.size() + " lote(s) retido(s) a enviar");
            }
            if (filaPendente.isEmpty()) {
                return;
            }

            int inicial = filaPendente.size();
            int entregues = 0;
            Lote lote;
            while ((lote = filaPendente.peek()) != null) {
                if (!enviar(lote)) {
                    Log.info(nome, "Datacenter inacessivel: " + filaPendente.size()
                            + " lote(s) retido(s) na fila local");
                    return;
                }
                filaPendente.poll(); // Confirmado: remove da fila.
                entregues++;
            }
            if (inicial > 1) {
                Log.info(nome, "FILA PENDENTE ESVAZIADA: " + entregues + " lotes entregues em ordem de origem");
            }
        } catch (Exception e) {
            Log.info(nome, "Erro ao esvaziar a fila: " + e);
        }
    }

    // Envia um lote ao líder do Datacenter
    private static boolean enviar(Lote lote) {
        String lider = liderCache != null ? liderCache : descobrirLider();
        if (lider == null) {
            Log.info(nome, "Nenhum lider conhecido no Datacenter");
            return false;
        }
        String[] endereco = lider.split(":");

        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(endereco[0], Integer.parseInt(endereco[1])), 1000);
            s.setSoTimeout(5000);
            PrintWriter out = new PrintWriter(s.getOutputStream(), true);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));

            out.println(lote.serializar());
            String resposta = in.readLine();
            if (resposta != null && resposta.startsWith("OK")) {
                Log.info(nome, "Lote (origem " + Log.hora(lote.fimJanela) + ") entregue a " + lider
                        + " -> " + resposta + " | restam " + (filaPendente.size() - 1) + " na fila");
                return true;
            }
            Log.info(nome, "Lote recusado por " + lider + ": " + resposta);
            liderCache = null; // Pode ser um líder antigo: será redescoberto.
            return false;
        } catch (IOException e) {
            Log.info(nome, "Falha ao contatar " + lider + ": " + e.getMessage());
            liderCache = null;
            return false;
        }
    }

    //Consulta o Serviço Unificado para descobrir o líder atual
    private static String descobrirLider() {
        try (Socket s = new Socket(Config.HOST, Config.PORTA_AUTH)) {
            s.setSoTimeout(2000);
            PrintWriter out = new PrintWriter(s.getOutputStream(), true);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));

            out.println("LIDER");
            String resposta = in.readLine();
            if (resposta != null && resposta.startsWith("OK")) {
                String[] p = resposta.split("\\s+"); // OK nome host porta
                liderCache = p[2] + ":" + p[3];
                Log.info(nome, "Lider do Datacenter: " + p[1] + " (" + liderCache + ")");
                return liderCache;
            }
            Log.info(nome, "Servico unificado sem lider: " + resposta);
        } catch (IOException e) {
            Log.info(nome, "Servico unificado indisponivel: " + e.getMessage());
        }
        return null;
    }

    // Calcula a média das leituras de cada sensor na janela
    private static Map<String, Leitura> mediaPorSensor(List<Leitura> leituras, long fim) {
        Map<String, List<Leitura>> grupos = new TreeMap<>();
        for (Leitura l : leituras) {
            grupos.computeIfAbsent(l.sensorId, k -> new ArrayList<>()).add(l);
        }

        Map<String, Leitura> medias = new TreeMap<>();
        for (Map.Entry<String, List<Leitura>> e : grupos.entrySet()) {
            double[] soma = new double[VotacaoMaioria.VARIAVEIS.length];
            for (Leitura l : e.getValue()) {
                double[] v = VotacaoMaioria.valores(l);
                for (int k = 0; k < soma.length; k++) {
                    soma[k] += v[k];
                }
            }
            int n = e.getValue().size();
            medias.put(e.getKey(), new Leitura(e.getKey(), zona, fim,
                    arredondar(soma[0] / n), arredondar(soma[1] / n), arredondar(soma[2] / n),
                    arredondar(soma[3] / n), arredondar(soma[4] / n), arredondar(soma[5] / n),
                    arredondar(soma[6] / n)));
        }
        return medias;
    }

    // Compara o consenso com os limiares do enunciado e devolve os alertas ativos
    private static String avaliarAlertas(double[] c) {
        List<String> alertas = new ArrayList<>();
        if (c[0] > Config.LIMIAR_CHUVA) {
            alertas.add("TEMPESTADE");
        }
        if (c[1] > Config.LIMIAR_VENTO) {
            alertas.add("VENDAVAL");
        }
        if (c[2] < Config.LIMIAR_PRESSAO) {
            alertas.add("QUEDA_PRESSAO");
        }
        return alertas.isEmpty() ? "NENHUM" : String.join("+", alertas);
    }

    //Retorna o sensor dono do token, se for de outra zona será recusado
    private static String sensorDoToken(String token) {
        String emCache = tokensValidos.get(token);
        if (emCache != null) {
            return emCache;
        }

        try (Socket s = new Socket(Config.HOST, Config.PORTA_AUTH)) {
            s.setSoTimeout(2000);
            PrintWriter out = new PrintWriter(s.getOutputStream(), true);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));

            out.println("VALIDAR " + token);
            String resposta = in.readLine();
            if (resposta != null && resposta.startsWith("OK")) {
                String[] r = resposta.split("\\s+");
                if (r[2].equals(zona)) {
                    tokensValidos.put(token, r[1]);
                    return r[1];
                }
                Log.info(nome, "Token da zona " + r[2] + " recusado nesta Borda");
            }
        } catch (IOException e) {
            Log.info(nome, "Servico unificado indisponivel: " + e.getMessage());
        }
        return null;
    }

    //simplificando...
    private static double arredondar(double valor) {
        return Math.round(valor * 10) / 10.0;
    }
}