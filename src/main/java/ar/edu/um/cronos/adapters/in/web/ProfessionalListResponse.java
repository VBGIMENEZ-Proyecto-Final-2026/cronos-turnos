package ar.edu.um.cronos.adapters.in.web;

import ar.edu.um.cronos.application.port.out.ProfessionalPage;
import ar.edu.um.cronos.domain.ProfessionalSummary;

import java.util.List;

/**
 * Una página de médicos de una especialidad. Usa la misma forma de paginación que {@code GET /api/reservations}
 * ({@code items}, {@code page}, {@code size}, {@code totalItems}, {@code totalPages}): el cliente lee un solo formato.
 */
record ProfessionalListResponse(List<ProfessionalItem> items, int page, int size, long totalItems, int totalPages) {

    static ProfessionalListResponse from(ProfessionalPage page) {
        return new ProfessionalListResponse(page.items().stream().map(ProfessionalItem::from).toList(), page.page(),
                page.size(), page.totalItems(), page.totalPages());
    }

    record ProfessionalItem(long id, String firstName, String lastName) {

        static ProfessionalItem from(ProfessionalSummary professional) {
            return new ProfessionalItem(professional.id(), professional.firstName(), professional.lastName());
        }
    }
}
