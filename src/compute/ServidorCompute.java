package compute;

import comum.Config;
import comum.Log;
import comum.Lote;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.Scanner;

/**
 * Réplica do cluster Compute do Datacenter (TCP multithread).
 *
 * Nesta fase, o Server-1 é o líder; a eleição (Fase 4) substituirá essa regra.
 * O líder recebe os lotes das Bordas, persiste-os nos nós de armazenamento por
 * RPC e devolve o ACK à Borda somente quando o quórum de escrita é atingido.
 * As réplicas seguidoras recusam lotes e indicam que não são o líder.
 *
 * Uso: ServidorCompute <1|2|3>
 * Comandos no console: historico | reparar | status
 */
public class ServidorCompute {

    private static int id;
    private static String nome;
    private static volatile boolean lider = false;
    private static ReplicadorStorage replicador;
    private static Eleicao eleicao;

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.out.println("Uso: ServidorCompute <1|2|3>");
            return;
        }
        try {
            id = Integer.parseInt(args[0]);
        } catch (NumberFormatException e) {
            System.out.println("O numero do servidor deve ser inteiro.");
            return;
        }
        if (id < 1 || id > Config.NUM_REPLICAS) {
            System.out.println("O numero do servidor deve estar entre 1 e " + Config.NUM_REPLICAS + ".");
            return;
        }
        nome = "Server-" + id;
        replicador = new ReplicadorStorage(nome);

        ServerSocket servidor;
        try {
            servidor = new ServerSocket(Config.portaCompute(id));
        } catch (IOException e) {
            System.out.println("Nao foi possivel abrir a porta " + Config.portaCompute(id) + ": " + e.getMessage());
            return;
        }
        Log.info(nome, "Escutando TCP na porta " + Config.portaCompute(id));

        // eleição bully define quem é o líder
        eleicao = new Eleicao(id, nome, ServidorCompute::tornarLider, ServidorCompute::deixarLideranca);
        eleicao.iniciar();

        iniciarConsole();

        // Uma thread por conexão recebida.
        while (true) {
            Socket cliente = servidor.accept();
            new Thread(() -> atender(cliente)).start();
        }
    }

    /** Assume a liderança e a anuncia ao Serviço Unificado, que a informa às Bordas. */
    private static void tornarLider() {
        lider = true;
        try (Socket s = new Socket(Config.HOST, Config.PORTA_AUTH)) {
            s.setSoTimeout(2000);
            PrintWriter out = new PrintWriter(s.getOutputStream(), true);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));

            out.println("ANUNCIAR_LIDER " + nome + " " + Config.HOST + " " + Config.portaCompute(id));
            Log.info(nome, "LIDER. Anuncio ao Servico Unificado: " + in.readLine());
        } catch (IOException e) {
            Log.info(nome, "Nao foi possivel anunciar a lideranca: " + e.getMessage());
        }
        // o novo líder confere se os storages estão iguais
        new Thread(() -> Log.info(nome, "reparo apos assumir: " + replicador.reparar()
                + " registro(s) replicado(s)")).start();
    }

    // perdeu a liderança para um servidor mais forte
    private static void deixarLideranca() {
        lider = false;
        Log.info(nome, "deixei a lideranca (um servidor mais forte assumiu)");
    }
    /** Atende uma conexão de uma Borda: lê uma linha e responde. */
    private static void atender(Socket socket) {
        try (socket;
             BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
             PrintWriter out = new PrintWriter(socket.getOutputStream(), true)) {

            socket.setSoTimeout(10000);
            String linha = in.readLine();
            if (linha == null) {
                return;
            }
            out.println(responder(linha));
        }
        catch (IOException e) {
            Log.info(nome, "Erro ao atender conexao: " + e.getMessage());
        }
    }

    // decide o que fazer com a linha recebida
    private static String responder(String linha) {
        if (linha.startsWith("LOTE|")) {
            return tratarLote(linha);
        }
        if (linha.startsWith("CONSULTA ")) {
            return tratarConsulta(linha);
        }
        // ping, eleição e coordenador
        String resposta = eleicao.tratar(linha);
        return resposta != null ? resposta : "ERRO comando invalido";
    }

    // consultas do dashboard: só o líder responde
    private static String tratarConsulta(String linha) {
        if (!lider) {
            return "ERRO nao_lider";
        }
        String tipo = linha.substring("CONSULTA ".length()).trim().toLowerCase();
        List<Lote> historico = replicador.historico("TODAS");
        if (!tipo.equals("estado")) {
            Log.info(nome, "CONSULTA " + tipo + " (" + historico.size() + " registros lidos dos storages)");
        }
        return AnalisesGlobais.responder(tipo, historico, nome);
    }

    /**
     * Trata um lote recebido: persiste-o nos nós de armazenamento (RPC) e confirma
     * à Borda se o quórum de escrita for atingido.
     */
    private static String tratarLote(String linha) {
        if (!lider) {
            Log.info(nome, "Lote recusado: este servidor nao e o lider");
            return "ERRO nao_lider";
        }

        Lote lote;
        try {
            lote = Lote.parse(linha);
        } catch (IllegalArgumentException e) {
            Log.info(nome, "Lote descartado: " + e.getMessage());
            return "ERRO lote_invalido";
        }

        // Atraso entre o timestamp de origem (relógio da Borda) e a chegada ao líder.
        long atraso = System.currentTimeMillis() - lote.fimJanela;
        Log.info(nome, "Lote recebido: " + lote + " | origem " + Log.hora(lote.fimJanela)
                + " | chegou com atraso de " + atraso + " ms");

        int confirmacoes = replicador.persistir(lote);
        if (confirmacoes >= Config.QUORUM_ESCRITA) {
            Log.info(nome, "QUORUM atingido (" + confirmacoes + "/" + Config.NUM_REPLICAS
                    + "): ACK para a Borda-" + lote.zona);
            return "OK ACK " + confirmacoes;
        }
        Log.info(nome, "QUORUM NAO atingido (" + confirmacoes + "/" + Config.NUM_REPLICAS
                + "): lote nao confirmado");
        return "ERRO sem_quorum";
    }

    /** Thread que lê os comandos digitados na janela do servidor. */
    private static void iniciarConsole() {
        Thread console = new Thread(() -> {
            Scanner sc = new Scanner(System.in);
            while (sc.hasNextLine()) {
                String comando = sc.nextLine().trim().toLowerCase();
                switch (comando) {
                    case "historico":
                        imprimirHistorico();
                        break;
                    case "reparar":
                        Log.info(nome, "Reparo concluido: " + replicador.reparar() + " registro(s) replicado(s)");
                        break;
                    case "status":
                        Log.info(nome, (lider ? "LIDER" : "seguidor") + " | lider conhecido: Server-"
                                + eleicao.getLiderId());
                        break;
                    default:
                        Log.info(nome, "Comandos: historico | reparar | status");
                }
            }
        });
        console.setDaemon(true);
        console.start();
    }

    /** Imprime a linha do tempo, ordenada pelo timestamp de origem (não pela hora de chegada). */
    private static void imprimirHistorico() {
        List<Lote> historico = replicador.historico("TODAS");
        Log.info(nome, "HISTORICO ordenado pelo timestamp de origem (" + historico.size() + " registros):");
        for (Lote l : historico) {
            System.out.println("   " + Log.hora(l.fimJanela) + "  " + l.zona + "  validos=" + l.sensoresValidos
                    + " outliers=" + l.outliers + " chuva=" + l.valores[0] + " mm/h  alerta=" + l.alerta);
        }
    }
}