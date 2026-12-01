package ar.edu.um.cronos.config;

import ar.edu.um.cronos.application.catalog.ListProfessionals;
import ar.edu.um.cronos.application.catalog.ListSpecialties;
import ar.edu.um.cronos.application.port.out.CatalogSearchClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cablea las búsquedas del catálogo (issue #23). El cliente de atlas es el mismo que usa la disponibilidad
 * ({@link AvailabilityConfig}): un solo {@code RestClient} con sus timeouts y reintentos.
 */
@Configuration(proxyBeanMethods = false)
class CatalogConfig {

    @Bean
    ListSpecialties listSpecialties(CatalogSearchClient catalog) {
        return new ListSpecialties(catalog);
    }

    @Bean
    ListProfessionals listProfessionals(CatalogSearchClient catalog) {
        return new ListProfessionals(catalog);
    }
}
