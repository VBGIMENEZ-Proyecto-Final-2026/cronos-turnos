package ar.edu.um.cronos.application.catalog;

import ar.edu.um.cronos.application.port.out.CatalogSearchClient;
import ar.edu.um.cronos.domain.Specialty;

import java.util.List;

/** El primer paso del paciente: la lista de especialidades habilitadas, en el orden en que las da el catálogo. */
public class ListSpecialties {

    private final CatalogSearchClient catalog;

    public ListSpecialties(CatalogSearchClient catalog) {
        this.catalog = catalog;
    }

    /** @param userToken el JWT del usuario, que se reenvía a atlas sin modificar */
    public List<Specialty> execute(String userToken) {
        return catalog.findSpecialties(userToken);
    }
}
