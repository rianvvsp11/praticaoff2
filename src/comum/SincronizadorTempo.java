package comum;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;

//sincronização de relógio, com base no serviço unificado
//a = cliente lê o relógio e envia a mensagem 1
//x = servidor recebe a mensagem 1 e lê o relógio
//y = servidor envia a mensagem 2 (com x e y) e lê o relógio
//b = cliente recebe a mensagem 2 e lê o relógio

public final class SincronizadorTempo {

    private SincronizadorTempo() { }
    //executa uma rodada de sincronização e corrige o relógio informado.
    public static long sincronizar(String quem, Relogio relogio) throws IOException {
        try (Socket s = new Socket(Config.HOST, Config.PORTA_AUTH)) {
            s.setSoTimeout(3000);
            PrintWriter out = new PrintWriter(s.getOutputStream(), true);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));

            long a = relogio.agora();            //msg 1 enviada
            out.println("TEMPO");
            String resposta = in.readLine();     //msg 2 recebida
            long b = relogio.agora();

            if (resposta == null || !resposta.startsWith("OK")) {
                throw new IOException("resposta invalida do servico de tempo: " + resposta);
            }
            String[] p = resposta.split("\\s+");
            long x = Long.parseLong(p[1]);
            long y = Long.parseLong(p[2]);

            long atraso = (b - a) - (y - x);
            long deslocamento = ((x - a) + (y - b)) / 2;
            relogio.ajustar(deslocamento);

            Log.info(quem, "SINCRONIZACAO (NTP simplificado): a=" + Log.hora(a) + " x=" + Log.hora(x)
                    + " y=" + Log.hora(y) + " b=" + Log.hora(b) + " | atraso=" + atraso
                    + " ms | deslocamento=" + deslocamento + " ms | relogio ajustado para " + Log.hora(relogio.agora()));
            return deslocamento;
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            throw new IOException("resposta malformada do servico de tempo", e);
        }
    }
}