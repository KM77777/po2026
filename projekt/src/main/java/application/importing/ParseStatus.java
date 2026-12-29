package application.importing;

/** Stan pojedynczego kroku parsera. Koniec danych i awaria odczytu kończą przetwarzanie pliku. */
public enum ParseStatus {
    PARSED,
    INVALID_RECORD,
    END_OF_INPUT,
    READ_FAILURE
}
