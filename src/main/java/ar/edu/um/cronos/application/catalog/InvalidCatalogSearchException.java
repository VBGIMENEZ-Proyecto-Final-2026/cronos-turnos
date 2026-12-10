package ar.edu.um.cronos.application.catalog;

/** Un parámetro de búsqueda del catálogo fuera de rango. Nombra el parámetro, no repite el valor. */
public class InvalidCatalogSearchException extends RuntimeException {

    private final String parameter;

    public InvalidCatalogSearchException(String parameter) {
        super("Parámetro de búsqueda inválido");
        this.parameter = parameter;
    }

    public String parameter() {
        return parameter;
    }
}
