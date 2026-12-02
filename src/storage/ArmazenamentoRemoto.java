package storage;

import comum.Lote;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;

/**
 * Interface remota (RMI) dos nós de armazenamento. O Compute a utiliza para
 * persistir e consultar lotes, sem conhecer onde nem como os dados são guardados.
 */
public interface ArmazenamentoRemoto extends Remote {

    /** PersistBatch: grava um lote. Operação idempotente; retorna true se o lote ficou gravado. */
    boolean persistBatch(Lote lote) throws RemoteException;

    /** ReplicateRecord: grava um registro copiado de outra réplica (reparo e replicação). */
    boolean replicateRecord(Lote lote) throws RemoteException;

    /** QueryHistory: devolve os lotes de uma zona (ou "TODAS"), ordenados pelo timestamp de origem. */
    List<Lote> queryHistory(String zona) throws RemoteException;

    /** Quantidade de registros guardados neste nó. */
    int contar() throws RemoteException;
}