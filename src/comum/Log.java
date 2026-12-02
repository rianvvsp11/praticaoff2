package comum;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.Instant;
import java.time.ZoneId;


//registro dos eventos de forma padronizada
public final class Log {

    private static final DateTimeFormatter FORMATO = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private Log() { }

    //linha no formato hora/origem
    public static void info(String origem, String texto) {
        System.out.println("[" + LocalTime.now().format(FORMATO) + "] [" + origem + "] " + texto);
    }
    //converte um framing em milissegundos
    public static String hora(long milissegundos) {
        return LocalTime.ofInstant(Instant.ofEpochMilli(milissegundos), ZoneId.systemDefault()).format(FORMATO);
    }
}