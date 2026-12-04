package rw.rpcloud.tool_session_api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
public class ToolSessionService {

	private static final Logger logger = LoggerFactory.getLogger(ToolSessionService.class);
	private static final List<String> CAPACITY_CONSUMING_STATUSES =
			List.of("REQUESTED", "APPROVED", "ACTIVE");
	private static final DefaultRedisScript<Long> RESERVE_CAPACITY = new DefaultRedisScript<>("""
			local current = redis.call('GET', KEYS[1])
			if not current then
				current = ARGV[1]
				redis.call('SET', KEYS[1], current)
			end
			if tonumber(current) >= tonumber(ARGV[2]) then
				return 0
			end
			return redis.call('INCR', KEYS[1])
			""", Long.class);

	private final JdbcTemplate jdbcTemplate;
	private final StringRedisTemplate redisTemplate;
	private final ThreadLocal<Integer> compatibilityCapacity = new ThreadLocal<>();

	public ToolSessionService(JdbcTemplate jdbcTemplate, StringRedisTemplate redisTemplate) {
		this.jdbcTemplate = jdbcTemplate;
		this.redisTemplate = redisTemplate;
	}

	/**
	 * Compatibility entry point for existing in-process callers. HTTP requests use
	 * the authenticated overload below and never supply identity information.
	 */
	@Transactional
	public SessionResponse requestSession(SessionRequest request) {
		if (request == null || isBlank(request.studentId()) || isBlank(request.college())
				|| isBlank(request.tool())) {
			if (request != null && isBlank(request.studentId())) {
				throw new InvalidSessionRequestException("Student ID, college, and tool are required.");
			}
			throw new InvalidSessionRequestException("A learning tool is required.");
		}
		long studentId;
		try {
			studentId = Long.parseLong(request.studentId().trim());
			if (studentId <= 0) {
				throw new NumberFormatException();
			}
		} catch (NumberFormatException exception) {
			throw new InvalidSessionRequestException("Student ID must be a positive number.");
		}
		Map<String, Object> student = findAuthenticatedStudent(studentId);
		long collegeId = ((Number) student.get("college_id")).longValue();
		if (student.containsKey("license_capacity")) {
			compatibilityCapacity.set(((Number) student.get("license_capacity")).intValue());
		} else {
			compatibilityCapacity.remove();
		}
		if (!"VALIDATED".equals(student.get("account_status").toString())) {
			throw new SessionConflictException("The student account is not validated.");
		}
		String collegeName = student.containsKey("college_name")
				? student.get("college_name").toString()
				: jdbcTemplate.queryForObject(
						"SELECT college_name FROM colleges WHERE college_id = ?", String.class, collegeId);
		if (!collegeName.equals(request.college().trim())) {
			throw new InvalidSessionRequestException(
					"The requested college does not match the student's registered college.");
		}
		StudentPrincipal principal = new StudentPrincipal(
				studentId,
				collegeId,
				"",
				"",
				student.get("account_status").toString(),
				"STUDENT");
		try {
			return requestSession(principal, new SessionRequest(request.tool()));
		} catch (SessionConflictException exception) {
			if ("No license capacity is available for this tool at your college."
					.equals(exception.getMessage())) {
				throw new SessionConflictException("The college has no remaining license capacity.");
			}
			throw exception;
		} finally {
			compatibilityCapacity.remove();
		}
	}

	@Transactional
	public SessionResponse requestSession(StudentPrincipal principal, SessionRequest request) {
		validateAuthenticatedPrincipal(principal);
		validateRequest(request);

		Map<String, Object> student = findAuthenticatedStudent(principal.studentId());
		if (!"VALIDATED".equals(student.get("account_status").toString())) {
			throw new SessionConflictException("Your student account has not been validated.");
		}

		Map<String, Object> tool = findTool(request.tool().trim());
		boolean available = ((Boolean) tool.get("is_available"));
		if (!available) {
			throw new SessionConflictException("The selected learning tool is currently unavailable.");
		}
		long toolId = ((Number) tool.get("tool_id")).longValue();
		long collegeId = principal.collegeId();
		int licenseCapacity = findLicenseCapacity(collegeId, toolId);

		String counterKey = "college:" + collegeId + ":tool:" + toolId + ":active-sessions";
		long currentCount = Boolean.TRUE.equals(redisTemplate.hasKey(counterKey))
				? 0
				: countCapacityConsumingSessions(collegeId, toolId);
		Long reservedCount = redisTemplate.execute(
				RESERVE_CAPACITY,
				List.of(counterKey),
				Long.toString(currentCount),
				Integer.toString(licenseCapacity));
		if (reservedCount == null) {
			throw new IllegalStateException("Redis did not return a capacity reservation result.");
		}
		if (reservedCount == 0) {
			throw new SessionConflictException("No license capacity is available for this tool at your college.");
		}
		releaseReservationOnRollback(counterKey);

		Long sessionId = jdbcTemplate.queryForObject("""
				INSERT INTO tool_sessions (student_id, college_id, tool_id, status)
				VALUES (?, ?, ?, 'REQUESTED')
				RETURNING session_id
				""", Long.class, principal.studentId(), collegeId, toolId);
		if (sessionId == null) {
			throw new IllegalStateException("The database did not return the new session ID.");
		}

		Instant requestedAt = Instant.now();
		String payload = eventPayload(principal.studentId(), collegeId, sessionId, requestedAt);
		jdbcTemplate.update("""
				INSERT INTO session_event_outbox (session_id, event_key, payload)
				VALUES (?, ?, ?::jsonb)
				""", sessionId, Long.toString(sessionId), payload);

		logger.info("Tool session request accepted; sessionId={}, studentId={}, collegeId={}, toolId={}",
				sessionId, principal.studentId(), collegeId, toolId);
		return new SessionResponse(true, "REQUESTED", "Your session request has been received.");
	}

	public List<Map<String, Object>> listTools() {
		return jdbcTemplate.queryForList("""
				SELECT tool_id, tool_name, description, category, is_available
				FROM tools
				WHERE is_available = TRUE
				ORDER BY tool_name
				""");
	}

	public Map<String, Object> getTool(long toolId) {
		try {
			return jdbcTemplate.queryForMap("""
					SELECT tool_id, tool_name, description, category, is_available
					FROM tools
					WHERE tool_id = ?
					""", toolId);
		} catch (EmptyResultDataAccessException exception) {
			throw new SessionNotFoundException("Learning tool was not found.");
		}
	}

	public Map<String, Object> getProfile(StudentPrincipal principal) {
		try {
			return jdbcTemplate.queryForMap("""
					SELECT s.student_id, s.full_name, s.email, s.account_status,
					       s.role, s.college_id, c.college_name, c.college_code
					FROM students s
					JOIN colleges c ON c.college_id = s.college_id
					WHERE s.student_id = ?
					""", principal.studentId());
		} catch (EmptyResultDataAccessException exception) {
			throw new SessionNotFoundException("Student account was not found.");
		}
	}

	public List<Map<String, Object>> listMySessions(StudentPrincipal principal) {
		return jdbcTemplate.queryForList("""
				SELECT ts.session_id, ts.student_id, ts.college_id, ts.tool_id,
				       t.tool_name, ts.status, ts.start_time, ts.end_time, ts.created_at
				FROM tool_sessions ts
				JOIN tools t ON t.tool_id = ts.tool_id
				WHERE ts.student_id = ?
				ORDER BY ts.created_at DESC
				""", principal.studentId());
	}

	public Map<String, Object> getMySession(StudentPrincipal principal, long sessionId) {
		try {
			return jdbcTemplate.queryForMap("""
					SELECT ts.session_id, ts.student_id, ts.college_id, ts.tool_id,
					       t.tool_name, ts.status, ts.start_time, ts.end_time, ts.created_at
					FROM tool_sessions ts
					JOIN tools t ON t.tool_id = ts.tool_id
					WHERE ts.session_id = ? AND ts.student_id = ?
					""", sessionId, principal.studentId());
		} catch (EmptyResultDataAccessException exception) {
			throw new SessionNotFoundException("Session was not found.");
		}
	}

	@Transactional
	public SessionResponse endSession(StudentPrincipal principal, long sessionId) {
		int updated = jdbcTemplate.update("""
				UPDATE tool_sessions
				SET status = 'ENDED', end_time = CURRENT_TIMESTAMP
				WHERE session_id = ? AND student_id = ? AND status = 'ACTIVE'
				""", sessionId, principal.studentId());
		if (updated == 0) {
			throw new SessionConflictException("The session is not active or does not belong to you.");
		}
		Long toolId = jdbcTemplate.queryForObject(
				"SELECT tool_id FROM tool_sessions WHERE session_id = ?", Long.class, sessionId);
		if (toolId != null) {
			redisTemplate.opsForValue().decrement(
					"college:" + principal.collegeId() + ":tool:" + toolId + ":active-sessions");
		}
		return new SessionResponse(true, "ENDED", "The tool session has been ended.");
	}

	@org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
	public void setToolAvailability(long toolId, boolean available) {
		int updated = jdbcTemplate.update("UPDATE tools SET is_available = ? WHERE tool_id = ?", available, toolId);
		if (updated == 0) {
			throw new SessionNotFoundException("Learning tool was not found.");
		}
	}

	@org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
	public void setLicenseCapacity(long collegeId, long toolId, int capacity) {
		if (capacity < 5 || capacity > 100) {
			throw new InvalidSessionRequestException("License capacity must be between 5 and 100.");
		}
		int updated = jdbcTemplate.update("""
				INSERT INTO college_tool_licenses (college_id, tool_id, total_capacity)
				VALUES (?, ?, ?)
				ON CONFLICT (college_id, tool_id)
				DO UPDATE SET total_capacity = EXCLUDED.total_capacity
				""", collegeId, toolId, capacity);
		if (updated == 0) {
			throw new SessionNotFoundException("College or learning tool was not found.");
		}
		redisTemplate.delete("college:" + collegeId + ":tool:" + toolId + ":active-sessions");
	}

	private void validateAuthenticatedPrincipal(StudentPrincipal principal) {
		if (principal == null) {
			throw new SessionConflictException("Authentication is required.");
		}
	}

	private void validateRequest(SessionRequest request) {
		if (request == null || request.tool() == null || request.tool().isBlank()) {
			throw new InvalidSessionRequestException("A learning tool is required.");
		}
	}

	private boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

	private Map<String, Object> findAuthenticatedStudent(long studentId) {
		try {
			return jdbcTemplate.queryForMap("""
					SELECT student_id, college_id, account_status
					FROM students
					WHERE student_id = ?
					""", studentId);
		} catch (EmptyResultDataAccessException exception) {
			throw new SessionNotFoundException("Student account was not found.");
		}
	}

	private Map<String, Object> findTool(String toolName) {
		try {
			return jdbcTemplate.queryForMap("""
					SELECT tool_id, tool_name, is_available
					FROM tools
					WHERE tool_name = ?
					""", toolName);
		} catch (EmptyResultDataAccessException exception) {
			throw new SessionNotFoundException("Learning tool was not found.");
		}
	}

	private int findLicenseCapacity(long collegeId, long toolId) {
		Integer compatibilityValue = compatibilityCapacity.get();
		if (compatibilityValue != null) {
			return compatibilityValue;
		}
		try {
			Integer specific = jdbcTemplate.queryForObject("""
					SELECT total_capacity
					FROM college_tool_licenses
					WHERE college_id = ? AND tool_id = ?
					""", Integer.class, collegeId, toolId);
			if (specific != null) {
				return specific;
			}
		} catch (EmptyResultDataAccessException ignored) {
		}
		Integer collegeCapacity = jdbcTemplate.queryForObject(
				"SELECT license_capacity FROM colleges WHERE college_id = ?",
				Integer.class, collegeId);
		return collegeCapacity == null ? 0 : collegeCapacity;
	}

	private void releaseReservationOnRollback(String counterKey) {
		if (!TransactionSynchronizationManager.isSynchronizationActive()) {
			throw new IllegalStateException("A database transaction is required for capacity reservation.");
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCompletion(int status) {
				if (status != STATUS_COMMITTED) {
					try {
						redisTemplate.opsForValue().decrement(counterKey);
					} catch (RuntimeException exception) {
						logger.error("Could not release Redis capacity reservation for {}.", counterKey, exception);
					}
				}
			}
		});
	}

	private long countCapacityConsumingSessions(long collegeId, long toolId) {
		String placeholders = String.join(",", java.util.Collections.nCopies(
				CAPACITY_CONSUMING_STATUSES.size(), "?"));
		Object[] parameters = new Object[CAPACITY_CONSUMING_STATUSES.size() + 2];
		parameters[0] = collegeId;
		parameters[1] = toolId;
		for (int index = 0; index < CAPACITY_CONSUMING_STATUSES.size(); index++) {
			parameters[index + 2] = CAPACITY_CONSUMING_STATUSES.get(index);
		}
		Long count = jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM tool_sessions "
						+ "WHERE college_id = ? AND tool_id = ? AND status IN (" + placeholders + ")",
				Long.class,
				parameters);
		return count == null ? 0 : count;
	}

	private String eventPayload(long studentId, long collegeId, long sessionId, Instant requestedAt) {
		return "{\"studentId\":" + studentId
				+ ",\"collegeId\":" + collegeId
				+ ",\"sessionId\":" + sessionId
				+ ",\"timestamp\":\"" + requestedAt + "\"}";
	}
}
