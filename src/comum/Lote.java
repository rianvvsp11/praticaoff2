package comum;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

// lote consolidado de uma janela, enviado pela borda ao datacenter
public class Lote implements Serializable {

    private static final long serialVersionUID = 2L;

    public final String zona;
    public final long inicioJanela;
    public final long fimJanela;
    public final int sensoresValidos;
    public final int outliers;
    // consenso: chuva, vento, pressão, temperatura, umidade, raios e rio
    public final double[] valores;
    public final String alerta;
    // sensores que enviaram leituras na janela, separados por vírgula
    public final String ativos;
    // sensores descartados pela votação ("-" se nenhum)
    public final String descartados;

    // usado pela borda
    public Lote(String zona, long inicioJanela, long fimJanela, int sensoresValidos, int outliers,
                double[] valores, String alerta, Collection<String> ativos, Collection<String> descartados) {
        this(zona, inicioJanela, fimJanela, sensoresValidos, outliers, valores, alerta,
                juntar(ativos), juntar(descartados));
    }

    // usado pelo parse
    private Lote(String zona, long inicioJanela, long fimJanela, int sensoresValidos, int outliers,
                 double[] valores, String alerta, String ativos, String descartados) {
        this.zona = zona;
        this.inicioJanela = inicioJanela;
        this.fimJanela = fimJanela;
        this.sensoresValidos = sensoresValidos;
        this.outliers = outliers;
        this.valores = valores;
        this.alerta = alerta;
        this.ativos = ativos;
        this.descartados = descartados;
    }

    private static String juntar(Collection<String> c) {
        return c.isEmpty() ? "-" : String.join(",", c);
    }

    private static List<String> separar(String texto) {
        if (texto.equals("-")) {
            return new ArrayList<>();
        }
        return new ArrayList<>(Arrays.asList(texto.split(",")));
    }

    public List<String> listaAtivos() {
        return separar(ativos);
    }

    public List<String> listaDescartados() {
        return separar(descartados);
    }

    // Converte o lote em uma linha de texto para transmissão
    public String serializar() {
        StringBuilder sb = new StringBuilder("LOTE|" + zona + "|" + inicioJanela + "|" + fimJanela
                + "|" + sensoresValidos + "|" + outliers);
        for (double v : valores) {
            sb.append('|').append(v);
        }
        sb.append('|').append(alerta).append('|').append(ativos).append('|').append(descartados);
        return sb.toString();
    }

    // Reconstrói o lote a partir da linha recebida.
    public static Lote parse(String linha) {
        String[] p = linha.split("\\|");
        if (p.length != 16 || !p[0].equals("LOTE")) {
            throw new IllegalArgumentException("lote malformado");
        }
        try {
            double[] v = new double[7];
            for (int i = 0; i < 7; i++) {
                v[i] = Double.parseDouble(p[6 + i]);
            }
            return new Lote(p[1], Long.parseLong(p[2]), Long.parseLong(p[3]), Integer.parseInt(p[4]),
                    Integer.parseInt(p[5]), v, p[13], p[14], p[15]);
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