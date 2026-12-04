package rw.rpcloud.tool_session_api;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;

class ToolSessionControllerTests {

	private MockMvc mockMvc;
	private ToolSessionService toolSessionService;

	@BeforeEach
	void setUp() {
		toolSessionService = mock(ToolSessionService.class);
		mockMvc = MockMvcBuilders.standaloneSetup(new ToolSessionController(toolSessionService))
				.setControllerAdvice(new ApiExceptionHandler())
				.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
				.build();
	}

	@Test
	void healthReturnsUpStatus() throws Exception {
		mockMvc.perform(get("/health"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UP"));
	}

	@Test
	void sessionRequestReturnsServiceResult() throws Exception {
		when(toolSessionService.requestSession(null, new SessionRequest(
				"26RP00406", "College of Science", "MATLAB")))
				.thenReturn(new SessionResponse(true, "REQUESTED", "Your session request has been received."));

		mockMvc.perform(post("/sessions")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "studentId": "26RP00406",
								  "college": "College of Science",
								  "tool": "MATLAB"
								}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.success").value(true))
				.andExpect(jsonPath("$.status").value("REQUESTED"))
				.andExpect(jsonPath("$.message").value("Your session request has been received."));
	}

	@Test
	void invalidRequestReturns400Rejected() throws Exception {
		when(toolSessionService.requestSession(null, new SessionRequest(
				"26RP00406", "College of Science", "MATLAB")))
				.thenThrow(new InvalidSessionRequestException("Student ID, college, and tool are required."));

		mockMvc.perform(post("/sessions")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "studentId": "26RP00406",
								  "college": "College of Science",
								  "tool": "MATLAB"
								}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.success").value(false))
				.andExpect(jsonPath("$.status").value("REJECTED"))
				.andExpect(jsonPath("$.message").value("Student ID, college, and tool are required."));
	}

	@Test
	void missingStudentOrToolReturns404Rejected() throws Exception {
		when(toolSessionService.requestSession(null, new SessionRequest(
				"26RP00406", "College of Science", "MATLAB")))
				.thenThrow(new SessionNotFoundException("Student account was not found."));

		mockMvc.perform(post("/sessions")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "studentId": "26RP00406",
								  "college": "College of Science",
								  "tool": "MATLAB"
								}
								"""))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.success").value(false))
				.andExpect(jsonPath("$.status").value("REJECTED"))
				.andExpect(jsonPath("$.message").value("Student account was not found."));
	}

	@Test
	void conflictReturns409Rejected() throws Exception {
		when(toolSessionService.requestSession(null, new SessionRequest(
				"26RP00406", "College of Science", "MATLAB")))
				.thenThrow(new SessionConflictException("The college has no remaining license capacity."));

		mockMvc.perform(post("/sessions")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "studentId": "26RP00406",
								  "college": "College of Science",
								  "tool": "MATLAB"
								}
								"""))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.success").value(false))
				.andExpect(jsonPath("$.status").value("REJECTED"))
				.andExpect(jsonPath("$.message").value("The college has no remaining license capacity."));
	}
}
