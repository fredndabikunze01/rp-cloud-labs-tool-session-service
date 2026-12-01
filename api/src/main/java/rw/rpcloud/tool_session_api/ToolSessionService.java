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

	public ToolSessionService(
			JdbcTemplate jdbcTemplate,
			StringRedisTemplate redisTemplate) {
		this.jdbcTemplate = jdbcTemplate;
		this.redisTemplate = redisTemplate;
	}

	@Transactional
	public SessionResponse requestSession(SessionRequest request) {
		validateRequest(request);
		long studentId = parseStudentId(request.studentId());
		Map<String, Object> student = findStudent(studentId);

		if (!"VALIDATED".equals(student.get("account_status"))) {
			throw new SessionConflictException("The student account is not validated.");
		}
		if (!student.get("college_name").toString().equals(request.college().trim())) {
			throw new InvalidSessionRequestException(
					"The requested college does not match the student's registered college.");
		}

		long toolId = findToolId(request.tool().trim());
		long collegeId = ((Number) student.get("college_id")).longValue();
		int licenseCapacity = ((Number) student.get("license_capacity")).intValue();
		String counterKey = "college:" + collegeId + ":active-sessions";
		// Query PostgreSQL only when the Redis counter is cold; cache hits avoid repeated count scans.
		long currentCount = Boolean.TRUE.equals(redisTemplate.hasKey(counterKey))
				? 0
				: countCapacityConsumingSessions(collegeId);
		Long reservedCount = redisTemplate.execute(
				RESERVE_CAPACITY,
				List.of(counterKey),
				Long.toString(currentCount),
				Integer.toString(licenseCapacity));
		if (reservedCount == null) {
			throw new IllegalStateException("Redis did not return a capacity reservation result.");
		}
		if (reservedCount == 0) {
			throw new SessionConflictException("The college has no remaining license capacity.");
		}
		releaseReservationOnRollback(counterKey);

		Long sessionId = jdbcTemplate.queryForObject("""
				INSERT INTO tool_sessions (student_id, tool_id, status)
				VALUES (?, ?, 'REQUESTED')
				RETURNING session_id
				""", Long.class, studentId, toolId);
		if (sessionId == null) {
			throw new IllegalStateException("The database did not return the new session ID.");
		}

		Instant requestedAt = Instant.now();
		String payload = eventPayload(studentId, collegeId, sessionId, requestedAt);
		jdbcTemplate.update("""
				INSERT INTO session_event_outbox (session_id, event_key, payload)
				VALUES (?, ?, ?::jsonb)
				""", sessionId, Long.toString(sessionId), payload);

		return new SessionResponse(true, "REQUESTED", "Your session request has been received.");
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

	private void validateRequest(SessionRequest request) {
		if (request == null
				|| isBlank(request.studentId())
				|| isBlank(request.college())
				|| isBlank(request.tool())) {
			throw new InvalidSessionRequestException("Student ID, college, and tool are required.");
		}
	}

	private boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

	private long parseStudentId(String value) {
		try {
			long studentId = Long.parseLong(value.trim());
			if (studentId <= 0) {
				throw new NumberFormatException("Student ID must be positive.");
			}
			return studentId;
		} catch (NumberFormatException exception) {
			throw new InvalidSessionRequestException("Student ID must be a positive number.");
		}
	}

	private Map<String, Object> findStudent(long studentId) {
		try {
			return jdbcTemplate.queryForMap("""
					SELECT s.student_id, s.college_id, s.account_status,
					       c.college_name, c.license_capacity
					FROM students s
					JOIN colleges c ON c.college_id = s.college_id
					WHERE s.student_id = ?
					""", studentId);
		} catch (EmptyResultDataAccessException exception) {
			throw new SessionNotFoundException("Student account was not found.");
		}
	}

	private long findToolId(String toolName) {
		try {
			Long toolId = jdbcTemplate.queryForObject(
					"SELECT tool_id FROM tools WHERE tool_name = ?", Long.class, toolName);
			if (toolId == null) {
				throw new SessionNotFoundException("Learning tool was not found.");
			}
			return toolId;
		} catch (EmptyResultDataAccessException exception) {
			throw new SessionNotFoundException("Learning tool was not found.");
		}
	}

	private long countCapacityConsumingSessions(long collegeId) {
		String placeholders = String.join(",", java.util.Collections.nCopies(
				CAPACITY_CONSUMING_STATUSES.size(), "?"));
		Long count = jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM tool_sessions ts "
						+ "JOIN students s ON s.student_id = ts.student_id "
						+ "WHERE s.college_id = ? AND ts.status IN (" + placeholders + ")",
				Long.class,
				prependCollegeId(collegeId));
		return count == null ? 0 : count;
	}

	private Object[] prependCollegeId(long collegeId) {
		Object[] parameters = new Object[CAPACITY_CONSUMING_STATUSES.size() + 1];
		parameters[0] = collegeId;
		for (int index = 0; index < CAPACITY_CONSUMING_STATUSES.size(); index++) {
			parameters[index + 1] = CAPACITY_CONSUMING_STATUSES.get(index);
		}
		return parameters;
	}

	private String eventPayload(long studentId, long collegeId, long sessionId, Instant requestedAt) {
		return "{\"studentId\":" + studentId
				+ ",\"collegeId\":" + collegeId
				+ ",\"sessionId\":" + sessionId
				+ ",\"timestamp\":\"" + requestedAt + "\"}";
	}

	public record SessionRequestedEvent(long studentId, long collegeId, long sessionId, Instant timestamp) {
	}
}
