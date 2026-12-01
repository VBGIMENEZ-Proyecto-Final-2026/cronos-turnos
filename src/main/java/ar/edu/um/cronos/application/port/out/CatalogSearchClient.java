package ar.edu.um.cronos.application.port.out;

import ar.edu.um.cronos.domain.Specialty;

import java.util.List;

/**
 * Las búsquedas del catálogo que el paciente hace antes de elegir un turno: especialidades y médicos de una
 * especialidad (issue #23). Cronos no guarda nada: se lo pide a atlas cada vez, y atlas responde con su copia
 * sincronizada de la cátedra.
 *
 * <p>Es un puerto aparte de {@link CatalogClient} (la agenda de un médico) porque lo usan otros casos de uso.
 */
public interface CatalogSearchClient {

    /**
     * Las especialidades habilitadas.
     *
     * @param userToken el JWT del usuario tal como llegó, que se reenvía sin modificar (ADR 0004). Nunca se registra
     * @throws CatalogUnavailableException si el catálogo no responde o no se lo puede consultar
     */
    List<Specialty> findSpecialties(String userToken);

    /**
     * Los médicos habilitados de una especialidad, paginados. Una especialidad que no existe es una página vacía.
     *
     * @param name filtro opcional por nombre o apellido, ya normalizado (sin espacios de más), o {@code null}
     * @throws CatalogUnavailableException si el catálogo no responde o no se lo puede consultar
     */
    ProfessionalPage findProfessionals(long specialtyId, String name, int page, int size, String userToken);
}
