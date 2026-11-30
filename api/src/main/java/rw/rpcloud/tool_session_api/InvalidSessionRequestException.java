package rw.rpcloud.tool_session_api;

public class InvalidSessionRequestException extends RuntimeException {
	public InvalidSessionRequestException(String message) {
		super(message);
	}
}
