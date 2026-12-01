package ar.edu.um.cronos.application.catalog;

import ar.edu.um.cronos.application.port.out.CatalogSearchClient;
import ar.edu.um.cronos.application.port.out.ProfessionalPage;
import ar.edu.um.cronos.domain.Specialty;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Los dos casos de uso del catálogo: qué validan antes de llamar a atlas y qué le pasan. */
class ListProfessionalsTest {

    /** Anota cada búsqueda que le llega, para ver si se llamó a atlas y con qué. */
    private static final class CatalogoFalso implements CatalogSearchClient {

        final List<String> llamadas = new ArrayList<>();

        @Override
        public List<Specialty> findSpecialties(String userToken) {
            llamadas.add("especialidades token=" + userToken);
            return List.of(new Specialty(101, "Cardiologia"));
        }

        @Override
        public ProfessionalPage findProfessionals(long specialtyId, String name, int page, int size, String userToken) {
            llamadas.add("medicos " + specialtyId + " name=" + name + " page=" + page + " size=" + size
                    + " token=" + userToken);
            return new ProfessionalPage(List.of(), page, size, 0, 0);
        }
    }

    private final CatalogoFalso catalogo = new CatalogoFalso();
    private final ListProfessionals medicos = new ListProfessionals(catalogo);

    @Test
    void sinParametrosPideLaPrimeraPaginaDeVeinteSinFiltro() {
        medicos.execute(101, null, null, null, "jwt");

        assertThat(catalogo.llamadas).containsExactly("medicos 101 name=null page=0 size=20 token=jwt");
    }

    @Test
    void elNombreSeLimpiaYEnBlancoEsComoNoMandarlo() {
        medicos.execute(101, "  Rivas  ", 1, 5, "jwt");
        medicos.execute(101, "   ", 0, 5, "jwt");

        assertThat(catalogo.llamadas).containsExactly("medicos 101 name=Rivas page=1 size=5 token=jwt",
                "medicos 101 name=null page=0 size=5 token=jwt");
    }

    @Test
    void losBordesValidosPasan() {
        medicos.execute(101, "x".repeat(ListProfessionals.MAX_NAME_LENGTH), 0, 1, "jwt");
        medicos.execute(101, null, 1_000_000, ListProfessionals.MAX_SIZE, "jwt");

        assertThat(catalogo.llamadas).hasSize(2);
    }

    @Test
    void unParametroFueraDeRangoSeRechazaNombrandoloYSinLlamarAAtlas() {
        record Caso(String nombre, Integer page, Integer size, String parametro) {
        }
        for (Caso caso : List.of(new Caso(null, -1, null, "page"), new Caso(null, 1_000_001, null, "page"),
                new Caso(null, null, 0, "size"), new Caso(null, null, ListProfessionals.MAX_SIZE + 1, "size"),
                new Caso("x".repeat(ListProfessionals.MAX_NAME_LENGTH + 1), null, null, "name"))) {
            assertThatThrownBy(() -> medicos.execute(101, caso.nombre(), caso.page(), caso.size(), "jwt"))
                    .as(caso.toString())
                    .isInstanceOfSatisfying(InvalidCatalogSearchException.class,
                            e -> assertThat(e.parameter()).isEqualTo(caso.parametro()));
        }
        assertThat(catalogo.llamadas).isEmpty();
    }

    @Test
    void elMensajeDelErrorNoRepiteElValorRecibido() {
        String nombre = "nombre-larguisimo-".repeat(10);

        assertThatThrownBy(() -> medicos.execute(101, nombre, null, null, "jwt"))
                .hasMessageNotContaining(nombre);
    }

    @Test
    void lasEspecialidadesSePidenConElTokenDelUsuarioTalCual() {
        var especialidades = new ListSpecialties(catalogo).execute("jwt-del-usuario");

        assertThat(especialidades).containsExactly(new Specialty(101, "Cardiologia"));
        assertThat(catalogo.llamadas).containsExactly("especialidades token=jwt-del-usuario");
    }
}
