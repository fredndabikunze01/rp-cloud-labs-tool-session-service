package rw.rpcloud.tool_session_api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

import java.util.List;
import java.util.Map;

@RestController
public class ToolSessionController {

	private final ToolSessionService toolSessionService;

	public ToolSessionController(ToolSessionService toolSessionService) {
		this.toolSessionService = toolSessionService;
	}

	@GetMapping("/health")
	public HealthResponse health() {
		return new HealthResponse("UP");
	}

	@PostMapping("/sessions")
	public SessionResponse requestSession(
			@AuthenticationPrincipal StudentPrincipal principal,
			@RequestBody SessionRequest request) {
		return toolSessionService.requestSession(principal, request);
	}

	@GetMapping("/tools")
	public List<Map<String, Object>> listTools() {
		return toolSessionService.listTools();
	}

	@GetMapping("/tools/{toolId}")
	public Map<String, Object> getTool(@PathVariable long toolId) {
		return toolSessionService.getTool(toolId);
	}

	@GetMapping("/students/me")
	public Map<String, Object> getProfile(@AuthenticationPrincipal StudentPrincipal principal) {
		return toolSessionService.getProfile(principal);
	}

	@GetMapping("/students/me/status")
	public Map<String, Object> getStatus(@AuthenticationPrincipal StudentPrincipal principal) {
		Map<String, Object> profile = toolSessionService.getProfile(principal);
		return Map.of("studentId", profile.get("student_id"),
				"accountStatus", profile.get("account_status"));
	}

	@GetMapping("/sessions")
	public List<Map<String, Object>> listSessions(@AuthenticationPrincipal StudentPrincipal principal) {
		return toolSessionService.listMySessions(principal);
	}

	@GetMapping("/sessions/{sessionId}")
	public Map<String, Object> getSession(
			@AuthenticationPrincipal StudentPrincipal principal,
			@PathVariable long sessionId) {
		return toolSessionService.getMySession(principal, sessionId);
	}

	@PostMapping("/sessions/{sessionId}/end")
	public SessionResponse endSession(
			@AuthenticationPrincipal StudentPrincipal principal,
			@PathVariable long sessionId) {
		return toolSessionService.endSession(principal, sessionId);
	}

	@PutMapping("/admin/tools/{toolId}/availability")
	public SessionResponse setToolAvailability(
			@PathVariable long toolId,
			@RequestBody AvailabilityRequest request) {
		toolSessionService.setToolAvailability(toolId, request.available());
		return new SessionResponse(true, "UPDATED", "Learning tool availability has been updated.");
	}

	@PutMapping("/admin/colleges/{collegeId}/tools/{toolId}/capacity")
	public SessionResponse setLicenseCapacity(
			@PathVariable long collegeId,
			@PathVariable long toolId,
			@RequestBody CapacityRequest request) {
		toolSessionService.setLicenseCapacity(collegeId, toolId, request.capacity());
		return new SessionResponse(true, "UPDATED", "College tool license capacity has been updated.");
	}

	public record HealthResponse(String status) {
	}

	public record AvailabilityRequest(boolean available) {
	}

	public record CapacityRequest(int capacity) {
	}
}
