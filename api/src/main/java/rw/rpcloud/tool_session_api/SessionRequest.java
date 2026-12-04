package rw.rpcloud.tool_session_api;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

public record SessionRequest(String studentId, String college, String tool) {
	public SessionRequest(String tool) {
		this(null, null, tool);
	}

	@JsonCreator
	public SessionRequest(
			@JsonProperty("studentId") String studentId,
			@JsonProperty("college") String college,
			@JsonProperty("tool") String tool) {
		this.studentId = studentId;
		this.college = college;
		this.tool = tool;
	}
}
