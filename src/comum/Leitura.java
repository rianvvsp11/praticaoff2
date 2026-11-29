package comum;

import java.io.Serializable;

//Leitura meteorológica de um sensor.
// token|sensorId|zona|timestamp|chuva|vento|pressao|temperatura|umidade|raios|rio

public class Leitura implements Serializable {

    private static final long serialVersionUID = 1L;

    public final String sensorId;
    public final String zona;
    public final long timestamp;       // Hora do relógio do sensor
    public final double precipitacao;  // mm/h
    public final double vento;         // km/h
    public final double pressao;       // hPa
    public final double temperatura;   // °C
    public final double umidade;       // %
    public final double raios;         // raios/min
    public final double nivelRio;      // cm

    public Leitura(String sensorId, String zona, long timestamp, double precipitacao, double vento,
                   double pressao, double temperatura, double umidade, double raios, double nivelRio) {
        this.sensorId = sensorId;
        this.zona = zona;
        this.timestamp = timestamp;
        this.precipitacao = precipitacao;
        this.vento = vento;
        this.pressao = pressao;
        this.temperatura = temperatura;
        this.umidade = umidade;
        this.raios = raios;
        this.nivelRio = nivelRio;
    }


    public String serializar(String token) {
        return "LEITURA|" + token + "|" + sensorId + "|" + zona + "|" + timestamp + "|" + precipitacao
                + "|" + vento + "|" + pressao + "|" + temperatura + "|" + umidade + "|" + raios
                + "|" + nivelRio;
    }

    public static Leitura parse(String[] p) {
        if (p.length != 12 || !p[0].equals("LEITURA")) {
            throw new IllegalArgumentException("formato de pacote invalido");
        }
        try {
            return new Leitura(p[2], p[3], Long.parseLong(p[4]), Double.parseDouble(p[5]),
                    Double.parseDouble(p[6]), Double.parseDouble(p[7]), Double.parseDouble(p[8]),
                    Double.parseDouble(p[9]), Double.parseDouble(p[10]), Double.parseDouble(p[11]));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("valor numerico invalido", e);
        }
    }

    @Override
    public String toString() {
        return sensorId + " [chuva=" + precipitacao + " mm/h, vento=" + vento + " km/h, pressao="
                + pressao + " hPa]";
    }
}