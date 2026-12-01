package ar.edu.um.cronos.application.port.out;

import ar.edu.um.cronos.domain.ProfessionalSummary;

import java.util.List;

/** Una página de médicos de una especialidad, con los totales que informa el catálogo. */
public record ProfessionalPage(List<ProfessionalSummary> items, int page, int size, long totalItems, int totalPages) {

    public ProfessionalPage {
        items = List.copyOf(items);
    }
}
