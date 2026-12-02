package compute;

import comum.Config;
import comum.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;

// eleição de líder pelo algoritmo do valentão
//quem tem número menor vence, então server 1
public class Eleicao {

    private final int id;
    private final String nome;
    // chamado quando este servidor vira líder
    private final Runnable aoAssumir;
    // chamado quando este servidor perde a liderança
    private final Runnable aoPerder;

    // líder conhecido (-1 = desconhecido)
    private volatile int liderId = -1;
    private volatile boolean emEleicao = false;
    private int falhas = 0;

    public Eleicao(int id, String nome, Runnable aoAssumir, Runnable aoPerder) {
        this.id = id;
        this.nome = nome;
        this.aoAssumir = aoAssumir;
        this.aoPerder = aoPerder;
    }

    public int getLiderId() {
        return liderId;
    }

    // sobe a primeira eleição e o monitor do líder
    public void iniciar() {
        new Thread(() -> {
            // espera os outros servidores subirem
            dormir(2000);
            eleger();
        }).start();

        Thread monitor = new Thread(this::monitorar);
        monitor.setDaemon(true);
        monitor.start();
    }

    // a cada segundo pergunta ao líder se ele está vivo :|
    private void monitorar() {
        while (true) {
            dormir(Config.HEARTBEAT_MS);
            int lider = liderId;
            if (lider == -1 || lider == id || emEleicao) {
                falhas = 0;
                continue;
            }
            if ("OK PONG".equals(enviar(lider, "PING"))) {
                falhas = 0;
            } else {
                falhas++;
                Log.info(nome, "heartbeat: Server-" + lider + " nao respondeu (" + falhas + "/"
                        + Config.FALHAS_HEARTBEAT + ")");
                if (falhas >= Config.FALHAS_HEARTBEAT) {
                    falhas = 0;
                    Log.info(nome, "LIDER CAIDO: Server-" + lider + " (timeout de heartbeat). Iniciando eleicao");
                    eleger();
                }
            }
        }
    }

    // algoritmo do valentão
    private void eleger() {
        synchronized (this) {
            if (emEleicao) {
                return;
            }
            emEleicao = true;
        }
        try {
            liderId = -1;
            while (true) {
                Log.info(nome, "ELEICAO: consultando os servidores mais fortes");
                boolean maisForteVivo = false;
                // mais fortes = números menores
                for (int j = 1; j < id; j++) {
                    if ("OK".equals(enviar(j, "ELEICAO " + id))) {
                        Log.info(nome, "Server-" + j + " respondeu OK (e mais forte): saio da disputa");
                        maisForteVivo = true;
                    }
                }
                if (!maisForteVivo) {
                    assumir();
                    return;
                }
                // espera o anúncio do vencedor
                long limite = System.currentTimeMillis() + 4000;
                while (System.currentTimeMillis() < limite && liderId == -1) {
                    dormir(200);
                }
                if (liderId != -1) {
                    return;
                }
                Log.info(nome, "ninguem anunciou a lideranca: nova rodada");
            }
        } finally {
            emEleicao = false;
        }
    }

    // eleição feita e tem-se o vecendor, que é anunciado para todos e avisa o servidor
    private void assumir() {
        liderId = id;
        Log.info(nome, "VENCI a eleicao: " + nome + " e o novo LIDER");
        for (int j = 1; j <= Config.NUM_REPLICAS; j++) {
            if (j != id) {
                enviar(j, "COORDENADOR " + id);
            }
        }
        aoAssumir.run();
    }

    // mensagens entre servidores: PING, ELEICAO n, COORDENADOR n
    public String tratar(String linha) {
        String[] p = linha.trim().split("\\s+");

        if (p[0].equals("PING")) {
            return "OK PONG";
        }
        if (!p[0].equals("ELEICAO") && !p[0].equals("COORDENADOR")) {
            return null;
        }
        int k;
        try {
            k = Integer.parseInt(p[1]);
        } catch (RuntimeException e) {
            return "ERRO formato";
        }

        if (p[0].equals("ELEICAO")) {
            // um servidor mais fraco pediu eleição: respondo e disputo no lugar dele
            Log.info(nome, "recebi ELEICAO de Server-" + k + ": respondo OK e assumo a disputa");
            new Thread(this::eleger).start();
            return "OK";
        }

        // COORDENADOR
        if (k > id) {
            // quem se anunciou é mais fraco que eu: disputo
            Log.info(nome, "Server-" + k + " se anunciou lider, mas eu sou mais forte: nova eleicao");
            new Thread(this::eleger).start();
            return "OK";
        }
        if (liderId == id) {
            // eu era o líder
            aoPerder.run();
        }
        liderId = k;
        Log.info(nome, "Server-" + k + " e o lider");
        return "OK";
    }

    // manda uma linha para outro servidor do compute e devolve a resposta (null se falhar)
    private String enviar(int destino, String mensagem) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(Config.HOST, Config.portaCompute(destino)), 500);
            s.setSoTimeout(1000);
            PrintWriter out = new PrintWriter(s.getOutputStream(), true);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));
            out.println(mensagem);
            return in.readLine();
        } catch (IOException e) {
            return null;
        }
    }

    private static void dormir(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}