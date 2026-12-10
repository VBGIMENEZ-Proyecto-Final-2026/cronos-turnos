package ar.edu.um.cronos.adapters.in.web;

import ar.edu.um.cronos.domain.Reservation;
import ar.edu.um.cronos.domain.ReservationStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Un proceso de reserva tal como lo ve su dueño. No expone cómo lo conoce la cátedra ({@code holdId},
 * {@code reservationProcessId}) ni el usuario: son detalles internos. Los datos del profesional son los de cuando
 * se reservó, no el catálogo vigente. {@code phoneSubmitted} dice si ya se mandó el teléfono a la cátedra (el número no se
 * guarda ni se devuelve). {@code lastRejectionReason} es el código con el que la cátedra rechazó el último teléfono (por ejemplo
 * {@code INVALID_PHONE_NUMBER}): el proceso sigue esperando y se puede mandar otro. {@code failureCode} es el motivo de un
 * proceso que terminó mal ({@code FAILED} o {@code INVALID}). Los dos son códigos estables, nunca un texto libre.
 */
record ReservationResponse(
        long id,
        ReservationStatus status,
        long professionalId,
        String professionalFirstName,
        String professionalLastName,
        LocalDate date,
        LocalTime startTime,
        LocalTime endTime,
        String patientFirstName,
        String patientLastName,
        Instant expiresAt,
        boolean phoneRequested,
        boolean phoneSubmitted,
        String lastRejectionReason,
        String failureCode,
        Instant createdAt,
        Instant updatedAt) {

    static ReservationResponse from(Reservation r) {
        return new ReservationResponse(r.id(), r.status(), r.professionalId(), r.professionalFirstName(),
                r.professionalLastName(), r.date(), r.startTime(), r.endTime(), r.patientFirstName(),
                r.patientLastName(), r.expiresAt(), r.phoneRequested(), r.phoneSubmittedAt() != null, r.lastRejectionReason(),
                r.failureCode(), r.createdAt(), r.updatedAt());
    }
}
