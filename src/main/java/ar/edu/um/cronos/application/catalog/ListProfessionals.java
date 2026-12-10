package ar.edu.um.cronos.application.catalog;

import ar.edu.um.cronos.application.port.out.CatalogSearchClient;
import ar.edu.um.cronos.application.port.out.ProfessionalPage;

/**
 * El segundo paso del paciente: los médicos habilitados de la especialidad elegida, paginados y con un filtro
 * opcional por nombre. Los parámetros se validan <b>antes</b> de llamar a atlas: un pedido inválido no sale de cronos.
 */
public class ListProfessionals {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;
    public static final int MAX_NAME_LENGTH = 100;
    private static final int MAX_PAGE = 1_000_000;

    private final CatalogSearchClient catalog;

    public ListProfessionals(CatalogSearchClient catalog) {
        this.catalog = catalog;
    }

    /**
     * @param page desde 0; {@code null} es 0
     * @param size de 1 a {@value #MAX_SIZE}; {@code null} es {@value #DEFAULT_SIZE}
     * @param name filtro opcional; en blanco es lo mismo que no mandarlo
     * @throws InvalidCatalogSearchException si un parámetro está fuera de rango
     */
    public ProfessionalPage execute(long specialtyId, String name, Integer page, Integer size, String userToken) {
        int pageNumber = page == null ? 0 : page;
        int pageSize = size == null ? DEFAULT_SIZE : size;
        if (pageNumber < 0 || pageNumber > MAX_PAGE) {
            throw new InvalidCatalogSearchException("page");
        }
        if (pageSize < 1 || pageSize > MAX_SIZE) {
            throw new InvalidCatalogSearchException("size");
        }
        String filter = name == null || name.isBlank() ? null : name.strip();
        if (filter != null && filter.length() > MAX_NAME_LENGTH) {
            throw new InvalidCatalogSearchException("name");
        }
        return catalog.findProfessionals(specialtyId, filter, pageNumber, pageSize, userToken);
    }
}
