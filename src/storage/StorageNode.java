package storage;

import comum.Config;
import comum.Log;
import comum.Lote;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Nó de armazenamento remoto: um banco de dados independente, acessado
 * exclusivamente por RMI. Cada nó mantém um arquivo próprio em dados/.
 *
 * Uso: StorageNode <1|2|3>
 */
public class StorageNode implements ArmazenamentoRemoto {

    // Referências estáticas impedem que o coletor de lixo remova o objeto remoto e o registro RMI.
    private static StorageNode instancia;
    private static Registry registro;

    private final String nome;
    private final Path arquivo;

    /** Registros guardados: chave "zona|fimJanela" -> lote. O acesso é sincronizado. */
    private final Map<String, Lote> registros = new LinkedHashMap<>();

    public StorageNode(int id) throws IOException {
        this.nome = "Storage-" + id;
        Files.createDirectories(Paths.get("dados"));
        this.arquivo = Paths.get("dados", "storage-" + id + ".txt");
        carregar();
    }

    /** Recarrega os registros gravados em execuções anteriores. */
    private void carregar() throws IOException {
        if (!Files.exists(arquivo)) {
            return;
        }
        for (String linha : Files.readAllLines(arquivo, StandardCharsets.UTF_8)) {
            if (linha.isBlank()) {
                continue;
            }
            try {
                Lote l = Lote.parse(linha);
                registros.put(chave(l), l);
            } catch (IllegalArgumentException e) {
                Log.info(nome, "Linha ignorada no arquivo: " + e.getMessage());
            }
        }
        Log.info(nome, registros.size() + " registros carregados de " + arquivo);
    }

    private static String chave(Lote l) {
        return l.zona + "|" + l.fimJanela;
    }

    @Override
    public synchronized boolean persistBatch(Lote lote) {
        return gravar("PersistBatch", lote);
    }

    @Override
    public synchronized boolean replicateRecord(Lote lote) {
        return gravar("ReplicateRecord", lote);
    }

    /** Grava o lote em disco e na memória. Se já existir, a operação é idempotente. */
    private boolean gravar(String operacao, Lote lote) {
        String k = chave(lote);
        if (registros.containsKey(k)) {
            Log.info(nome, "RPC " + operacao + ": registro " + k + " ja existe (idempotente)");
            return true;
        }
        try {
            Files.write(arquivo, (lote.serializar() + System.lineSeparator()).getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            Log.info(nome, "RPC " + operacao + ": falha ao gravar em disco: " + e.getMessage());
            return false;
        }
        registros.put(k, lote);
        Log.info(nome, "RPC " + operacao + ": gravado " + lote + " (total " + registros.size() + ")");
        return true;
    }

    @Override
    public synchronized List<Lote> queryHistory(String zona) {
        List<Lote> lista = new ArrayList<>();
        for (Lote l : registros.values()) {
            if (zona.equalsIgnoreCase("TODAS") || l.zona.equalsIgnoreCase(zona)) {
                lista.add(l);
            }
        }
        lista.sort(Comparator.comparingLong(l -> l.fimJanela)); // Ordem do timestamp de origem.
        //Log.info(nome, "RPC QueryHistory(" + zona + "): " + lista.size() + " registros"); para nao encher a janela de todos os storage
        return lista;
    }

    @Override
    public synchronized int contar() {
        return registros.size();
    }

    public static void main(String[] args) {
        if (args.length != 1) {
            System.out.println("Uso: StorageNode <1|2|3>");
            return;
        }
        int id;
        try {
            id = Integer.parseInt(args[0]);
        } catch (NumberFormatException e) {
            System.out.println("O numero do no deve ser inteiro.");
            return;
        }
        if (id < 1 || id > Config.NUM_REPLICAS) {
            System.out.println("O numero do no deve estar entre 1 e " + Config.NUM_REPLICAS + ".");
            return;
        }

        try {
            // Endereço que o servidor informa aos clientes RMI (como na Prática 5).
            System.setProperty("java.rmi.server.hostname", Config.HOST);

            instancia = new StorageNode(id);
            ArmazenamentoRemoto stub = (ArmazenamentoRemoto) UnicastRemoteObject.exportObject(instancia, 0);
            registro = LocateRegistry.createRegistry(Config.portaStorage(id));
            registro.rebind("Storage", stub);
            Log.info(instancia.nome, "Pronto. Registro RMI na porta " + Config.portaStorage(id));
        } catch (Exception e) {
            System.out.println("Falha ao iniciar o no de armazenamento: " + e);
        }
    }
}