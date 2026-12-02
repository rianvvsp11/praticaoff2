package comum;

import java.io.Serializable;

//Lote consolidado de uma janela de agregação, enviado pela Borda ao Datacenter.
public class Lote implements Serializable {

    private static final long serialVersionUID = 1L;

    public final String zona;
    public final long inicioJanela;
    public final long fimJanela;
    public final int sensoresValidos;
    public final int outliers;
    // Consenso por variável: chuva, vento, pressão, temperatura, umidade, raios e nível do rio. */
    public final double[] valores;
    public final String alerta;

    public Lote(String zona, long inicioJanela, long fimJanela, int sensoresValidos, int outliers,
                double[] valores, String alerta) {
        this.zona = zona;
        this.inicioJanela = inicioJanela;
        this.fimJanela = fimJanela;
        this.sensoresValidos = sensoresValidos;
        this.outliers = outliers;
        this.valores = valores;
        this.alerta = alerta;
    }

    // Converte o lote em uma linha de texto para transmissão
    public String serializar() {
        StringBuilder sb = new StringBuilder("LOTE|" + zona + "|" + inicioJanela + "|" + fimJanela
                + "|" + sensoresValidos + "|" + outliers);
        for (double v : valores) {
            sb.append('|').append(v);
        }
        sb.append('|').append(alerta);
        return sb.toString();
    }
    // Reconstrói o lote a partir da linha recebida.
    public static Lote parse(String linha) {
        String[] p = linha.split("\\|");
        if (p.length != 14 || !p[0].equals("LOTE")) {
            throw new IllegalArgumentException("lote malformado");
        }
        try {
            double[] v = new double[7];
            for (int i = 0; i < 7; i++) {
                v[i] = Double.parseDouble(p[6 + i]);
            }
            return new Lote(p[1], Long.parseLong(p[2]), Long.parseLong(p[3]),
                    Integer.parseInt(p[4]), Integer.parseInt(p[5]), v, p[13]);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("valor numerico invalido", e);
        }
    }

    @Override
    public String toString() {
        return "Lote[" + zona + ", validos=" + sensoresValidos + ", outliers=" + outliers
                + ", chuva=" + valores[0] + ", vento=" + valores[1] + ", pressao=" + valores[2]
                + ", alerta=" + alerta + "]";
    }
}