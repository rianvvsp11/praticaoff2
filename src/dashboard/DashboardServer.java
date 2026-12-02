package dashboard;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import comum.Config;
import comum.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

// dashboard da defesa civil: servidor http que serve a página e consulta o líder do datacenter
// o login é feito no serviço unificado e, se o líder cair, ele descobre o novo sozinho
public class DashboardServer {

    private static final String NOME = "Dashboard";

    // líder do datacenter conhecido (nome e host:porta)
    private static volatile String liderNome = null;
    private static volatile String liderEndereco = null;
    private static volatile String ultimoLider = null;
    private static volatile boolean conectado = true;

    // eventos vistos pelo dashboard (queda de líder, reconexão)
    private static final List<String> eventos = new CopyOnWriteArrayList<>();

    public static void main(String[] args) throws IOException {
        HttpServer servidor = HttpServer.create(new InetSocketAddress(Config.PORTA_DASHBOARD), 0);
        servidor.createContext("/", DashboardServer::pagina);
        servidor.createContext("/api/login", DashboardServer::login);
        servidor.createContext("/api/consulta", DashboardServer::consulta);
        servidor.setExecutor(Executors.newFixedThreadPool(6));
        servidor.start();
        Log.info(NOME, "no ar em http://localhost:" + Config.PORTA_DASHBOARD);
        descobrirLider();
    }

    // entrega a página web
    private static void pagina(HttpExchange ex) throws IOException {
        if (!ex.getRequestURI().getPath().equals("/")) {
            responder(ex, 404, "text/plain", "nao encontrado");
            return;
        }
        Path arquivo = Paths.get("web", "index.html");
        if (!Files.exists(arquivo)) {
            responder(ex, 500, "text/plain", "arquivo web/index.html nao encontrado");
            return;
        }
        responder(ex, 200, "text/html", new String(Files.readAllBytes(arquivo), StandardCharsets.UTF_8));
    }

    // login do operador: quem valida é o serviço unificado
    private static void login(HttpExchange ex) throws IOException {
        String corpo = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, String> p = parametros(corpo);
        String usuario = p.getOrDefault("usuario", "");
        String senha = p.getOrDefault("senha", "");

        if (usuario.isBlank() || senha.isBlank() || usuario.contains(" ") || senha.contains(" ")) {
            responder(ex, 200, "application/json", "{\"ok\":false,\"erro\":\"usuario e senha invalidos\"}");
            return;
        }
        String r = consultarServico("LOGIN " + usuario + " " + senha);
        if (r != null && r.startsWith("OK")) {
            Log.info(NOME, "operador '" + usuario + "' autenticado");
            responder(ex, 200, "application/json", "{\"ok\":true,\"token\":" + aspas(r.split("\\s+")[1]) + "}");
        } else {
            Log.info(NOME, "login recusado para '" + usuario + "'");
            responder(ex, 200, "application/json", "{\"ok\":false,\"erro\":\"credencial invalida\"}");
        }
    }

    // consulta ao líder do datacenter (estado, alagamento, saude...)
    private static void consulta(HttpExchange ex) throws IOException {
        Map<String, String> p = parametros(ex.getRequestURI().getRawQuery());
        if (!tokenValido(p.get("token"))) {
            responder(ex, 401, "application/json", "{\"ok\":false,\"erro\":\"nao autenticado\"}");
            return;
        }
        String tipo = p.getOrDefault("tipo", "estado");
        if (!tipo.matches("[a-z]+")) {
            responder(ex, 400, "application/json", "{\"ok\":false,\"erro\":\"consulta invalida\"}");
            return;
        }

        String dados = consultarLider(tipo);
        if (dados == null) {
            responder(ex, 200, "application/json",
                    "{\"ok\":false,\"reconectando\":true,\"eventosDashboard\":" + eventosJson() + "}");
            return;
        }
        responder(ex, 200, "application/json", "{\"ok\":true,\"lider\":" + aspas(liderNome)
                + ",\"eventosDashboard\":" + eventosJson() + ",\"dados\":" + dados + "}");
    }

    // consulta o líder; se ele caiu, redescobre e tenta de novo (failover)
    private static String consultarLider(String tipo) {
        for (int tentativa = 1; tentativa <= 3; tentativa++) {
            String endereco = liderEndereco != null ? liderEndereco : descobrirLider();
            if (endereco == null) {
                dormir(1000);
                continue;
            }
            String[] e = endereco.split(":");
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(e[0], Integer.parseInt(e[1])), 1000);
                s.setSoTimeout(5000);
                PrintWriter out = new PrintWriter(s.getOutputStream(), true);
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));

                out.println("CONSULTA " + tipo);
                String resposta = in.readLine();
                if (resposta != null && resposta.startsWith("{")) {
                    if (!liderNome.equals(ultimoLider)) {
                        registrar("conectado ao " + liderNome + " (lider)");
                        ultimoLider = liderNome;
                    }
                    conectado = true;
                    return resposta;
                }
            } catch (IOException ex) {
                // cai no tratamento de falha logo abaixo
            }
            if (conectado) {
                conectado = false;
                registrar("conexao com " + liderNome + " perdida: reconectando");
            }
            liderEndereco = null;
            dormir(1000);
        }
        return null;
    }

    // pergunta ao serviço unificado quem é o líder (devolve host:porta ou null)
    private static String descobrirLider() {
        String r = consultarServico("LIDER");
        if (r == null || !r.startsWith("OK")) {
            return null;
        }
        String[] p = r.split("\\s+"); // OK nome host porta
        String endereco = p[2] + ":" + p[3];
        liderNome = p[1];
        liderEndereco = endereco;
        return endereco;
    }

    private static boolean tokenValido(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        String r = consultarServico("VALIDAR " + token);
        return r != null && r.startsWith("OK") && r.endsWith("OPERADOR");
    }

    // manda uma linha ao serviço unificado e devolve a resposta (null se falhar)
    private static String consultarServico(String mensagem) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(Config.HOST, Config.PORTA_AUTH), 1000);
            s.setSoTimeout(2000);
            PrintWriter out = new PrintWriter(s.getOutputStream(), true);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));
            out.println(mensagem);
            return in.readLine();
        } catch (IOException e) {
            return null;
        }
    }
    
    private static void registrar(String texto) {
        Log.info(NOME, texto);
        eventos.add(Log.hora(System.currentTimeMillis()) + " " + texto);
        while (eventos.size() > 15) {
            eventos.remove(0);
        }
    }

    // eventos do mais recente para o mais antigo
    private static String eventosJson() {
        List<String> copia = new ArrayList<>(eventos);
        StringBuilder sb = new StringBuilder("[");
        for (int i = copia.size() - 1; i >= 0; i--) {
            if (i < copia.size() - 1) {
                sb.append(',');
            }
            sb.append(aspas(copia.get(i)));
        }
        return sb.append(']').toString();
    }

    private static String aspas(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    // lê parâmetros no formato a=1&b=2
    private static Map<String, String> parametros(String texto) {
        Map<String, String> m = new HashMap<>();
        if (texto == null || texto.isEmpty()) {
            return m;
        }
        for (String par : texto.split("&")) {
            String[] kv = par.split("=", 2);
            m.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8),
                    kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
        }
        return m;
    }

    private static void responder(HttpExchange ex, int codigo, String tipo, String corpo) throws IOException {
        byte[] bytes = corpo.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", tipo + "; charset=utf-8");
        ex.sendResponseHeaders(codigo, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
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