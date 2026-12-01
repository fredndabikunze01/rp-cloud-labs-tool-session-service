package rw.rpcloud.tool_session_api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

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
	public SessionResponse requestSession(@RequestBody SessionRequest request) {
		return toolSessionService.requestSession(request);
	}

	public record HealthResponse(String status) {
	}
}
