package comum;

//relógio físico simulado de um processo: a hora do sistema somada a um deslocamento
public class Relogio {

    //deslocamento em relação à hora
    private long deslocamentoMs = 0;

    //hora do relogio
    public synchronized long agora() {
        return System.currentTimeMillis() + deslocamentoMs;
    }

    //adianta ou atrasa o relógio (se o valor ms for negativo, será uma subtração incrementada)
    public synchronized void injetarDeriva(long milissegundos) {
        deslocamentoMs += milissegundos;
    }

    //se faz a correção calculada por um algoritmo de sincronização
    public synchronized void ajustar(long milissegundos) {
        deslocamentoMs += milissegundos;
    }
}