package compute;

import comum.Config;
import comum.Log;
import comum.Lote;
import storage.ArmazenamentoRemoto;

import java.rmi.registry.LocateRegistry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Camada do Compute que fala com os nós de armazenamento por RPC (RMI).
 *
 * Escrita: o líder chama PersistBatch nos três nós em paralelo e conta as
 * confirmações. A escrita só é válida com quórum (W = 2 de N = 3).
 * Reparo: ReplicateRecord copia registros ausentes para os nós que os perderam.
 */
public class ReplicadorStorage {

    private final String origem;
    private final ExecutorService pool = Executors.newFixedThreadPool(Config.NUM_REPLICAS);

    public ReplicadorStorage(String origem) {
        this.origem = origem;
    }

    /** Obtém o stub do nó de armazenamento pelo registro RMI. A consulta é refeita a cada chamada. */
    private ArmazenamentoRemoto conectar(int id) throws Exception {
        return (ArmazenamentoRemoto) LocateRegistry.getRegistry(Config.HOST, Config.portaStorage(id))
                .lookup("Storage");
    }

    /**
     * Persiste o lote nos três nós, em paralelo, com tempo limite.
     *
     * @return quantidade de nós que confirmaram a gravação
     */
    public int persistir(Lote lote) {
        List<Callable<Boolean>> tarefas = new ArrayList<>();
        for (int id = 1; id <= Config.NUM_REPLICAS; id++) {
            final int no = id;
            tarefas.add(() -> {
                try {
                    boolean ok = conectar(no).persistBatch(lote);
                    Log.info(origem, "RPC PersistBatch -> Storage-" + no + ": " + (ok ? "ACK" : "NACK"));
                    return ok;
                } catch (Exception e) {
                    Log.info(origem, "RPC PersistBatch -> Storage-" + no + ": FALHA ("
                            + e.getClass().getSimpleName() + ")");
                    return false;
                }
            });
        }

        int confirmacoes = 0;
        try {
            List<Future<Boolean>> resultados = pool.invokeAll(tarefas, 3, TimeUnit.SECONDS);
            for (Future<Boolean> f : resultados) {
                try {
                    if (!f.isCancelled() && f.get()) {
                        confirmacoes++;
                    }
                } catch (Exception e) {
                    // Tarefa que falhou ou excedeu o tempo: não conta como confirmação.
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return confirmacoes;
    }

    /** Histórico completo: união dos registros dos nós alcançáveis, ordenado pelo timestamp de origem. */
    public List<Lote> historico(String zona) {
        Map<String, Lote> uniao = new HashMap<>();
        for (int id = 1; id <= Config.NUM_REPLICAS; id++) {
            try {
                for (Lote l : conectar(id).queryHistory(zona)) {
                    uniao.put(l.zona + "|" + l.fimJanela, l);
                }
            } catch (Exception e) {
                Log.info(origem, "QueryHistory: Storage-" + id + " inacessivel");
            }
        }
        List<Lote> lista = new ArrayList<>(uniao.values());
        lista.sort(Comparator.comparingLong(l -> l.fimJanela));
        return lista;
    }

    /**
     * Anti-entropia: copia, por ReplicateRecord, os registros que um nó não possui
     * mas que existem em outro (por exemplo, após o nó ficar fora do ar).
     *
     * @return quantidade de registros copiados
     */
    public int reparar() {
        List<Lote> todos = historico("TODAS");
        int copiados = 0;
        for (int id = 1; id <= Config.NUM_REPLICAS; id++) {
            try {
                ArmazenamentoRemoto no = conectar(id);
                Set<String> existentes = new HashSet<>();
                for (Lote l : no.queryHistory("TODAS")) {
                    existentes.add(l.zona + "|" + l.fimJanela);
                }
                for (Lote l : todos) {
                    if (!existentes.contains(l.zona + "|" + l.fimJanela) && no.replicateRecord(l)) {
                        copiados++;
                        Log.info(origem, "RPC ReplicateRecord -> Storage-" + id + ": " + l.zona + " "
                                + Log.hora(l.fimJanela));
                    }
                }
            } catch (Exception e) {
                Log.info(origem, "Reparo: Storage-" + id + " inacessivel (" + e.getClass().getSimpleName() + ")");
            }
        }
        return copiados;
    }
}