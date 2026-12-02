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
}