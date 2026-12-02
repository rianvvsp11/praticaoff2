package borda;

import comum.Config;
import comum.Leitura;
import comum.Log;
import comum.Lote;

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
import java.util.TreeMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

//Recebe as leituras dos sensores da sua zona, confere o token de cada um no
//Serviço Unificado e rejeita pacotes sem credencial válida.

public class Borda {

    private static String zona;
    private static String nome;

    //Cache de tokens já validados: token -> sensorId. Evita consultar o serviço a cada pacote
    private static final Map<String, String> tokensValidos = new ConcurrentHashMap<>();

    //Leituras aceitas na janela corrente
    private static final BlockingQueue<Leitura> fila = new LinkedBlockingQueue<>();

    //Contador de anomalias por sensor
    private static final Map<String, AtomicInteger> anomalias = new ConcurrentHashMap<>();

    public static void main(String[] args) throws Exception {
        if (args.length != 1 || !(args[0].equalsIgnoreCase("Norte") || args[0].equalsIgnoreCase("Sul"))) {
            System.out.println("Uso: Borda <Norte|Sul>");
            return;
        }
        zona = args[0].toUpperCase();
        nome = "Borda-" + args[0].substring(0, 1).toUpperCase() + args[0].substring(1).toLowerCase();

        int porta = Config.portaBorda(zona);
        DatagramSocket socket;
        try {
            socket = new DatagramSocket(porta);
        } catch (SocketException e) {
            System.out.println("Nao foi possivel abrir a porta UDP " + porta + ": " + e.getMessage());
            return;
        }
        Log.info(nome, "Escutando UDP na porta " + porta + " | janela de "
                + Config.JANELA_MS / 1000 + " s");

        //Thread agendada
        Executors.newSingleThreadScheduledExecutor().scheduleAtFixedRate(
                Borda::fecharJanela, Config.JANELA_MS, Config.JANELA_MS, TimeUnit.MILLISECONDS);

        //Thread principal: recebe pacotes UDP.
        byte[] buf = new byte[512];
        while (true) {
            DatagramPacket pacote = new DatagramPacket(buf, buf.length);
            socket.receive(pacote); // Chamada bloqueante.
            processar(new String(pacote.getData(), 0, pacote.getLength()).trim());
        }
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
            long fim = System.currentTimeMillis();
            long inicio = fim - Config.JANELA_MS;

            List<Leitura> recebidas = new ArrayList<>();
            fila.drainTo(recebidas); // Move todas as leituras da fila para a lista.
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

            enviarAoDatacenter(new Lote(zona, inicio, fim, r.validos, r.descartados.size(), c, alerta));
        } catch (Exception e) {
            Log.info(nome, "Erro ao fechar a janela: " + e);
        }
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

    // Envia o lote ao Datacenter por TCP
    private static void enviarAoDatacenter(Lote lote) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(Config.HOST, Config.PORTA_DATACENTER), 1000);
            s.setSoTimeout(2000);
            PrintWriter out = new PrintWriter(s.getOutputStream(), true);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));

            out.println(lote.serializar());
            Log.info(nome, "Lote enviado ao Datacenter -> " + in.readLine());
        } catch (IOException e) {
            Log.info(nome, "Datacenter indisponivel; lote nao entregue (a Fase 2 adiciona "
                    + "a fila de store-and-forward)");
        }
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