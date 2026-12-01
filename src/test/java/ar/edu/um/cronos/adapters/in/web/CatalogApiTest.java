package ar.edu.um.cronos.adapters.in.web;

import ar.edu.um.cronos.IntegrationTestSupport;
import ar.edu.um.cronos.LogCapture;
import ar.edu.um.cronos.StubServer;
import ar.edu.um.cronos.StubServer.Reply;
import ar.edu.um.cronos.TestJwtKeyInitializer;
import ar.edu.um.cronos.TestKeys;
import ar.edu.um.cronos.adapters.out.security.NimbusTokenIssuer;
import ar.edu.um.cronos.domain.User;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * El catálogo para el paciente de punta a punta (issue #23): la aplicación completa con PostgreSQL real y servidores
 * HTTP simulados en lugar de atlas y de la cátedra, con tokens reales emitidos por el login. El cliente habla solo
 * con cronos.
 */
@SpringBootTest
@AutoConfigureMockMvc
@IntegrationTestSupport
// Un @ContextConfiguration directo reemplaza al de @IntegrationTestSupport: hay que nombrar los dos inicializadores.
@ContextConfiguration(initializers = {TestJwtKeyInitializer.class, CatalogApiTest.Servidores.class})
class CatalogApiTest {

    private static final String CLAVE = "clave-de-prueba-123";
    private static final String TOKEN_TECNICO = "token-tecnico-de-prueba";

    static final StubServer ATLAS = new StubServer();
    static final StubServer CATEDRA = new StubServer();

    private static final LocalDate LUNES = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY)).plusWeeks(2);

    private static final String CATEGORIAS = """
            [{"id": 101, "name": "Cardiologia", "enabled": true},
             {"id": 103, "name": "Clinica medica", "enabled": true}]""";

    private static final String MEDICOS = """
            {"content": [
               {"id": 202, "firstName": "Martin", "lastName": "Rivas", "enabled": true,
                "category": {"id": 101, "name": "Cardiologia", "enabled": true}}],
             "page": 0, "size": 20, "totalElements": 1, "totalPages": 1}""";

    private static final String VACIA = "{\"content\":[],\"page\":0,\"size\":20,\"totalElements\":0,\"totalPages\":0}";

    private static final String AGENDA = """
            {"id": 202, "firstName": "Martin", "lastName": "Rivas", "enabled": true,
             "schedules": [{"dayOfWeek": "MONDAY", "startTime": "09:00:00", "endTime": "10:00:00",
                            "slotDurationMinutes": 30, "enabled": true}]}""";

    /** Apunta atlas y la cátedra a los servidores de mentira. Corre después del inicializador base y le gana. */
    @Order(100)
    static class Servidores implements ApplicationContextInitializer<ConfigurableApplicationContext> {

        @Override
        public void initialize(ConfigurableApplicationContext context) {
            TestPropertyValues.of(
                    "cronos.atlas.base-url=" + ATLAS.url(),
                    "catedra.rest.base-url=" + CATEDRA.url(),
                    "cronos.atlas.max-retries=1",
                    "catedra.rest.max-retries=1",
                    "catedra.rest.id-token=" + TOKEN_TECNICO).applyTo(context);
        }
    }

    @AfterAll
    static void apagar() {
        ATLAS.close();
        CATEDRA.close();
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void limpiar() {
        ATLAS.reset();
        CATEDRA.reset();
        jdbc.update("DELETE FROM user_authority");
        jdbc.update("DELETE FROM app_user");
    }

    // ---- ayudas ---------------------------------------------------------------------------------------------

    private String tokenDe(String login) throws Exception {
        mvc.perform(post("/api/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"" + login + "\",\"password\":\"" + CLAVE + "\"}"))
                .andExpect(status().isCreated());
        String body = mvc.perform(post("/api/authenticate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + login + "\",\"password\":\"" + CLAVE + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return body.replaceAll(".*\"id_token\":\"([^\"]+)\".*", "$1");
    }

    private static String tokenSinRol(String rol) {
        Instant ahora = Instant.now();
        var usuario = new User(1L, "otro", "hash", null, null, null, null, "es", true, Set.of(rol), ahora, ahora);
        return new NimbusTokenIssuer((RSAPrivateKey) TestKeys.privateKey(), (RSAPublicKey) TestKeys.publicKey(),
                Duration.ofHours(1), Duration.ofDays(30), Clock.systemUTC()).issue(usuario, false);
    }

    private ResultActions pedir(String token, String ruta) throws Exception {
        var pedido = get(ruta);
        if (token != null) {
            pedido.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        return mvc.perform(pedido);
    }

    // ---- el camino feliz -------------------------------------------------------------------------------------

    @Test
    void lasEspecialidadesSalenDeAtlasConElTokenDelUsuarioYSinEnabled() throws Exception {
        String token = tokenDe("ana.demo");
        ATLAS.reply(Reply.json(200, CATEGORIAS));

        pedir(token, "/api/specialties").andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(101))
                .andExpect(jsonPath("$[0].name").value("Cardiologia"))
                .andExpect(jsonPath("$[1].name").value("Clinica medica"))
                .andExpect(jsonPath("$[0].enabled").doesNotExist());

        assertThat(ATLAS.requests()).hasSize(1);
        assertThat(ATLAS.requests().get(0).uri()).isEqualTo("/api/categories?enabled=true");
        assertThat(ATLAS.requests().get(0).header("Authorization")).isEqualTo("Bearer " + token);
        assertThat(CATEDRA.requests()).as("el catálogo nunca va directo a la cátedra").isEmpty();
    }

    @Test
    void losMedicosDeUnaEspecialidadSalenPaginadosConLaMismaFormaQueLasReservas() throws Exception {
        String token = tokenDe("ana.demo");
        ATLAS.reply(Reply.json(200, MEDICOS));

        pedir(token, "/api/specialties/101/professionals").andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(202))
                .andExpect(jsonPath("$.items[0].firstName").value("Martin"))
                .andExpect(jsonPath("$.items[0].lastName").value("Rivas"))
                .andExpect(jsonPath("$.items[0].category").doesNotExist())
                .andExpect(jsonPath("$.items[0].enabled").doesNotExist())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));

        assertThat(ATLAS.requests().get(0).uri())
                .isEqualTo("/api/professionals?categoryId=101&enabled=true&page=0&size=20");
        assertThat(ATLAS.requests().get(0).header("Authorization")).isEqualTo("Bearer " + token);
    }

    @Test
    void elNombreLaPaginaYElTamanoLleganAAtlas() throws Exception {
        String token = tokenDe("ana.demo");
        ATLAS.reply(Reply.json(200, VACIA));

        mvc.perform(get("/api/specialties/101/professionals").param("name", "  Rivas ").param("page", "2")
                        .param("size", "5").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());

        assertThat(ATLAS.requests().get(0).uri())
                .isEqualTo("/api/professionals?categoryId=101&enabled=true&page=2&size=5&name=Rivas");
    }

    @Test
    void unaEspecialidadQueNoExisteDa200ConLaListaVacia() throws Exception {
        String token = tokenDe("ana.demo");
        ATLAS.reply(Reply.json(200, VACIA));

        pedir(token, "/api/specialties/999/professionals").andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalItems").value(0));
        assertThat(ATLAS.requests()).as("una sola llamada: no se pregunta aparte si la especialidad existe")
                .hasSize(1);
    }

    @Test
    void elFlujoDelPacienteEspecialidadMedicoYDisponibilidadHablandoSoloConCronos() throws Exception {
        String token = tokenDe("ana.demo");
        ATLAS.reply(Reply.json(200, CATEGORIAS), Reply.json(200, MEDICOS), Reply.json(200, AGENDA));
        CATEDRA.reply(Reply.json(200, "{\"professionalId\":202,\"occupancies\":[]}"));

        pedir(token, "/api/specialties").andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(101));
        pedir(token, "/api/specialties/101/professionals").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(202));
        pedir(token, "/api/professionals/202/availability?from=" + LUNES + "&to=" + LUNES)
                .andExpect(status().isOk()).andExpect(jsonPath("$.slots.length()").value(2));

        assertThat(ATLAS.requests()).extracting(StubServer.Request::uri).containsExactly(
                "/api/categories?enabled=true",
                "/api/professionals?categoryId=101&enabled=true&page=0&size=20",
                "/api/professionals/202");
        assertThat(CATEDRA.requests()).hasSize(1);
    }

    @Test
    void unAdministradorTambienPuedeConsultar() throws Exception {
        ATLAS.reply(Reply.json(200, CATEGORIAS));

        pedir(tokenSinRol("ROLE_ADMIN"), "/api/specialties").andExpect(status().isOk());
    }

    // ---- validación: no sale nada hacia atlas --------------------------------------------------------------

    @Test
    void parametrosInvalidosDan400NombrandoElCampoYSinLlamarAAtlas() throws Exception {
        String token = tokenDe("ana.demo");
        String[][] casos = {
                {"/api/specialties/101/professionals?size=0", "size"},
                {"/api/specialties/101/professionals?size=101", "size"},
                {"/api/specialties/101/professionals?page=-1", "page"},
                {"/api/specialties/101/professionals?name=" + "x".repeat(101), "name"},
                {"/api/specialties/abc/professionals", "specialtyId"},
                {"/api/specialties/101/professionals?page=uno", "page"}};
        for (String[] caso : casos) {
            pedir(token, caso[0]).andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.fieldErrors[0].field").value(caso[1]));
        }
        assertThat(ATLAS.requests()).isEmpty();
    }

    // ---- seguridad ------------------------------------------------------------------------------------------

    @Test
    void sinTokenDa401YUnTokenSinRolDa403SinLlamarAAtlas() throws Exception {
        for (String ruta : new String[]{"/api/specialties", "/api/specialties/101/professionals"}) {
            pedir(null, ruta).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("NO_AUTENTICADO"));
            pedir(tokenSinRol("ROLE_INVITADO"), ruta).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("SIN_PERMISO"));
        }
        assertThat(ATLAS.requests()).isEmpty();
    }

    @Test
    void soloSePermiteGet() throws Exception {
        String token = tokenDe("ana.demo");

        mvc.perform(post("/api/specialties").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/specialties/101/professionals").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden());
        assertThat(ATLAS.requests()).isEmpty();
    }

    // ---- atlas caído ----------------------------------------------------------------------------------------

    @Test
    void siAtlasEstaCaidoDa503ConSuCodigo() throws Exception {
        String token = tokenDe("ana.demo");
        ATLAS.reply(Reply.problem(503, "DOWN"));

        pedir(token, "/api/specialties").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("CATALOG_UNAVAILABLE"));
        assertThat(ATLAS.requests()).as("el primer intento y un reintento").hasSize(2);

        ATLAS.reset();
        ATLAS.reply(Reply.problem(500, "BOOM"));
        pedir(token, "/api/specialties/101/professionals").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("CATALOG_UNAVAILABLE"));
    }

    @Test
    void elTokenNuncaApareceEnLosLogsAunConAtlasCaido() throws Exception {
        String token = tokenDe("ana.demo");
        try (var log = new LogCapture()) {
            ATLAS.reply(Reply.problem(401, "X"));
            pedir(token, "/api/specialties/101/professionals?name=Rivas").andExpect(status().isServiceUnavailable());

            assertThat(log.text())
                    .contains("evento=atlas.llamada.fallida operacion=consultar_medicos estado=401")
                    .contains("evento=catalogo.no_disponible metodo=GET ruta=/api/specialties/101/professionals")
                    .doesNotContain(token);
        }
    }
}
