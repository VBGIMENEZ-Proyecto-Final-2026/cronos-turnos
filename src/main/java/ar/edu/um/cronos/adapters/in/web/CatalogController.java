package ar.edu.um.cronos.adapters.in.web;

import ar.edu.um.cronos.application.catalog.ListProfessionals;
import ar.edu.um.cronos.application.catalog.ListSpecialties;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Los dos primeros pasos del paciente (issue #23): elegir la especialidad y después el médico. El cliente habla solo
 * con cronos; cronos se lo pide a atlas reenviando el JWT del usuario, y atlas responde con su copia sincronizada de
 * la cátedra. El tercer paso, la disponibilidad, es {@code GET /api/professionals/{id}/availability}.
 */
@RestController
@RequestMapping("/api")
class CatalogController {

    private final ListSpecialties listSpecialties;
    private final ListProfessionals listProfessionals;

    CatalogController(ListSpecialties listSpecialties, ListProfessionals listProfessionals) {
        this.listSpecialties = listSpecialties;
        this.listProfessionals = listProfessionals;
    }

    /** Las especialidades habilitadas: {@code [{id, name}]}. */
    @GetMapping("/specialties")
    List<SpecialtyResponse> specialties(@AuthenticationPrincipal Jwt token) {
        return listSpecialties.execute(token.getTokenValue()).stream().map(SpecialtyResponse::from).toList();
    }

    /**
     * Los médicos habilitados de una especialidad, paginados ({@code page} desde 0; {@code size} de 1 a 100, 20 por
     * defecto) y con un filtro opcional por {@code name}. Una especialidad que no existe es una lista vacía.
     */
    @GetMapping("/specialties/{specialtyId}/professionals")
    ProfessionalListResponse professionals(@PathVariable long specialtyId,
                                           @RequestParam(required = false) String name,
                                           @RequestParam(required = false) Integer page,
                                           @RequestParam(required = false) Integer size,
                                           @AuthenticationPrincipal Jwt token) {
        return ProfessionalListResponse.from(
                listProfessionals.execute(specialtyId, name, page, size, token.getTokenValue()));
    }
}
