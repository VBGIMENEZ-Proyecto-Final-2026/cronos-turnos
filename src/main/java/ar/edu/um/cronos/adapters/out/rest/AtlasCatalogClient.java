package ar.edu.um.cronos.adapters.out.rest;

import ar.edu.um.cronos.application.port.out.CatalogClient;
import ar.edu.um.cronos.application.port.out.CatalogSearchClient;
import ar.edu.um.cronos.application.port.out.CatalogUnavailableException;
import ar.edu.um.cronos.application.port.out.ProfessionalNotFoundException;
import ar.edu.um.cronos.application.port.out.ProfessionalPage;
import ar.edu.um.cronos.domain.ProfessionalAgenda;
import ar.edu.um.cronos.domain.ProfessionalSummary;
import ar.edu.um.cronos.domain.Specialty;
import ar.edu.um.cronos.domain.WeeklySchedule;
import ar.edu.um.cronos.logging.LogEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.core.retry.Retryable;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Le pide el catálogo a atlas: el detalle de un profesional con sus horarios ({@code GET /api/professionals/{id}},
 * contrato de atlas 3.2), las especialidades ({@code GET /api/categories}, 3.3) y los médicos de una especialidad
 * ({@code GET /api/professionals?categoryId=}, 3.1). Reenvía el JWT del usuario sin modificarlo (ADR 0004), reintenta
 * solo ante fallas transitorias y traduce los errores por {@code status}. Nunca registra el token.
 */
public class AtlasCatalogClient implements CatalogClient, CatalogSearchClient {

    private static final String OP_ESPECIALIDADES = "consultar_especialidades";
    private static final String OP_MEDICOS = "consultar_medicos";

    private static final Logger log = LoggerFactory.getLogger(AtlasCatalogClient.class);

    private final RestClient restClient;
    private final RetryTemplate retryTemplate;

    /** @param restClient ya lleva la URL base de atlas, los timeouts y no sigue redirecciones */
    public AtlasCatalogClient(RestClient restClient, RetryTemplate retryTemplate) {
        this.restClient = restClient;
        this.retryTemplate = retryTemplate;
    }

    @Override
    public ProfessionalAgenda findAgenda(long professionalId, String userToken) {
        ProfessionalDetailJson detail;
        try {
            detail = retryTemplate.execute(() -> restClient.get()
                    .uri("/api/professionals/{id}", professionalId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                    .retrieve()
                    .body(ProfessionalDetailJson.class));
        } catch (RetryException e) {
            throw translate(e.getLastException(), professionalId);
        }
        return toAgenda(detail, professionalId);
    }

    private RuntimeException translate(Throwable t, long professionalId) {
        if (t instanceof RestClientResponseException e) {
            int status = e.getStatusCode().value();
            if (status == 404) {
                return new ProfessionalNotFoundException(professionalId);
            }
            String code = RestFailures.codeOf(e);
            // 401 o 403: atlas no acepta el token que cronos acaba de validar. Es un problema de configuración
            // (las claves no coinciden), no del usuario: para el cliente, el catálogo no está utilizable.
            LogEvent.warn(log, "atlas.llamada.fallida", "operacion", "consultar_agenda", "profesional", professionalId,
                    "estado", status, "codigo", code,
                    "accion", status == 401 || status == 403 ? "revisar_claves_jwt_de_atlas_y_cronos" : "-");
            return new CatalogUnavailableException("El catálogo respondió HTTP " + status, e);
        }
        if (t instanceof ResourceAccessException e) {
            LogEvent.warn(log, "atlas.llamada.sin_respuesta", "operacion", "consultar_agenda",
                    "profesional", professionalId, "motivo", e.getClass().getSimpleName());
            return new CatalogUnavailableException("El catálogo no está disponible (error de red o timeout)", e);
        }
        if (t instanceof RestClientException e) {
            LogEvent.warn(log, "atlas.respuesta.ilegible", "operacion", "consultar_agenda",
                    "profesional", professionalId);
            return new CatalogUnavailableException("La respuesta del catálogo no se pudo interpretar", e);
        }
        throw new IllegalStateException("Falla inesperada al pedir la agenda a atlas", t);
    }

    @Override
    public List<Specialty> findSpecialties(String userToken) {
        List<CategoryJson> categories = search(OP_ESPECIALIDADES, () -> restClient.get()
                .uri(uri -> uri.path("/api/categories").queryParam("enabled", true).build())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                .retrieve()
                .body(new ParameterizedTypeReference<List<CategoryJson>>() { }));
        if (categories == null) {
            throw unusable(OP_ESPECIALIDADES);
        }
        List<Specialty> result = new ArrayList<>();
        for (CategoryJson c : categories) {
            if (c == null || c.id() == null || c.name() == null || c.enabled() == null) {
                throw unusable(OP_ESPECIALIDADES);
            }
            // Se pidió enabled=true; si igual llegara una deshabilitada, el paciente no la ve.
            if (c.enabled()) {
                result.add(new Specialty(c.id(), c.name()));
            }
        }
        return List.copyOf(result);
    }

    @Override
    public ProfessionalPage findProfessionals(long specialtyId, String name, int page, int size, String userToken) {
        // Los valores van como variables de la plantilla para que se codifiquen enteros (un nombre con "&" o "+"
        // no puede agregar ni cambiar parámetros).
        Map<String, Object> values = new HashMap<>();
        values.put("categoryId", specialtyId);
        values.put("page", page);
        values.put("size", size);
        if (name != null) {
            values.put("name", name);
        }
        ProfessionalPageJson json = search(OP_MEDICOS, () -> restClient.get()
                .uri(uri -> {
                    uri.path("/api/professionals")
                            .queryParam("categoryId", "{categoryId}")
                            .queryParam("enabled", true)
                            .queryParam("page", "{page}")
                            .queryParam("size", "{size}");
                    if (name != null) {
                        uri.queryParam("name", "{name}");
                    }
                    return uri.build(values);
                })
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                .retrieve()
                .body(ProfessionalPageJson.class));
        if (json == null || json.content() == null || json.page() == null || json.size() == null
                || json.totalElements() == null || json.totalPages() == null) {
            throw unusable(OP_MEDICOS);
        }
        List<ProfessionalSummary> items = new ArrayList<>();
        for (ProfessionalPageJson.ItemJson p : json.content()) {
            if (p == null || p.id() == null) {
                throw unusable(OP_MEDICOS);
            }
            items.add(new ProfessionalSummary(p.id(), p.firstName(), p.lastName()));
        }
        return new ProfessionalPage(items, json.page(), json.size(), json.totalElements(), json.totalPages());
    }

    /** Hace una búsqueda con reintentos y traduce cualquier falla a "catálogo no disponible". */
    private <T> T search(String operation, Retryable<T> call) {
        try {
            return retryTemplate.execute(call);
        } catch (RetryException e) {
            throw translateSearch(e.getLastException(), operation);
        }
    }

    /**
     * En una búsqueda no hay "no encontrado": una especialidad que no existe es una lista vacía. Cualquier error es
     * catálogo no disponible; un 404 de la ruta significa que atlas tiene la búsqueda apagada.
     */
    private RuntimeException translateSearch(Throwable t, String operation) {
        if (t instanceof RestClientResponseException e) {
            int status = e.getStatusCode().value();
            String accion = status == 401 || status == 403 ? "revisar_claves_jwt_de_atlas_y_cronos"
                    : status == 404 ? "revisar_atlas_search_enabled" : "-";
            LogEvent.warn(log, "atlas.llamada.fallida", "operacion", operation, "estado", status,
                    "codigo", RestFailures.codeOf(e), "accion", accion);
            return new CatalogUnavailableException("El catálogo respondió HTTP " + status, e);
        }
        if (t instanceof ResourceAccessException e) {
            LogEvent.warn(log, "atlas.llamada.sin_respuesta", "operacion", operation,
                    "motivo", e.getClass().getSimpleName());
            return new CatalogUnavailableException("El catálogo no está disponible (error de red o timeout)", e);
        }
        if (t instanceof RestClientException e) {
            LogEvent.warn(log, "atlas.respuesta.ilegible", "operacion", operation);
            return new CatalogUnavailableException("La respuesta del catálogo no se pudo interpretar", e);
        }
        throw new IllegalStateException("Falla inesperada al consultar el catálogo en atlas", t);
    }

    private static CatalogUnavailableException unusable(String operation) {
        LogEvent.warn(log, "atlas.respuesta.ilegible", "operacion", operation);
        return new CatalogUnavailableException("El catálogo respondió algo que no se puede usar", null);
    }

    private static ProfessionalAgenda toAgenda(ProfessionalDetailJson detail, long professionalId) {
        if (detail == null || detail.id() == null || detail.id() != professionalId || detail.enabled() == null) {
            throw new CatalogUnavailableException("El catálogo respondió con un profesional inválido", null);
        }
        List<WeeklySchedule> schedules = new ArrayList<>();
        for (ProfessionalDetailJson.ScheduleJson s : detail.schedules() == null ? List.<ProfessionalDetailJson.ScheduleJson>of()
                : detail.schedules()) {
            if (s == null || s.dayOfWeek() == null || s.startTime() == null || s.endTime() == null
                    || s.slotDurationMinutes() == null || s.enabled() == null) {
                throw new CatalogUnavailableException("El catálogo respondió con un horario inválido", null);
            }
            schedules.add(new WeeklySchedule(s.dayOfWeek(), s.startTime(), s.endTime(), s.slotDurationMinutes(),
                    s.enabled()));
        }
        return new ProfessionalAgenda(professionalId, detail.enabled(), detail.firstName(), detail.lastName(),
                schedules);
    }

    /** Una categoría de atlas ({@code GET /api/categories}). */
    record CategoryJson(Long id, String name, Boolean enabled) {
    }

    /** Una página de la búsqueda de atlas ({@code GET /api/professionals}); los campos que no conoce se ignoran. */
    record ProfessionalPageJson(List<ItemJson> content, Integer page, Integer size, Long totalElements,
                                Integer totalPages) {

        record ItemJson(Long id, String firstName, String lastName) {
        }
    }

    /** Parte del JSON de atlas que cronos usa; los campos que no conoce se ignoran. */
    record ProfessionalDetailJson(Long id, String firstName, String lastName, Boolean enabled,
                                  List<ScheduleJson> schedules) {

        record ScheduleJson(DayOfWeek dayOfWeek, LocalTime startTime, LocalTime endTime,
                            Integer slotDurationMinutes, Boolean enabled) {
        }
    }
}
