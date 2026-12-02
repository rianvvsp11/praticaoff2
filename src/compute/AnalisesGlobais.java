package compute;

import comum.Config;
import comum.Log;
import comum.Lote;

import java.util.ArrayList;
import java.util.List;

// as análises globais do datacenter, calculadas sobre o histórico dos storages
public final class AnalisesGlobais {

    private AnalisesGlobais() { }

    private static final String[] ZONAS = {"NORTE", "SUL"};

    // monta a resposta da consulta pedida
    public static String responder(String tipo, List<Lote> historico, String lider) {
        switch (tipo) {
            case "estado":     return estado(historico, lider);
            case "alagamento": return alagamento(historico);
            case "saude":      return saude(historico);
            default:           return "{\"erro\":\"consulta desconhecida\"}";
        }
    }

    // lotes de uma zona (o histórico já vem ordenado pelo timestamp de origem)
    private static List<Lote> daZona(List<Lote> historico, String zona) {
        List<Lote> r = new ArrayList<>();
        for (Lote l : historico) {
            if (l.zona.equals(zona)) {
                r.add(l);
            }
        }
        return r;
    }

    private static double arredondar(double v) {
        return Math.round(v * 10) / 10.0;
    }

    private static String aspas(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String vazio(String zona) {
        return "{\"zona\":" + aspas(zona) + ",\"semDados\":true}";
    }

    // ---------- estado geral (usado pelo painel) ----------

    private static String estado(List<Lote> h, String lider) {
        StringBuilder sb = new StringBuilder("{\"lider\":" + aspas(lider) + ",\"registros\":" + h.size()
                + ",\"zonas\":[");
        for (int z = 0; z < ZONAS.length; z++) {
            List<Lote> lotes = daZona(h, ZONAS[z]);
            if (z > 0) {
                sb.append(',');
            }
            if (lotes.isEmpty()) {
                sb.append("{\"zona\":").append(aspas(ZONAS[z])).append(",\"vazio\":true}");
                continue;
            }
            Lote l = lotes.get(lotes.size() - 1);
            sb.append("{\"zona\":").append(aspas(ZONAS[z]))
                    .append(",\"hora\":").append(aspas(Log.hora(l.fimJanela)))
                    .append(",\"validos\":").append(l.sensoresValidos)
                    .append(",\"outliers\":").append(l.outliers)
                    .append(",\"chuva\":").append(l.valores[0])
                    .append(",\"vento\":").append(l.valores[1])
                    .append(",\"pressao\":").append(l.valores[2])
                    .append(",\"rio\":").append(l.valores[6])
                    .append(",\"alerta\":").append(aspas(l.alerta)).append('}');
        }
        sb.append("],\"serieNorte\":").append(serie(daZona(h, "NORTE")));
        sb.append(",\"serieSul\":").append(serie(daZona(h, "SUL")));
        sb.append(",\"eventos\":").append(eventos(h)).append('}');
        return sb.toString();
    }

    // chuva das últimas 30 janelas
    private static String serie(List<Lote> lotes) {
        StringBuilder sb = new StringBuilder("[");
        int inicio = Math.max(0, lotes.size() - 30);
        for (int i = inicio; i < lotes.size(); i++) {
            if (i > inicio) {
                sb.append(',');
            }
            sb.append(lotes.get(i).valores[0]);
        }
        return sb.append(']').toString();
    }

    // eventos recentes tirados do histórico: alertas e sensores descartados
    private static String eventos(List<Lote> h) {
        List<String> ev = new ArrayList<>();
        for (int i = h.size() - 1; i >= 0 && ev.size() < 12; i--) {
            Lote l = h.get(i);
            if (!l.alerta.equals("NENHUM")) {
                ev.add(Log.hora(l.fimJanela) + " " + l.zona + ": ALERTA " + l.alerta);
            }
            if (!l.descartados.equals("-")) {
                ev.add(Log.hora(l.fimJanela) + " " + l.zona + ": " + l.descartados
                        + " descartado pela votacao (outlier)");
            }
        }
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < ev.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(aspas(ev.get(i)));
        }
        return sb.append(']').toString();
    }

    // ---------- risco de alagamento ----------

    // chuva média das últimas janelas + nível do rio
    private static String alagamento(List<Lote> h) {
        StringBuilder sb = new StringBuilder("{\"analise\":\"alagamento\",\"zonas\":[");
        for (int z = 0; z < ZONAS.length; z++) {
            List<Lote> lotes = daZona(h, ZONAS[z]);
            if (z > 0) {
                sb.append(',');
            }
            if (lotes.isEmpty()) {
                sb.append(vazio(ZONAS[z]));
                continue;
            }
            int n = Math.min(3, lotes.size());
            double soma = 0;
            for (int i = lotes.size() - n; i < lotes.size(); i++) {
                soma += lotes.get(i).valores[0];
            }
            double chuva = arredondar(soma / n);
            double rio = lotes.get(lotes.size() - 1).valores[6];

            // pontos: chuva forte e rio alto somam
            int pontos = 0;
            if (chuva >= 50) {
                pontos += 2;
            } else if (chuva >= 25) {
                pontos += 1;
            }
            if (rio >= 200) {
                pontos += 2;
            } else if (rio >= 160) {
                pontos += 1;
            }
            String risco = pontos >= 3 ? "ALTO" : pontos >= 2 ? "MEDIO" : "BAIXO";

            sb.append("{\"zona\":").append(aspas(ZONAS[z])).append(",\"chuvaMedia\":").append(chuva)
                    .append(",\"rio\":").append(rio).append(",\"risco\":").append(aspas(risco)).append('}');
        }
        return sb.append("]}").toString();
    }

    // ---------- auditoria de saúde dos 10 sensores ----------

    private static String saude(List<Lote> h) {
        StringBuilder sb = new StringBuilder("{\"analise\":\"saude\",\"sensores\":[");
        boolean primeiro = true;
        for (String zonaNome : new String[]{"Norte", "Sul"}) {
            String zona = zonaNome.toUpperCase();
            List<Lote> lotes = daZona(h, zona);
            long ultimaJanela = lotes.isEmpty() ? 0 : lotes.get(lotes.size() - 1).fimJanela;

            for (int n = 1; n <= 5; n++) {
                String id = String.format("Sensor_%s_%02d", zonaNome, n);
                int janelas = 0;
                int anomalias = 0;
                int recentes = 0;
                long ultimoVisto = 0;
                for (int i = 0; i < lotes.size(); i++) {
                    Lote l = lotes.get(i);
                    if (l.listaAtivos().contains(id)) {
                        janelas++;
                        ultimoVisto = l.fimJanela;
                    }
                    if (l.listaDescartados().contains(id)) {
                        anomalias++;
                        // anomalia nas últimas 3 janelas conta como recente
                        if (i >= lotes.size() - 3) {
                            recentes++;
                        }
                    }
                }
                String status;
                if (janelas == 0 || ultimaJanela - ultimoVisto > 3 * Config.JANELA_MS) {
                    status = "SEM DADOS";
                } else if (recentes > 0) {
                    status = "SUSPEITO";
                } else {
                    status = "OK";
                }
                if (!primeiro) {
                    sb.append(',');
                }
                primeiro = false;
                sb.append("{\"id\":").append(aspas(id)).append(",\"zona\":").append(aspas(zona))
                        .append(",\"janelas\":").append(janelas).append(",\"anomalias\":").append(anomalias)
                        .append(",\"status\":").append(aspas(status)).append('}');
            }
        }
        return sb.append("]}").toString();
    }
}