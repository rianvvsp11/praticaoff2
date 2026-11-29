package sensor;

import comum.Config;
import comum.Leitura;
import comum.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.Socket;
import java.util.Random;


//Fluxo: autentica-se no Serviço Unificado e vai receber token e endereço da
//borda da sua zona e passa a enviar leituras
//uso: Sensor <Norte|Sul> <numero> [senha]

public class Sensor {

    private static final Random random = new Random();

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.out.println("Uso: Sensor <Norte|Sul> <numero> [senha]");
            return;
        }

        // facilita em relação a maiusculas ou minusculas
        String zonaNome = args[0].substring(0, 1).toUpperCase() + args[0].substring(1).toLowerCase();
        if (!zonaNome.equals("Norte") && !zonaNome.equals("Sul")) {
            System.out.println("A zona deve ser Norte ou Sul.");
            return;
        }
        int numero;
        try {
            numero = Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            System.out.println("O numero do sensor deve ser inteiro.");
            return;
        } //regras de funcionamento basico

        String id = String.format("Sensor_%s_%02d", zonaNome, numero);
        String senha = args.length > 2 ? args[2] : zonaNome.toLowerCase() + String.format("%02d", numero);
        String zona = zonaNome.toUpperCase();

        // autenticação e descoberta da Borda.
        String[] sessao = autenticar(id, senha);
        if (sessao == null) {
            return; // caso indisponivel ou tenha sido rejeitado, o sensor não opera.
        }
        String token = sessao[0];
        String[] endereco = sessao[1].split(":");
        InetAddress hostBorda = InetAddress.getByName(endereco[0]);
        int portaBorda = Integer.parseInt(endereco[1]);
        Log.info(id, "Autenticado. Enviando leituras para a Borda " + sessao[1]);

        // e então, envio de leituras por UDP.
        try (DatagramSocket socket = new DatagramSocket()) {
            while (true) {
                Leitura leitura = gerarLeitura(id, zona);
                byte[] dados = leitura.serializar(token).getBytes();
                socket.send(new DatagramPacket(dados, dados.length, hostBorda, portaBorda));
                Log.info(id, "Enviei " + leitura);
                Thread.sleep(Config.INTERVALO_MIN_MS + random.nextInt(Config.INTERVALO_VAR_MS + 1));
            }
        }
    }

     //Autentica o sensor no Serviço Unificado.
    private static String[] autenticar(String id, String senha) {
        try (Socket s = new Socket(Config.HOST, Config.PORTA_AUTH)) {
            s.setSoTimeout(3000);
            PrintWriter out = new PrintWriter(s.getOutputStream(), true);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));

            out.println("AUTH " + id + " " + senha);
            String resposta = in.readLine();
            if (resposta != null && resposta.startsWith("OK")) {
                String[] p = resposta.split("\\s+");
                return new String[]{p[1], p[2]};
            }
            Log.info(id, "Autenticacao rejeitada: " + resposta);
        } catch (IOException e) {
            Log.info(id, "Servico unificado indisponivel: " + e.getMessage());
        }
        return null;
    }

    //Gera uma leitura dentro das faixas normais de cada variável
    private static Leitura gerarLeitura(String id, String zona) {
        return new Leitura(id, zona, System.currentTimeMillis(),
                arredondar(1 + random.nextDouble() * 2),      // chuva: 1 a 3 mm/h
                arredondar(10 + random.nextDouble() * 10),    // vento: 10 a 20 km/h
                arredondar(1012 + random.nextDouble() * 6),   // pressão: 1012 a 1018 hPa
                arredondar(25 + random.nextDouble() * 4),     // temperatura: 25 a 29 °C
                arredondar(65 + random.nextDouble() * 10),    // umidade: 65 a 75 %
                0,                                            // raios por minuto
                arredondar(115 + random.nextDouble() * 10));  // nível do rio: 115 a 125 cm
    }

    private static double arredondar(double valor) {
        return Math.round(valor * 10) / 10.0;
    }
}