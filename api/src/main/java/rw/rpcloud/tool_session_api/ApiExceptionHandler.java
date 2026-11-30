package rw.rpcloud.tool_session_api;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
}
