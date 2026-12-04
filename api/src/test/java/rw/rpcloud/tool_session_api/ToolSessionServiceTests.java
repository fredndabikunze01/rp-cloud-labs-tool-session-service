package rw.rpcloud.tool_session_api;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ToolSessionServiceTests {

	private static final String COLLEGE_NAME = "College of Science and Technology";
	private static final String TOOL_NAME = "MATLAB";

	private JdbcTemplate jdbcTemplate;
	private StringRedisTemplate redisTemplate;
	private ToolSessionService service;

	@BeforeEach
	void setUp() {
		jdbcTemplate = mock(JdbcTemplate.class);
		redisTemplate = mock(StringRedisTemplate.class);
		service = new ToolSessionService(jdbcTemplate, redisTemplate);
		TransactionSynchronizationManager.initSynchronization();
	}

	@AfterEach
	void tearDown() {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	@Test
	void decisionRule1ValidatedAccountAndCapacityAvailableReturnsRequested() {
		stubStudent(20240001L, 1L, "VALIDATED", COLLEGE_NAME, 5);
		stubTool(TOOL_NAME, 10L);
		stubRedisColdCacheReservation(1L, 0L, 1L);
		stubSessionInsert(500L);

		SessionResponse response = service.requestSession(
				new SessionRequest("20240001", COLLEGE_NAME, TOOL_NAME));

		assertTrue(response.success());
		assertEquals("REQUESTED", response.status());
		assertEquals("Your session request has been received.", response.message());
		verify(jdbcTemplate).update(
				contains("INSERT INTO session_event_outbox"),
				eq(500L),
				eq("500"),
				contains("\"sessionId\":500"));
	}

	@Test
	void decisionRule2ValidatedAccountAndCapacityExhaustedThrowsConflict() {
		stubStudent(20240001L, 1L, "VALIDATED", COLLEGE_NAME, 5);
		stubTool(TOOL_NAME, 10L);
		stubRedisColdCacheReservation(1L, 5L, 0L);

		SessionConflictException exception = assertThrows(
				SessionConflictException.class,
				() -> service.requestSession(new SessionRequest("20240001", COLLEGE_NAME, TOOL_NAME)));

		assertEquals("The college has no remaining license capacity.", exception.getMessage());
		verify(jdbcTemplate, never()).queryForObject(contains("INSERT INTO tool_sessions"), eq(Long.class), any(), any());
	}

	@Test
	void decisionRule3UnvalidatedAccountAndCapacityAvailableThrowsConflictWithoutCheckingRedis() {
		stubStudent(20240002L, 1L, "PENDING", COLLEGE_NAME, 5);

		SessionConflictException exception = assertThrows(
				SessionConflictException.class,
				() -> service.requestSession(new SessionRequest("20240002", COLLEGE_NAME, TOOL_NAME)));

		assertEquals("The student account is not validated.", exception.getMessage());
		verify(redisTemplate, never()).hasKey(anyString());
		verify(redisTemplate, never()).execute(any(RedisScript.class), anyList(), any(), any());
	}

	@Test
	void decisionRule4UnvalidatedAccountAndCapacityExhaustedFailsOnValidationFirst() {
		stubStudent(20240003L, 1L, "SUSPENDED", COLLEGE_NAME, 5);

		SessionConflictException exception = assertThrows(
				SessionConflictException.class,
				() -> service.requestSession(new SessionRequest("20240003", COLLEGE_NAME, TOOL_NAME)));

		assertEquals("The student account is not validated.", exception.getMessage());
		verify(redisTemplate, never()).execute(any(RedisScript.class), anyList(), any(), any());
	}

	@Test
	void rejectsBlankOrMalformedStudentId() {
		assertThrows(InvalidSessionRequestException.class,
				() -> service.requestSession(new SessionRequest("   ", COLLEGE_NAME, TOOL_NAME)));
		assertThrows(InvalidSessionRequestException.class,
				() -> service.requestSession(new SessionRequest("abc-123", COLLEGE_NAME, TOOL_NAME)));
		assertThrows(InvalidSessionRequestException.class,
				() -> service.requestSession(new SessionRequest("0", COLLEGE_NAME, TOOL_NAME)));
	}

	@Test
	void rejectsMismatchedCollege() {
		stubStudent(20240001L, 1L, "VALIDATED", COLLEGE_NAME, 5);

		InvalidSessionRequestException exception = assertThrows(
				InvalidSessionRequestException.class,
				() -> service.requestSession(new SessionRequest(
						"20240001", "College of Business and Economics", TOOL_NAME)));

		assertEquals("The requested college does not match the student's registered college.", exception.getMessage());
	}

	@Test
	void throwsNotFoundForUnknownStudentOrUnknownTool() {
		when(jdbcTemplate.queryForMap(contains("FROM students"), eq(99999999L)))
				.thenThrow(new EmptyResultDataAccessException(1));

		assertThrows(SessionNotFoundException.class,
				() -> service.requestSession(new SessionRequest("99999999", COLLEGE_NAME, TOOL_NAME)));

		stubStudent(20240001L, 1L, "VALIDATED", COLLEGE_NAME, 5);
		when(jdbcTemplate.queryForMap(contains("SELECT tool_id, tool_name, is_available"), eq("UnknownTool")))
				.thenThrow(new EmptyResultDataAccessException(1));

		assertThrows(SessionNotFoundException.class,
				() -> service.requestSession(new SessionRequest("20240001", COLLEGE_NAME, "UnknownTool")));
	}

	@ParameterizedTest(name = "BVA capacity={0}, activeSessions={1}, allowed={2}")
	@CsvSource({
			"5, 4, true",
			"5, 5, false",
			"5, 6, false",
			"6, 5, true",
			"100, 99, true",
			"100, 100, false",
			"100, 101, false"
	})
	void enforcesConcurrentSessionCapacityBoundaries(int capacity, long activeSessions, boolean shouldSucceed) {
		stubStudent(20240001L, 7L, "VALIDATED", COLLEGE_NAME, capacity);
		stubTool(TOOL_NAME, 10L);
		long simulatedLuaResult = activeSessions >= capacity ? 0L : activeSessions + 1L;
		stubRedisColdCacheReservation(7L, activeSessions, simulatedLuaResult);
		stubSessionInsert(900L);

		if (shouldSucceed) {
			SessionResponse response = service.requestSession(
					new SessionRequest("20240001", COLLEGE_NAME, TOOL_NAME));
			assertTrue(response.success());
			assertEquals("REQUESTED", response.status());
		} else {
			SessionConflictException exception = assertThrows(
					SessionConflictException.class,
					() -> service.requestSession(new SessionRequest("20240001", COLLEGE_NAME, TOOL_NAME)));
			assertEquals("The college has no remaining license capacity.", exception.getMessage());
		}
	}

	private void stubStudent(long studentId, long collegeId, String status, String collegeName, int capacity) {
		when(jdbcTemplate.queryForMap(contains("FROM students"), eq(studentId)))
				.thenReturn(Map.of(
						"student_id", studentId,
						"college_id", collegeId,
						"account_status", status,
						"college_name", collegeName,
						"license_capacity", capacity));
	}

	private void stubTool(String toolName, long toolId) {
		when(jdbcTemplate.queryForMap(contains("SELECT tool_id, tool_name, is_available"), eq(toolName)))
				.thenReturn(Map.of(
						"tool_id", toolId,
						"tool_name", toolName,
						"is_available", true));
	}

	@SuppressWarnings("unchecked")
	private void stubRedisColdCacheReservation(long collegeId, long dbCount, long luaReturnValue) {
		String key = "college:" + collegeId + ":tool:10:active-sessions";
		when(redisTemplate.hasKey(key)).thenReturn(false);
		when(jdbcTemplate.queryForObject(
				contains("SELECT COUNT(*) FROM tool_sessions"),
				eq(Long.class),
				any(Object[].class)))
				.thenReturn(dbCount);
		when(redisTemplate.execute(
				any(RedisScript.class),
				eq(List.of(key)),
				eq(Long.toString(dbCount)),
				anyString()))
				.thenReturn(luaReturnValue);
	}

	private void stubSessionInsert(long sessionId) {
		when(jdbcTemplate.queryForObject(
				contains("INSERT INTO tool_sessions"),
				eq(Long.class),
				anyLong(),
				anyLong(),
				anyLong()))
				.thenReturn(sessionId);
	}
}
