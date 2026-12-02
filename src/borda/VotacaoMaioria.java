package borda;

import comum.Leitura;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

// Votação por maioria entre os sensores de uma zona (redundância passiva).
//Para cada variável, cada sensor "vota" em quantos sensores concordam com ele,
//isto é, têm valor dentro de uma tolerância. O maior grupo define o consenso,
//desde que tenha a maioria dos sensores. Sensores fora desse grupo, em qualquer
//variável, são descartados como outliers (falha bizantina isolada).

public final class VotacaoMaioria {

    private VotacaoMaioria() { }

    public static final String[] VARIAVEIS =
            {"chuva", "vento", "pressao", "temperatura", "umidade", "raios", "rio"};
    //tolerancias para parametrizar cada variavel
    private static final double[] TOLERANCIA = {20, 30, 15, 10, 30, 30, 60};

    public static final class Resultado {
        public boolean haMaioria;
        public String semMaioriaEm;
        public final Set<String> descartados = new TreeSet<>(); //outlier
        public double[] consenso; //media dos sensores nao descartados
        public int validos;
    }

    // Converte uma leitura no vetor de valores, segue a ordem predefinida
    public static double[] valores(Leitura l) {
        return new double[]{l.precipitacao, l.vento, l.pressao, l.temperatura, l.umidade, l.raios,
                l.nivelRio};
    }

    //momento da votação
    public static Resultado votar(Map<String, Leitura> porSensor) {
        Resultado r = new Resultado();
        List<String> ids = new ArrayList<>(porSensor.keySet());
        int n = ids.size();
        int maioria = n / 2 + 1;

        double[][] v = new double[n][];
        for (int i = 0; i < n; i++) {
            v[i] = valores(porSensor.get(ids.get(i)));
        }

        // Passo 1: voto por variável. Marca como descartado quem destoa do maior grupo.
        boolean[] descartado = new boolean[n];
        for (int k = 0; k < VARIAVEIS.length; k++) {
            int centro = -1;
            int maiorApoio = 0;
            for (int i = 0; i < n; i++) {
                int apoio = 0;
                for (int j = 0; j < n; j++) {
                    if (Math.abs(v[i][k] - v[j][k]) <= TOLERANCIA[k]) {
                        apoio++;
                    }
                }
                if (apoio > maiorApoio) {
                    maiorApoio = apoio;
                    centro = i;
                }
            }
            if (maiorApoio < maioria) {
                r.semMaioriaEm = VARIAVEIS[k];
                return r; // siutação sem maioria formada
            }
            for (int j = 0; j < n; j++) {
                if (Math.abs(v[j][k] - v[centro][k]) > TOLERANCIA[k]) {
                    descartado[j] = true;
                }
            }
        }

        // Passo 2: consenso = média dos sensores que não foram descartados.
        double[] soma = new double[VARIAVEIS.length];
        int validos = 0;
        for (int i = 0; i < n; i++) {
            if (descartado[i]) {
                r.descartados.add(ids.get(i));
                continue;
            }
            validos++;
            for (int k = 0; k < VARIAVEIS.length; k++) {
                soma[k] += v[i][k];
            }
        }
        if (validos < maioria) {
            r.semMaioriaEm = "(sensores validos)";
            return r;
        }

        r.consenso = new double[VARIAVEIS.length];
        for (int k = 0; k < VARIAVEIS.length; k++) {
            r.consenso[k] = Math.round(soma[k] / validos * 10) / 10.0;
        }
        r.validos = validos;
        r.haMaioria = true;
        return r;
    }
}