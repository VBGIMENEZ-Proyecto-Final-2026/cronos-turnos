package ar.edu.um.cronos.domain;

/** Un médico en un listado: lo justo para elegirlo y después pedir su disponibilidad. */
public record ProfessionalSummary(long id, String firstName, String lastName) {
}
