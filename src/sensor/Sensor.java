package sensor;

import comum.Config;
import comum.Leitura;
import comum.Log;
import comum.Relogio;
import comum.SincronizadorTempo;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.Socket;
import java.util.Random;
import java.util.Scanner;

//Fluxo: autentica-se no Serviço Unificado e vai receber token e endereço da
//borda da sua zona e passa a enviar leituras
//uso: Sensor <Norte|Sul> <numero> [senha]

public class Sensor {
    // Relógio físico do sensor
    private static final Relogio relogio = new Relogio();
    //Modos de operação do sensor
    private enum Modo { NORMAL, BIZANTINO, TEMPESTADE, DESCONECTADO }

    //Modo corrente
    private static volatile Modo modo = Modo.NORMAL;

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
        // Sincroniza o relógio, para que as leituras sejam precisos.
        try {
            SincronizadorTempo.sincronizar(id, relogio);
        } catch (IOException e) {
            Log.info(id, "Sincronizacao de relogio falhou: " + e.getMessage());
        }
        Log.info(id, "Comandos: normal | bizantino | tempestade | desconectar");

        iniciarConsole(id);

        // e então, envio de leituras por UDP.
        try (DatagramSocket socket = new DatagramSocket()) {
            while (true) {
                if (modo == Modo.DESCONECTADO) {
                    Thread.sleep(500); //Sensor desligado
                    continue;
                }
                Leitura leitura = gerarLeitura(id, zona);
                byte[] dados = leitura.serializar(token).getBytes();
                socket.send(new DatagramPacket(dados, dados.length, hostBorda, portaBorda));
                Log.info(id, "Enviei [" + modo + "] " + leitura);
                Thread.sleep(Config.INTERVALO_MIN_MS + random.nextInt(Config.INTERVALO_VAR_MS + 1));
            }
        }
    }

    //Thread vai ler comandos digitados na janela do sensor e altera o modo de operação
    private static void iniciarConsole(String id) {
        Thread console = new Thread(() -> {
            Scanner sc = new Scanner(System.in);
            while (sc.hasNextLine()) {
                String comando = sc.nextLine().trim().toLowerCase();
                switch (comando) {
                    case "normal":
                    case "conectar":
                        modo = Modo.NORMAL;
                        break;
                    case "bizantino":
                        modo = Modo.BIZANTINO;
                        break;
                    case "tempestade":
                        modo = Modo.TEMPESTADE;
                        break;
                    case "desconectar":
                        modo = Modo.DESCONECTADO;
                        break;
                    default:
                        Log.info(id, "Comando desconhecido. Use: normal | bizantino | tempestade | desconectar");
                        continue;
                }
                Log.info(id, "Modo alterado para " + modo);
            }
        });
        console.setDaemon(true);
        console.start();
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
        double chuva = arredondar(1 + random.nextDouble() * 2);        // normal: 1 a 3 mm/h
        double vento = arredondar(10 + random.nextDouble() * 10);      // normal: 10 a 20 km/h
        double pressao = arredondar(1012 + random.nextDouble() * 6);   // normal: 1012 a 1018 hPa
        double rio = arredondar(115 + random.nextDouble() * 10);       // nível do rio: sobe junto com a tempestade

        if (modo == Modo.BIZANTINO) {
            chuva = 600;   // valores absurdos, como no CT-02
            vento = 850;
        } else if (modo == Modo.TEMPESTADE) {
            chuva = arredondar(62 + random.nextDouble() * 8);          // 62 a 70 mm/h
            vento = arredondar(45 + random.nextDouble() * 10);         // 45 a 55 km/h
            pressao = arredondar(1008 + random.nextDouble() * 4);      // 1008 a 1012 hPa
            rio = arredondar(210 + random.nextDouble() * 20);
        }

        return new Leitura(id, zona, System.currentTimeMillis(), chuva, vento, pressao,
                arredondar(25 + random.nextDouble() * 4),              // temperatura: 25 a 29 °C
                arredondar(65 + random.nextDouble() * 10),             // umidade: 65 a 75 %
                0,                                                     // raios por minuto
                arredondar(rio));           // nível do rio: 115 a 125 cm
    }

//facilitando
    private static double arredondar(double valor) {
        return Math.round(valor * 10) / 10.0;
    }
}