package comum;
//organização de constantes
public final class Config {

    private Config() { }

    // endereço dos processos
    public static final String HOST = "127.0.0.1";

    //porta TCP do Serviço Unificado de Localização e Autenticação
    public static final int PORTA_AUTH = 6000;

    //portas UDP das Bordas
    public static final int PORTA_BORDA_NORTE = 7001;
    public static final int PORTA_BORDA_SUL = 7002;

    //porta TCP do Datacenter
    public static final int PORTA_DATACENTER = 9000;

    // porta http do dashboard
    public static final int PORTA_DASHBOARD = 8080;

    // intervalo do heartbeat entre as réplicas do compute (ms)
    public static final int HEARTBEAT_MS = 1000;

    // falhas seguidas de heartbeat para considerar o líder caído
    public static final int FALHAS_HEARTBEAT = 2;

    // Portas TCP das réplicas Compute
    public static final int PORTA_COMPUTE_BASE = 10000;

    //O nó de armazenamento n publica seu  RMI na devida porta
    public static final int PORTA_STORAGE_BASE = 20010;

    // Número de réplicas do Compute e de nós de armazenamento
    public static final int NUM_REPLICAS = 3;

    //Confirmações necessárias para uma escrita ser válida
    public static final int QUORUM_ESCRITA = 2;

    // intervalo de envio dos sensores
    public static final int INTERVALO_MIN_MS = 2000;
    public static final int INTERVALO_VAR_MS = 1000;

    // tempo da janela de agregação da borda
    public static final long JANELA_MS = 10_000;

   //para a votação por maioria valer, há uma mínima quantidade de sensores
    public static final int SENSORES_MINIMOS = 3;

    // Limiares de alerta local
    public static final double LIMIAR_CHUVA = 50;     //tempestade se maior que 50
    public static final double LIMIAR_VENTO = 75;     // vendaval se maior que 75
    public static final double LIMIAR_PRESSAO = 995;  // queda severa se menor que 995

    //id das zonas
    public static final String NORTE = "NORTE";
    public static final String SUL = "SUL";

    //retorna a porta da Borda responsável pela zona informada
    public static int portaBorda(String zona) {
        return zona.equals(NORTE) ? PORTA_BORDA_NORTE : PORTA_BORDA_SUL;
    }

    //retorna a porta TCP do servidor Compute do devido id
    public static int portaCompute(int id) {
        return PORTA_COMPUTE_BASE + id;
    }

    //Retorna a porta  RMI do nó de armazenamento do devido id
    public static int portaStorage(int id) {
        return PORTA_STORAGE_BASE + id;
    }
}