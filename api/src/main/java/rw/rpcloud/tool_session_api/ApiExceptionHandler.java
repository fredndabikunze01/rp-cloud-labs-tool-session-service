package rw.rpcloud.tool_session_api;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

	@ExceptionHandler(InvalidSessionRequestException.class)
	public ResponseEntity<SessionResponse> handleInvalidRequest(InvalidSessionRequestException exception) {
		return ResponseEntity.badRequest()
				.body(new SessionResponse(false, "REJECTED", exception.getMessage()));
	}

	@ExceptionHandler(SessionNotFoundException.class)
	public ResponseEntity<SessionResponse> handleNotFound(SessionNotFoundException exception) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND)
				.body(new SessionResponse(false, "REJECTED", exception.getMessage()));
	}

	@ExceptionHandler(SessionConflictException.class)
	public ResponseEntity<SessionResponse> handleConflict(SessionConflictException exception) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(new SessionResponse(false, "REJECTED", exception.getMessage()));
	}

	@ExceptionHandler(AccessDeniedException.class)
	public ResponseEntity<SessionResponse> handleAccessDenied(AccessDeniedException exception) {
		return ResponseEntity.status(HttpStatus.FORBIDDEN)
				.body(new SessionResponse(false, "REJECTED", "You do not have permission to perform this operation."));
	}

	@ExceptionHandler(DataAccessException.class)
	public ResponseEntity<SessionResponse> handleDataAccess(DataAccessException exception) {
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
				.body(new SessionResponse(false, "REJECTED", "A database error prevented the request."));
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<SessionResponse> handleValidation(MethodArgumentNotValidException exception) {
		return ResponseEntity.badRequest()
				.body(new SessionResponse(false, "REJECTED", "The submitted information is invalid."));
	}
}
