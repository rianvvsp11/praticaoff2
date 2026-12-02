package auth;

import comum.Config;
import comum.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

//Numa única requisição, valida as credenciais do sensor, emite um token de
//sessão e informa o endereço da Borda responsável pela sua zona.

/**
 *  - AUTH id senha - saída OK: token host:porta | ERRO credencial invalida
 *  - VALIDAR token  - saída OK: sensorId zona    | ERRO token invalido
 *  - TEMPO  - saída OK: x y  -> instantes de recepção e de envio
 *  - ANUNCIAR_LIDER nome host porta - saída OK
 *  - LIDER  - saída OK:  host porta | ERRO sem lider
 */
public class ServicoUnificado {

    private static final String NOME = "Servico Unificado";

    //Credencial cadastrada de um sensor.
    private record Credencial(String senha, String zona) { }

    // Sessão aberta após uma autenticação bem-sucedida.
    private record Sessao(String sensorId, String zona) { }

    // operadores do dashboard: usuário -> senha
    private static final Map<String, String> operadores = new ConcurrentHashMap<>();
    // Sensores autorizados: id -> credencial.
    private static final Map<String, Credencial> usuarios = new ConcurrentHashMap<>();

    // Sessões ativas: token -> sessão. O mapa concorrente é acessado por várias threads. */
    private static final Map<String, Sessao> sessoes = new ConcurrentHashMap<>();

    // Líder atual do Datacenter, no formato "nome host porta"; se ainda nao tem lider é nulo
    private static final AtomicReference<String> lider = new AtomicReference<>();

    public static void main(String[] args) throws IOException {
        operadores.put("defesacivil", "alerta123");
        cadastrarSensores();

        ServerSocket servidor = new ServerSocket(Config.PORTA_AUTH);
        Log.info(NOME, "Ativo na porta " + Config.PORTA_AUTH + " com " + usuarios.size()
                + " sensores cadastrados");

        // Uma thread é criada para cada conexão recebida.
        while (true) {
            Socket cliente = servidor.accept();
            new Thread(() -> atender(cliente)).start();
        }
    }

    // Cadastro dos 10 sensores:
    private static void cadastrarSensores() {
        for (int n = 1; n <= 5; n++) {
            usuarios.put(String.format("Sensor_Norte_%02d", n),
                    new Credencial(String.format("norte%02d", n), Config.NORTE));
            usuarios.put(String.format("Sensor_Sul_%02d", n),
                    new Credencial(String.format("sul%02d", n), Config.SUL));
        }
    }

    //lê um comando, processa e responde
    private static void atender(Socket socket) {
        try (socket;
             BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
             PrintWriter out = new PrintWriter(socket.getOutputStream(), true)) {

            String linha = in.readLine();
            long recebidoEm = System.currentTimeMillis();
            if (linha == null) {
                return;
            }
            out.println(processar(linha, recebidoEm));
        } catch (IOException e) {
            Log.info(NOME, "Erro ao atender conexao: " + e.getMessage());
        }
    }

    private static String processar(String linha, long recebidoEm) {
        String[] p = linha.trim().split("\\s+");
        switch (p[0]) {
            case "AUTH":
                return autenticar(p);
            case "VALIDAR":
                return validar(p);
            case "TEMPO":
                // Instante y: lido imediatamente antes do envio da resposta.
                return "OK " + recebidoEm + " " + System.currentTimeMillis();
            case "ANUNCIAR_LIDER":
                return anunciarLider(p);
            case "LIDER":
                String atual = lider.get();
                return atual == null ? "ERRO sem lider" : "OK " + atual;
            case "LOGIN":
                return login(p);
            default:
                return "ERRO comando invalido";
        } //procede a depender do comando
    }

    //Valida as credenciais e, se corretas, emite o token e o endereço da Borda.
    private static String autenticar(String[] p) {
        if (p.length != 3) {
            return "ERRO formato: AUTH id senha";
        }
        Credencial c = usuarios.get(p[1]);
        if (c == null || !c.senha().equals(p[2])) {
            Log.info(NOME, "AUTH REJEITADO para '" + p[1] + "': credencial invalida");
            return "ERRO credencial invalida";
        }

        String token = UUID.randomUUID().toString();
        sessoes.put(token, new Sessao(p[1], c.zona()));
        String borda = Config.HOST + ":" + Config.portaBorda(c.zona());
        Log.info(NOME, "AUTH OK " + p[1] + " -> zona " + c.zona() + ", Borda " + borda
                + ", token " + token.substring(0, 8) + "...");
        return "OK " + token + " " + borda;
    }

    //Informa a quem pertence o token, para que a Borda possa checar
    private static String validar(String[] p) {
        if (p.length != 2) {
            return "ERRO formato: VALIDAR token";
        }
        Sessao s = sessoes.get(p[1]);
        if (s == null) {
            return "ERRO token invalido";
        }
        return "OK " + s.sensorId() + " " + s.zona();
    }

    //Registra a réplica que passou a ser lider
    private static String anunciarLider(String[] p) {
        if (p.length != 4) {
            return "ERRO formato: ANUNCIAR_LIDER nome host porta";
        }
        try {
            Integer.parseInt(p[3]);
        } catch (NumberFormatException e) {
            return "ERRO porta invalida";
        }
        lider.set(p[1] + " " + p[2] + " " + p[3]);
        Log.info(NOME, "NOVO LIDER do Datacenter: " + p[1] + " (" + p[2] + ":" + p[3] + ")");
        return "OK";
    }
    // login do operador do dashboard: devolve um token de sessão
    private static String login(String[] p) {
        if (p.length != 3) {
            return "ERRO formato: LOGIN usuario senha";
        }
        String senha = operadores.get(p[1]);
        if (senha == null || !senha.equals(p[2])) {
            Log.info(NOME, "LOGIN REJEITADO para '" + p[1] + "'");
            return "ERRO credencial invalida";
        }
        String token = UUID.randomUUID().toString();
        sessoes.put(token, new Sessao(p[1], "OPERADOR"));
        Log.info(NOME, "LOGIN OK operador " + p[1] + ", token " + token.substring(0, 8) + "...");
        return "OK " + token;
    }
}