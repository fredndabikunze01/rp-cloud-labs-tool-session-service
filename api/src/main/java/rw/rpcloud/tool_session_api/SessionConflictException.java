package rw.rpcloud.tool_session_api;

public class SessionConflictException extends RuntimeException {
	public SessionConflictException(String message) {
		super(message);
	}
}
