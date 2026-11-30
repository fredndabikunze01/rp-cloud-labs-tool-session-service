package rw.rpcloud.tool_session_api;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ToolSessionControllerTests {

	private MockMvc mockMvc;
	private ToolSessionService toolSessionService;

	@BeforeEach
	void setUp() {
		toolSessionService = mock(ToolSessionService.class);
		mockMvc = MockMvcBuilders.standaloneSetup(new ToolSessionController(toolSessionService)).build();
	}

	@Test
	void healthReturnsUpStatus() throws Exception {
		mockMvc.perform(get("/health"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UP"));
	}

	@Test
	void sessionRequestReturnsServiceResult() throws Exception {
		when(toolSessionService.requestSession(new SessionRequest(
				"20240001", "College of Science", "MATLAB")))
				.thenReturn(new SessionResponse(true, "REQUESTED", "Your session request has been received."));

		mockMvc.perform(post("/sessions")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "studentId": "20240001",
								  "college": "College of Science",
								  "tool": "MATLAB"
								}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.success").value(true))
				.andExpect(jsonPath("$.status").value("REQUESTED"))
				.andExpect(jsonPath("$.message").value("Your session request has been received."));
	}
}
