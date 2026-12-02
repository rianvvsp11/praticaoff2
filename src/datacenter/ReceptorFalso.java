package datacenter;

import comum.Config;
import comum.Log;
import comum.Lote;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;

 //Existe apenas para testar as Bordas antes de o Datacenter real ser feito
 //será trocado, esquecido...

public class ReceptorFalso {

    private static final String NOME = "Datacenter (falso)";

    public static void main(String[] args) throws IOException {
        ServerSocket servidor = new ServerSocket(Config.PORTA_DATACENTER);
        Log.info(NOME, "Escutando na porta " + Config.PORTA_DATACENTER);

        // Uma thread por conexão recebida.
        while (true) {
            Socket cliente = servidor.accept();
            new Thread(() -> atender(cliente)).start();
        }
    }

    //Lê um lote, o registra no log e confirma o recebimento
    private static void atender(Socket socket) {
        try (socket;
             BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
             PrintWriter out = new PrintWriter(socket.getOutputStream(), true)) {

            String linha = in.readLine();
            if (linha == null) {
                return;
            }
            Log.info(NOME, "Recebi " + Lote.parse(linha));
            out.println("OK ACK");
        } catch (IllegalArgumentException e) {
            Log.info(NOME, "Lote descartado: " + e.getMessage());
        } catch (IOException e) {
            Log.info(NOME, "Erro ao atender conexao: " + e.getMessage());
        }
    }
}