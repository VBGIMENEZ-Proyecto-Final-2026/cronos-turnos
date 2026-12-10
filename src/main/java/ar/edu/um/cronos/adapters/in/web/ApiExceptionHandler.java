package ar.edu.um.cronos.adapters.in.web;

import ar.edu.um.cronos.application.availability.InvalidDateRangeException;
import ar.edu.um.cronos.application.catalog.InvalidCatalogSearchException;
import ar.edu.um.cronos.application.port.out.CatalogUnavailableException;
import ar.edu.um.cronos.application.port.out.CatedraFailure;
import ar.edu.um.cronos.application.port.out.CatedraRejectedException;
import ar.edu.um.cronos.application.port.out.CatedraUnavailableException;
import ar.edu.um.cronos.application.port.out.EmailAlreadyUsedException;
import ar.edu.um.cronos.application.port.out.LoginAlreadyUsedException;
import ar.edu.um.cronos.application.port.out.PhoneUnavailableException;
import ar.edu.um.cronos.application.port.out.ProfessionalNotFoundException;
import ar.edu.um.cronos.application.port.out.ReservationConflictException;
import ar.edu.um.cronos.application.reservation.InvalidSlotException;
import ar.edu.um.cronos.application.reservation.InvalidCancellationReasonException;
import ar.edu.um.cronos.application.reservation.InvalidPageException;
import ar.edu.um.cronos.application.reservation.PhoneAlreadySubmittedException;
import ar.edu.um.cronos.application.reservation.PhoneNotRequestedException;
import ar.edu.um.cronos.application.reservation.ProfessionalDisabledException;
import ar.edu.um.cronos.application.reservation.ReservationExpiredException;
import ar.edu.um.cronos.application.reservation.ReservationInProgressException;
import ar.edu.um.cronos.application.reservation.ReservationNotCancellableException;
import ar.edu.um.cronos.application.reservation.ReservationNotAwaitingPhoneException;
import ar.edu.um.cronos.application.reservation.ReservationNotFoundException;
import ar.edu.um.cronos.application.user.AccountUnavailableException;
import ar.edu.um.cronos.application.user.InvalidCredentialsException;
import ar.edu.um.cronos.domain.InvalidPhoneNumberException;
import jakarta.servlet.http.HttpServletRequest;
import ar.edu.um.cronos.logging.LogEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;
import java.util.Map;

/**
 * Errores de la API como {@code application/problem+json}, con el formato de la referencia de integración
 * (sección 13): {@code title}, {@code status}, {@code message}, {@code path} y {@code code}, y {@code fieldErrors}
 * en los errores de cuerpo. Los mensajes son fijos: no repiten el valor recibido (menos aún una contraseña) ni la
 * causa técnica, que va solo al log y de ella solo la clase.
 */
@RestControllerAdvice
class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /**
     * En el registro, {@code INVALID_PASSWORD} cuando lo único que falla es el largo de una contraseña presente; en
     * cualquier otro caso (falta un campo, un formato o un largo inválido, o cualquier error del login)
     * {@code VALIDATION_ERROR}.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> cuerpoInvalido(MethodArgumentNotValidException e, HttpServletRequest request) {
        List<FieldError> errors = e.getBindingResult().getFieldErrors();
        boolean soloLargoDeContrasena = "registerRequest".equals(e.getBindingResult().getObjectName())
                && e.getBindingResult().getErrorCount() == errors.size() && !errors.isEmpty()
                && errors.stream().allMatch(f -> f.getField().equals("password") && "Size".equals(f.getCode()));
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, soloLargoDeContrasena ? "INVALID_PASSWORD"
                : "VALIDATION_ERROR", request);
        problem.setTitle("Method argument not valid");
        problem.setProperty("message", "error.validation");
        // Solo el nombre del campo y la regla que falló: nunca el valor recibido.
        problem.setProperty("fieldErrors", errors.stream()
                .map(f -> Map.of("objectName", f.getObjectName(), "field", f.getField(),
                        "message", f.getDefaultMessage() == null ? "invalid" : f.getDefaultMessage()))
                .toList());
        return ResponseEntity.badRequest().body(problem);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> cuerpoIlegible(HttpMessageNotReadableException e, HttpServletRequest request) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", request);
        problem.setDetail("El cuerpo de la solicitud no es un JSON válido");
        return ResponseEntity.badRequest().body(problem);
    }

    @ExceptionHandler(LoginAlreadyUsedException.class)
    ResponseEntity<ProblemDetail> loginRepetido(HttpServletRequest request) {
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "USERNAME_ALREADY_EXISTS", request));
    }

    @ExceptionHandler(EmailAlreadyUsedException.class)
    ResponseEntity<ProblemDetail> emailRepetido(HttpServletRequest request) {
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "EMAIL_ALREADY_EXISTS", request));
    }

    /** Un 401 igual para cualquier causa: no dice si el login no existe, la contraseña falló o el usuario no está activo. */
    @ExceptionHandler(InvalidCredentialsException.class)
    ResponseEntity<ProblemDetail> credencialesInvalidas(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(problem(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", request));
    }

    /**
     * Un token válido de un usuario que ya no existe o no está activo: la identidad que afirma ya no vale, así que
     * es el mismo {@code 401 NO_AUTENTICADO} que el de seguridad.
     */
    @ExceptionHandler(AccountUnavailableException.class)
    ResponseEntity<ProblemDetail> cuentaNoDisponible(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .body(problem(HttpStatus.UNAUTHORIZED, "NO_AUTENTICADO", request));
    }

    /**
     * Un parámetro de la ruta o de la consulta que falta o no tiene el formato esperado (por ejemplo, una fecha que
     * no es {@code yyyy-MM-dd}). Solo se nombra el parámetro: el valor recibido no se repite.
     */
    @ExceptionHandler({MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ProblemDetail> parametroInvalido(Exception e, HttpServletRequest request) {
        String parameter = e instanceof MissingServletRequestParameterException missing
                ? missing.getParameterName()
                : ((MethodArgumentTypeMismatchException) e).getName();
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", request);
        problem.setTitle("Method argument not valid");
        problem.setProperty("message", "error.validation");
        problem.setProperty("fieldErrors", List.of(Map.of("objectName", "request", "field", parameter,
                "message", "invalid or missing")));
        return ResponseEntity.badRequest().body(problem);
    }

    @ExceptionHandler(InvalidDateRangeException.class)
    ResponseEntity<ProblemDetail> rangoInvalido(InvalidDateRangeException e, HttpServletRequest request) {
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", request));
    }

    @ExceptionHandler(ProfessionalNotFoundException.class)
    ResponseEntity<ProblemDetail> profesionalInexistente(ProfessionalNotFoundException e,
                                                         HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(problem(HttpStatus.NOT_FOUND, "PROFESSIONAL_NOT_FOUND", request));
    }

    /** Sin catálogo no se puede validar la información vigente (enunciado 8): se responde 503 y se dice cuál. */
    @ExceptionHandler(CatalogUnavailableException.class)
    ResponseEntity<ProblemDetail> catalogoNoDisponible(CatalogUnavailableException e, HttpServletRequest request) {
        LogEvent.warn(log, "catalogo.no_disponible", "metodo", request.getMethod(), "ruta", request.getRequestURI(),
                "estado", 503);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(problem(HttpStatus.SERVICE_UNAVAILABLE, "CATALOG_UNAVAILABLE", request));
    }

    @ExceptionHandler(CatedraUnavailableException.class)
    ResponseEntity<ProblemDetail> catedraNoDisponible(CatedraUnavailableException e, HttpServletRequest request) {
        LogEvent.warn(log, "catedra.no_disponible", "metodo", request.getMethod(), "ruta", request.getRequestURI(),
                "estado", 503);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(problem(HttpStatus.SERVICE_UNAVAILABLE, "CATEDRA_UNAVAILABLE", request));
    }

    // ---- reservas ------------------------------------------------------------------------------------------

    @ExceptionHandler(InvalidSlotException.class)
    ResponseEntity<ProblemDetail> turnoInvalido(InvalidSlotException e, HttpServletRequest request) {
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "INVALID_SLOT", request));
    }

    @ExceptionHandler(ProfessionalDisabledException.class)
    ResponseEntity<ProblemDetail> profesionalDeshabilitado(ProfessionalDisabledException e,
                                                           HttpServletRequest request) {
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "PROFESSIONAL_DISABLED", request));
    }

    @ExceptionHandler(ReservationInProgressException.class)
    ResponseEntity<ProblemDetail> reservaEnCurso(ReservationInProgressException e, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(problem(HttpStatus.CONFLICT, "RESERVATION_IN_PROGRESS", request));
    }

    /** Un parámetro fuera de rango al buscar médicos: se nombra el parámetro, no se repite el valor. */
    @ExceptionHandler(InvalidCatalogSearchException.class)
    ResponseEntity<ProblemDetail> busquedaInvalida(InvalidCatalogSearchException e, HttpServletRequest request) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", request);
        problem.setTitle("Method argument not valid");
        problem.setProperty("message", "error.validation");
        problem.setProperty("fieldErrors", List.of(Map.of("objectName", "request", "field", e.parameter(),
                "message", "out of range")));
        return ResponseEntity.badRequest().body(problem);
    }

    /** Una página o un tamaño fuera de rango en el listado de reservas: se nombra el parámetro, no se repite el valor. */
    @ExceptionHandler(InvalidPageException.class)
    ResponseEntity<ProblemDetail> paginaInvalida(InvalidPageException e, HttpServletRequest request) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", request);
        problem.setTitle("Method argument not valid");
        problem.setProperty("message", "error.validation");
        problem.setProperty("fieldErrors", List.of(Map.of("objectName", "request", "field", e.parameter(),
                "message", "out of range")));
        return ResponseEntity.badRequest().body(problem);
    }

    // ---- cancelar una reserva ------------------------------------------------------------------------------------------

    /** Solo se cancela una reserva confirmada (o ya cancelada, que es idempotente). */
    @ExceptionHandler(ReservationNotCancellableException.class)
    ResponseEntity<ProblemDetail> reservaNoCancelable(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(problem(HttpStatus.CONFLICT, "RESERVATION_NOT_CANCELLABLE", request));
    }

    /** El motivo pasa los 500 caracteres: se nombra el campo y no se repite lo que escribió el usuario. */
    @ExceptionHandler(InvalidCancellationReasonException.class)
    ResponseEntity<ProblemDetail> motivoInvalido(HttpServletRequest request) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", request);
        problem.setTitle("Method argument not valid");
        problem.setProperty("message", "error.validation");
        problem.setProperty("fieldErrors", List.of(Map.of("objectName", "request", "field", "reason",
                "message", "too long")));
        return ResponseEntity.badRequest().body(problem);
    }

    // ---- el teléfono de una reserva: ningún mensaje repite el número recibido -----------------------------------------

    /** La reserva no existe o es de otro usuario: se responde lo mismo, para no revelar que existe la de otro. */
    @ExceptionHandler(ReservationNotFoundException.class)
    ResponseEntity<ProblemDetail> reservaInexistente(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(problem(HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND", request));
    }

    @ExceptionHandler(InvalidPhoneNumberException.class)
    ResponseEntity<ProblemDetail> telefonoInvalido(HttpServletRequest request) {
        return ResponseEntity.badRequest().body(problem(HttpStatus.BAD_REQUEST, "INVALID_PHONE_NUMBER", request));
    }

    /** Todavía no llegó el pedido de teléfono de la cátedra: se puede reintentar en unos segundos. */
    @ExceptionHandler(PhoneNotRequestedException.class)
    ResponseEntity<ProblemDetail> telefonoNoPedido(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem(HttpStatus.CONFLICT, "PHONE_NOT_REQUESTED", request));
    }

    @ExceptionHandler(ReservationNotAwaitingPhoneException.class)
    ResponseEntity<ProblemDetail> reservaNoEsperaTelefono(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(problem(HttpStatus.CONFLICT, "RESERVATION_NOT_AWAITING_PHONE", request));
    }

    @ExceptionHandler(ReservationExpiredException.class)
    ResponseEntity<ProblemDetail> reservaVencida(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem(HttpStatus.CONFLICT, "RESERVATION_EXPIRED", request));
    }

    @ExceptionHandler(PhoneAlreadySubmittedException.class)
    ResponseEntity<ProblemDetail> telefonoYaEnviado(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(problem(HttpStatus.CONFLICT, "PHONE_ALREADY_SUBMITTED", request));
    }

    /** Kafka no respondió a tiempo: nada se marcó, el usuario puede reintentar. (El caso de uso ya dejó su línea de log.) */
    @ExceptionHandler(PhoneUnavailableException.class)
    ResponseEntity<ProblemDetail> telefonoNoEnviado(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(problem(HttpStatus.SERVICE_UNAVAILABLE, "PHONE_DELIVERY_UNAVAILABLE", request));
    }

    @ExceptionHandler(ReservationConflictException.class)
    ResponseEntity<ProblemDetail> reservaModificadaPorOtro(ReservationConflictException e,
                                                           HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(problem(HttpStatus.CONFLICT, "RESERVATION_CONFLICT", request));
    }

    /**
     * La cátedra respondió y rechazó la operación. Los motivos que son cosa del usuario (turno tomado, inválido, hold
     * vencido) se traducen a errores propios; los que serían un error de cronos o de configuración (paciente que no
     * coincide, hold de otra cuenta, cuerpo rechazado) se informan como una falla de la cátedra, sin detalle.
     */
    @ExceptionHandler(CatedraRejectedException.class)
    ResponseEntity<ProblemDetail> catedraRechazo(CatedraRejectedException e, HttpServletRequest request) {
        CatedraFailure failure = e.failure();
        return switch (failure) {
            case SLOT_ALREADY_HELD, SLOT_ALREADY_RESERVED -> ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(problem(HttpStatus.CONFLICT, failure.name(), request));
            case INVALID_SLOT, PROFESSIONAL_DISABLED -> ResponseEntity.badRequest()
                    .body(problem(HttpStatus.BAD_REQUEST, failure.name(), request));
            case PROFESSIONAL_NOT_FOUND -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(problem(HttpStatus.NOT_FOUND, "PROFESSIONAL_NOT_FOUND", request));
            case HOLD_EXPIRED, HOLD_NOT_FOUND -> ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(problem(HttpStatus.CONFLICT, "HOLD_EXPIRED", request));
            // La cátedra no la considera confirmada: cronos la tiene confirmada, así que hay una diferencia que conviene mirar,
            // pero para el usuario es lo mismo que no poder cancelarla.
            case RESERVATION_NOT_CANCELLABLE -> ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(problem(HttpStatus.CONFLICT, "RESERVATION_NOT_CANCELLABLE", request));
            default -> {
                LogEvent.error(log, "catedra.rechazo_inesperado", e, "motivo", failure, "metodo", request.getMethod(),
                        "ruta", request.getRequestURI(), "estado", 502);
                yield ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                        .body(problem(HttpStatus.BAD_GATEWAY, "CATEDRA_ERROR", request));
            }
        };
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<ProblemDetail> baseNoDisponible(RuntimeException e, HttpServletRequest request) {
        LogEvent.warn(log, "base_de_datos.no_disponible", "motivo", e.getClass().getSimpleName(),
                "metodo", request.getMethod(), "ruta", request.getRequestURI(), "estado", 503);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(problem(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE", request));
    }

    private static ProblemDetail problem(HttpStatus status, String code, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        problem.setTitle(status.getReasonPhrase());
        problem.setProperty("message", "error.http." + status.value());
        problem.setProperty("path", request.getRequestURI());
        problem.setProperty("code", code);
        return problem;
    }
}
