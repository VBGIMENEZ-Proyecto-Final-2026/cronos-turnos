package ar.edu.um.cronos.domain;

/**
 * Una especialidad del catálogo tal como la ve el paciente. En atlas y en la cátedra se llama "categoría"; hacia el
 * cliente, cronos la expone como especialidad (issue #23).
 */
public record Specialty(long id, String name) {
}
