package borda;

import comum.Config;
import comum.Leitura;
import comum.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

//Recebe as leituras dos sensores da sua zona, confere o token de cada um no
//Serviço Unificado e rejeita pacotes sem credencial válida.

public class Borda {

    private static String zona;
    private static String nome;

    // Cache de tokens já validados: token -> sensorId. Evita consultar o serviço a cada pacote
    private static final Map<String, String> tokensValidos = new ConcurrentHashMap<>();

    // Última leitura aceita de cada sensor
    private static final Map<String, Leitura> ultimasLeituras = new ConcurrentHashMap<>();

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
        Log.info(nome, "Escutando UDP na porta " + porta);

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

        ultimasLeituras.put(sensorId, leitura);
        Log.info(nome, "Leitura de " + leitura + " | sensores ativos: " + ultimasLeituras.size());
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
}