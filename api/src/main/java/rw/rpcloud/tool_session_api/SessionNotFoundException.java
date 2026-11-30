package rw.rpcloud.tool_session_api;

public class SessionNotFoundException extends RuntimeException {
	public SessionNotFoundException(String message) {
		super(message);
	}
}
