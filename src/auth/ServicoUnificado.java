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


//Numa única requisição, valida as credenciais do sensor, emite um token de
//sessão e informa o endereço da Borda responsável pela sua zona.

public class ServicoUnificado {

    private static final String NOME = "Servico Unificado";

    //Credencial cadastrada de um sensor.
    private record Credencial(String senha, String zona) { }

    // Sessão aberta após uma autenticação bem-sucedida.
    private record Sessao(String sensorId, String zona) { }

    // Sensores autorizados: id -> credencial.
    private static final Map<String, Credencial> usuarios = new ConcurrentHashMap<>();

    // Sessões ativas: token -> sessão. O mapa concorrente é acessado por várias threads. */
    private static final Map<String, Sessao> sessoes = new ConcurrentHashMap<>();

    public static void main(String[] args) throws IOException {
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

    //Atende uma conexão: lê um comando, processa e responde
    private static void atender(Socket socket) {
        try (socket;
             BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
             PrintWriter out = new PrintWriter(socket.getOutputStream(), true)) {

            String linha = in.readLine();
            if (linha == null) {
                return;
            }
            out.println(processar(linha));
        } catch (IOException e) {
            Log.info(NOME, "Erro ao atender conexao: " + e.getMessage());
        }
    }

    private static String processar(String linha) {
        String[] p = linha.trim().split("\\s+");
        switch (p[0]) {
            case "AUTH":
                return autenticar(p);
            case "VALIDAR":
                return validar(p);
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
}