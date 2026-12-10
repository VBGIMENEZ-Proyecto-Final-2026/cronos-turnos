package ar.edu.um.cronos.adapters.out.rest;

import ar.edu.um.cronos.LogCapture;
import ar.edu.um.cronos.StubServer;
import ar.edu.um.cronos.StubServer.Reply;
import ar.edu.um.cronos.application.port.out.CatalogUnavailableException;
import ar.edu.um.cronos.domain.ProfessionalSummary;
import ar.edu.um.cronos.domain.Specialty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.web.client.RestClient;

import java.net.ServerSocket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Las búsquedas del catálogo contra HTTP real (issue #23): qué se le pide a atlas, cómo se lee y cómo se traduce. */
class AtlasCatalogSearchTest {

    private static final String TOKEN_DEL_USUARIO = "jwt-del-usuario-que-no-debe-filtrarse";

    private static final String CATEGORIAS = """
            [{"id": 101, "name": "Cardiologia", "enabled": true, "campoNuevo": 1},
             {"id": 109, "name": "Vieja", "enabled": false},
             {"id": 103, "name": "Clinica medica", "enabled": true}]""";

    private static final String PAGINA = """
            {"content": [
               {"id": 202, "firstName": "Martin", "lastName": "Rivas", "enabled": true,
                "category": {"id": 101, "name": "Cardiologia", "enabled": true}},
               {"id": 203, "firstName": "Elena", "lastName": "Godoy", "enabled": true,
                "category": {"id": 101, "name": "Cardiologia", "enabled": true}}],
             "page": 0, "size": 20, "totalElements": 2, "totalPages": 1}""";

    private StubServer atlas;

    @BeforeEach
    void levantar() {
        atlas = new StubServer();
    }

    @AfterEach
    void apagar() {
        atlas.close();
    }

    private AtlasCatalogClient cliente(String baseUrl, long reintentos) {
        RestClient rest = RestClient.builder().baseUrl(baseUrl).build();
        RetryTemplate retry = new RetryTemplate(RetryPolicy.builder().maxRetries(reintentos)
                .delay(Duration.ofMillis(1)).predicate(RestFailures::isTransient).build());
        return new AtlasCatalogClient(rest, retry);
    }

    private static String decodificada(String uri) {
        return URLDecoder.decode(uri, StandardCharsets.UTF_8);
    }

    // ---- especialidades ----------------------------------------------------------------------------------------

    @Test
    void pideSoloLasHabilitadasConElTokenDelUsuarioYLasDevuelveEnElMismoOrden() {
        atlas.reply(Reply.json(200, CATEGORIAS));

        var especialidades = cliente(atlas.url(), 0).findSpecialties(TOKEN_DEL_USUARIO);

        assertThat(especialidades).containsExactly(new Specialty(101, "Cardiologia"),
                new Specialty(103, "Clinica medica"));
        assertThat(atlas.requests()).hasSize(1);
        assertThat(atlas.requests().get(0).uri()).isEqualTo("/api/categories?enabled=true");
        assertThat(atlas.requests().get(0).header("Authorization")).isEqualTo("Bearer " + TOKEN_DEL_USUARIO);
    }

    @Test
    void sinEspecialidadesEsUnaListaVacia() {
        atlas.reply(Reply.json(200, "[]"));

        assertThat(cliente(atlas.url(), 0).findSpecialties("t")).isEmpty();
    }

    @Test
    void unaRespuestaDeEspecialidadesQueNoSePuedeUsarEsUnCatalogoNoDisponible() {
        String[] respuestas = {"", "no es json", "{\"id\": 1}", "[null]", "[{\"id\": 1, \"enabled\": true}]",
                "[{\"name\": \"x\", \"enabled\": true}]", "[{\"id\": 1, \"name\": \"x\"}]"};
        for (String respuesta : respuestas) {
            try (var servidor = new StubServer().reply(Reply.json(200, respuesta))) {
                assertThatThrownBy(() -> cliente(servidor.url(), 0).findSpecialties("t"))
                        .as("respuesta: " + respuesta)
                        .isInstanceOf(CatalogUnavailableException.class);
            }
        }
    }

    // ---- médicos de una especialidad ---------------------------------------------------------------------------

    @Test
    void pideLosMedicosHabilitadosDeLaEspecialidadConLaPaginaYElTokenDelUsuario() {
        atlas.reply(Reply.json(200, PAGINA));

        var pagina = cliente(atlas.url(), 0).findProfessionals(101, null, 0, 20, TOKEN_DEL_USUARIO);

        assertThat(pagina.items()).containsExactly(new ProfessionalSummary(202, "Martin", "Rivas"),
                new ProfessionalSummary(203, "Elena", "Godoy"));
        assertThat(pagina.page()).isZero();
        assertThat(pagina.size()).isEqualTo(20);
        assertThat(pagina.totalItems()).isEqualTo(2);
        assertThat(pagina.totalPages()).isEqualTo(1);
        var pedido = atlas.requests().get(0);
        assertThat(pedido.uri()).isEqualTo("/api/professionals?categoryId=101&enabled=true&page=0&size=20");
        assertThat(pedido.header("Authorization")).isEqualTo("Bearer " + TOKEN_DEL_USUARIO);
    }

    @Test
    void elFiltroPorNombreViajaCodificadoYNoPuedeAgregarParametros() {
        atlas.reply(Reply.json(200, PAGINA));

        cliente(atlas.url(), 0).findProfessionals(101, "Peña & size=1+x", 2, 5, "t");

        String uri = atlas.requests().get(0).uri();
        assertThat(uri).startsWith("/api/professionals?categoryId=101&enabled=true&page=2&size=5&name=")
                .doesNotContain("& size").doesNotContain("Peña");
        assertThat(uri.split("&")).as("el nombre no agrega parámetros").hasSize(5);
        assertThat(decodificada(uri.substring(uri.indexOf("name=") + 5))).isEqualTo("Peña & size=1+x");
    }

    @Test
    void unaEspecialidadQueNoExisteEsUnaPaginaVacia() {
        atlas.reply(Reply.json(200, "{\"content\":[],\"page\":0,\"size\":20,\"totalElements\":0,\"totalPages\":0}"));

        var pagina = cliente(atlas.url(), 0).findProfessionals(999, null, 0, 20, "t");

        assertThat(pagina.items()).isEmpty();
        assertThat(pagina.totalItems()).isZero();
    }

    @Test
    void unaPaginaQueNoSePuedeUsarEsUnCatalogoNoDisponible() {
        String[] respuestas = {"", "[]", "{\"page\":0,\"size\":20,\"totalElements\":0,\"totalPages\":0}",
                "{\"content\":[],\"size\":20,\"totalElements\":0,\"totalPages\":0}",
                "{\"content\":[{\"firstName\":\"x\"}],\"page\":0,\"size\":20,\"totalElements\":1,\"totalPages\":1}",
                "{\"content\":[null],\"page\":0,\"size\":20,\"totalElements\":1,\"totalPages\":1}"};
        for (String respuesta : respuestas) {
            try (var servidor = new StubServer().reply(Reply.json(200, respuesta))) {
                assertThatThrownBy(() -> cliente(servidor.url(), 0).findProfessionals(101, null, 0, 20, "t"))
                        .as("respuesta: " + respuesta)
                        .isInstanceOf(CatalogUnavailableException.class);
            }
        }
    }

    // ---- fallas (iguales para las dos búsquedas) ---------------------------------------------------------------

    @Test
    void unErrorDeAtlasEsCatalogoNoDisponibleSinReintentarIncluso404() {
        for (int status : new int[]{400, 401, 403, 404, 500}) {
            try (var servidor = new StubServer().reply(Reply.problem(status, "X"))) {
                assertThatThrownBy(() -> cliente(servidor.url(), 2).findSpecialties("t"))
                        .as("HTTP " + status).isInstanceOf(CatalogUnavailableException.class);
                assertThat(servidor.requests()).as("HTTP " + status + " no se reintenta").hasSize(1);
            }
        }
    }

    @Test
    void un503SeReintentaUnaVezYSiSeRecuperaSigue() {
        atlas.reply(Reply.problem(503, "DOWN"), Reply.json(200, PAGINA));

        var pagina = cliente(atlas.url(), 1).findProfessionals(101, null, 0, 20, "t");

        assertThat(pagina.items()).hasSize(2);
        assertThat(atlas.requests()).hasSize(2);
    }

    @Test
    void un503PersistenteSeReintentaSoloLoPermitidoYFalla() {
        atlas.reply(Reply.problem(503, "DOWN"));

        assertThatThrownBy(() -> cliente(atlas.url(), 1).findSpecialties("t"))
                .isInstanceOf(CatalogUnavailableException.class);
        assertThat(atlas.requests()).hasSize(2);
    }

    @Test
    void sinConexionElCatalogoNoEstaDisponible() throws Exception {
        int puertoCerrado;
        try (var socket = new ServerSocket(0)) {
            puertoCerrado = socket.getLocalPort();
        }

        assertThatThrownBy(() -> cliente("http://127.0.0.1:" + puertoCerrado, 0).findProfessionals(101, null, 0, 20, "t"))
                .isInstanceOf(CatalogUnavailableException.class);
    }

    @Test
    void cadaFallaDejaSuOperacionEnElLogYNuncaElToken() {
        try (var log = new LogCapture()) {
            atlas.reply(Reply.problem(404, "NOT_FOUND"));
            assertThatThrownBy(() -> cliente(atlas.url(), 0).findSpecialties(TOKEN_DEL_USUARIO))
                    .isInstanceOf(CatalogUnavailableException.class);
            atlas.reset();
            atlas.reply(Reply.problem(401, "X"));
            var error = org.junit.jupiter.api.Assertions.assertThrows(CatalogUnavailableException.class,
                    () -> cliente(atlas.url(), 0).findProfessionals(101, "x", 0, 20, TOKEN_DEL_USUARIO));

            assertThat(log.text())
                    .contains("evento=atlas.llamada.fallida operacion=consultar_especialidades estado=404")
                    .contains("accion=revisar_atlas_search_enabled")
                    .contains("evento=atlas.llamada.fallida operacion=consultar_medicos estado=401")
                    .contains("accion=revisar_claves_jwt_de_atlas_y_cronos")
                    .doesNotContain(TOKEN_DEL_USUARIO);
            assertThat(error.getMessage()).doesNotContain(TOKEN_DEL_USUARIO);
        }
    }
}
