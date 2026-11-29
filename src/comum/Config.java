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

    // intervalo de envio dos sensores
    public static final int INTERVALO_MIN_MS = 2000;
    public static final int INTERVALO_VAR_MS = 1000;

    // id das zonas
    public static final String NORTE = "NORTE";
    public static final String SUL = "SUL";

    // Retorna a porta da Borda responsável pela zona informada. */
    public static int portaBorda(String zona) {
        return zona.equals(NORTE) ? PORTA_BORDA_NORTE : PORTA_BORDA_SUL;
    }
}