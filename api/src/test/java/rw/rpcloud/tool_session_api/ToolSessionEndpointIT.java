package rw.rpcloud.tool_session_api;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ToolSessionEndpointIT {

	private static final String COLLEGE_CST = "College of Science and Technology";
	private static final String COLLEGE_CBE = "College of Business and Economics";
	private static final String TOOL_MATLAB = "MATLAB";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private StringRedisTemplate redisTemplate;

	private long cstCollegeId;
	private long cbeCollegeId;
	private long validatedStudentId;
	private long pendingStudentId;
	private long matlabToolId;

	@DynamicPropertySource
	static void containerProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url",
				() -> envOrDefault("IT_DATASOURCE_URL", "jdbc:postgresql://localhost:5433/rp_cloud_labs"));
		registry.add("spring.datasource.username",
				() -> envOrDefault("IT_DATASOURCE_USERNAME", "rp_user"));
		registry.add("spring.datasource.password",
				() -> envOrDefault("IT_DATASOURCE_PASSWORD", "rp_password"));
		registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
		registry.add("spring.data.redis.host",
				() -> envOrDefault("IT_REDIS_HOST", "localhost"));
		registry.add("spring.data.redis.port",
				() -> envOrDefault("IT_REDIS_PORT", "6379"));
	}

	private static String envOrDefault(String key, String defaultValue) {
		String value = System.getenv(key);
		return value == null || value.isBlank() ? defaultValue : value;
	}

	@BeforeEach
	void resetTestData() {
		jdbcTemplate.execute("TRUNCATE TABLE session_event_outbox, tool_sessions, students, tools, colleges RESTART IDENTITY CASCADE");

		cstCollegeId = jdbcTemplate.queryForObject(
				"INSERT INTO colleges (college_name, license_capacity) VALUES (?, 5) RETURNING college_id",
				Long.class,
				COLLEGE_CST);
		cbeCollegeId = jdbcTemplate.queryForObject(
				"INSERT INTO colleges (college_name, license_capacity) VALUES (?, 100) RETURNING college_id",
				Long.class,
				COLLEGE_CBE);

		validatedStudentId = jdbcTemplate.queryForObject(
				"INSERT INTO students (full_name, email, college_id, account_status) VALUES (?, ?, ?, 'VALIDATED') RETURNING student_id",
				Long.class,
				"Alice Mukamana",
				"alice@rp.ac.rw",
				cstCollegeId);
		pendingStudentId = jdbcTemplate.queryForObject(
				"INSERT INTO students (full_name, email, college_id, account_status) VALUES (?, ?, ?, 'PENDING') RETURNING student_id",
				Long.class,
				"Bob Habimana",
				"bob@rp.ac.rw",
				cstCollegeId);

		matlabToolId = jdbcTemplate.queryForObject(
				"INSERT INTO tools (tool_name, description) VALUES (?, ?) RETURNING tool_id",
				Long.class,
				TOOL_MATLAB,
				"Numerical computing environment");

		redisTemplate.delete("college:" + cstCollegeId + ":tool:" + matlabToolId + ":active-sessions");
		redisTemplate.delete("college:" + cbeCollegeId + ":tool:" + matlabToolId + ":active-sessions");
	}

	@Test
	void tc01ValidRequestCreatesSessionOutboxAndIncrementsRedis() throws Exception {
		mockMvc.perform(post("/sessions")
						.contentType(MediaType.APPLICATION_JSON)
						.content(sessionJson(validatedStudentId, COLLEGE_CST, TOOL_MATLAB)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.success").value(true))
				.andExpect(jsonPath("$.status").value("REQUESTED"))
				.andExpect(jsonPath("$.message").value("Your session request has been received."));

		Integer sessionCount = jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM tool_sessions WHERE student_id = ? AND tool_id = ? AND status = 'REQUESTED'",
				Integer.class, validatedStudentId, matlabToolId);
		Integer outboxCount = jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM session_event_outbox",
				Integer.class);
		String cachedCount = redisTemplate.opsForValue().get(
				"college:" + cstCollegeId + ":tool:" + matlabToolId + ":active-sessions");

		assertEquals(1, sessionCount);
		assertEquals(1, outboxCount);
		assertEquals("1", cachedCount);
	}

	@Test
	void tc02And03InvalidInputsAndMismatchedCollegeReturn400() throws Exception {
		mockMvc.perform(post("/sessions")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"studentId":"abc-123","college":"College of Science and Technology","tool":"MATLAB"}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.success").value(false))
				.andExpect(jsonPath("$.status").value("REJECTED"))
				.andExpect(jsonPath("$.message").value("Student ID must be a positive number."));

		mockMvc.perform(post("/sessions")
						.contentType(MediaType.APPLICATION_JSON)
						.content(sessionJson(validatedStudentId, COLLEGE_CBE, TOOL_MATLAB)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.success").value(false))
				.andExpect(jsonPath("$.status").value("REJECTED"))
				.andExpect(jsonPath("$.message").value("The requested college does not match the student's registered college."));
	}

	@Test
	void tc04And05UnknownStudentOrToolReturns404() throws Exception {
		mockMvc.perform(post("/sessions")
						.contentType(MediaType.APPLICATION_JSON)
						.content(sessionJson(99999999L, COLLEGE_CST, TOOL_MATLAB)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value("REJECTED"))
				.andExpect(jsonPath("$.message").value("Student account was not found."));

		mockMvc.perform(post("/sessions")
						.contentType(MediaType.APPLICATION_JSON)
						.content(sessionJson(validatedStudentId, COLLEGE_CST, "UnknownTool")))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value("REJECTED"))
				.andExpect(jsonPath("$.message").value("Learning tool was not found."));
	}

	@Test
	void tc06DecisionRule3UnvalidatedAccountWithAvailableCapacityReturns409() throws Exception {
		mockMvc.perform(post("/sessions")
						.contentType(MediaType.APPLICATION_JSON)
						.content(sessionJson(pendingStudentId, COLLEGE_CST, TOOL_MATLAB)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.success").value(false))
				.andExpect(jsonPath("$.status").value("REJECTED"))
				.andExpect(jsonPath("$.message").value("The student account is not validated."));

		Integer sessionCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM tool_sessions", Integer.class);
		assertEquals(0, sessionCount);
	}

	@Test
	void tc07And08LowerBoundaryCapacity5AndNonConsumingStatuses() throws Exception {
		// Seed 4 capacity-consuming sessions (below min limit 5) and 2 non-consuming sessions
		insertSessions(validatedStudentId, "ACTIVE", 2);
		insertSessions(validatedStudentId, "APPROVED", 1);
		insertSessions(validatedStudentId, "REQUESTED", 1);
		insertSessions(validatedStudentId, "COMPLETED", 1);
		insertSessions(validatedStudentId, "REJECTED", 1);

		// 5th consuming session (at boundary 4 -> 5) must succeed
		mockMvc.perform(post("/sessions")
						.contentType(MediaType.APPLICATION_JSON)
						.content(sessionJson(validatedStudentId, COLLEGE_CST, TOOL_MATLAB)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("REQUESTED"));

		// 6th consuming session (at boundary 5/5) must fail with 409
		mockMvc.perform(post("/sessions")
						.contentType(MediaType.APPLICATION_JSON)
						.content(sessionJson(validatedStudentId, COLLEGE_CST, TOOL_MATLAB)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value("REJECTED"))
				.andExpect(jsonPath("$.message").value("The college has no remaining license capacity."));
	}

	@Test
	void decisionRule4UnvalidatedAccountWhenCapacityExhaustedStillReportsUnvalidated() throws Exception {
		insertSessions(validatedStudentId, "ACTIVE", 5);

		mockMvc.perform(post("/sessions")
						.contentType(MediaType.APPLICATION_JSON)
						.content(sessionJson(pendingStudentId, COLLEGE_CST, TOOL_MATLAB)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value("REJECTED"))
				.andExpect(jsonPath("$.message").value("The student account is not validated."));
	}

	@Test
	void upperBoundaryCapacity100AndDatabaseRangeConstraint() throws Exception {
		long cbeStudentId = jdbcTemplate.queryForObject(
				"INSERT INTO students (full_name, email, college_id, account_status) VALUES (?, ?, ?, 'VALIDATED') RETURNING student_id",
				Long.class,
				"Diane Uwimana",
				"diane@rp.ac.rw",
				cbeCollegeId);
		insertSessions(cbeStudentId, "ACTIVE", 99);

		// 100th session (99 -> 100) must succeed
		mockMvc.perform(post("/sessions")
						.contentType(MediaType.APPLICATION_JSON)
						.content(sessionJson(cbeStudentId, COLLEGE_CBE, TOOL_MATLAB)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("REQUESTED"));

		// 101st attempt (at 100/100) must fail with 409
		mockMvc.perform(post("/sessions")
						.contentType(MediaType.APPLICATION_JSON)
						.content(sessionJson(cbeStudentId, COLLEGE_CBE, TOOL_MATLAB)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("The college has no remaining license capacity."));

		// Database check constraint (V3) enforces license_capacity BETWEEN 5 AND 100
		assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
				"INSERT INTO colleges (college_name, license_capacity) VALUES (?, ?)",
				"Invalid Min College", 4));
		assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
				"INSERT INTO colleges (college_name, license_capacity) VALUES (?, ?)",
				"Invalid Max College", 101));
	}

	private void insertSessions(long studentId, String status, int count) {
		for (int i = 0; i < count; i++) {
			jdbcTemplate.update(
					"INSERT INTO tool_sessions (student_id, college_id, tool_id, status) "
							+ "VALUES (?, (SELECT college_id FROM students WHERE student_id = ?), ?, ?)",
					studentId, studentId, matlabToolId, status);
		}
	}

	private String sessionJson(long studentId, String college, String tool) {
		return """
				{"studentId":"%d","college":"%s","tool":"%s"}
				""".formatted(studentId, college, tool);
	}
}
