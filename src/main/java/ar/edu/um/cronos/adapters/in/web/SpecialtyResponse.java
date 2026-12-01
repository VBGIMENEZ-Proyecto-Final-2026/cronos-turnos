package ar.edu.um.cronos.adapters.in.web;

import ar.edu.um.cronos.domain.Specialty;

/** Una especialidad para el paciente. No lleva {@code enabled}: todas las que ve se pueden elegir. */
record SpecialtyResponse(long id, String name) {

    static SpecialtyResponse from(Specialty specialty) {
        return new SpecialtyResponse(specialty.id(), specialty.name());
    }
}
