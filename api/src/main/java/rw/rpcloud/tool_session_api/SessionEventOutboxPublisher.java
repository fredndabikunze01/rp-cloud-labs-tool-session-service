package rw.rpcloud.tool_session_api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Component
@Profile("!test")
public class SessionEventOutboxPublisher {

	private static final Logger logger = LoggerFactory.getLogger(SessionEventOutboxPublisher.class);

	private final JdbcTemplate jdbcTemplate;
	private final KafkaTemplate<String, String> kafkaTemplate;
	private final String topic;

	public SessionEventOutboxPublisher(
			JdbcTemplate jdbcTemplate,
			KafkaTemplate<String, String> kafkaTemplate,
			@Value("${app.kafka.session-requested-topic:session-requested}") String topic) {
		this.jdbcTemplate = jdbcTemplate;
		this.kafkaTemplate = kafkaTemplate;
		this.topic = topic;
	}

	@Scheduled(fixedDelayString = "${app.kafka.outbox-poll-delay:1000}")
	@Transactional
	public void publishPendingEvents() {
		List<Map<String, Object>> pendingEvents = jdbcTemplate.queryForList("""
				SELECT event_id, event_key, payload::text AS payload
				FROM session_event_outbox
				WHERE published_at IS NULL
				ORDER BY event_id
				LIMIT 50
				FOR UPDATE SKIP LOCKED
				""");

		for (Map<String, Object> event : pendingEvents) {
			long eventId = ((Number) event.get("event_id")).longValue();
			String key = event.get("event_key").toString();
			String payload = event.get("payload").toString();
			try {
				kafkaTemplate.send(topic, key, payload).get(10, TimeUnit.SECONDS);
				jdbcTemplate.update(
						"UPDATE session_event_outbox SET published_at = CURRENT_TIMESTAMP WHERE event_id = ?",
						eventId);
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException("Interrupted while publishing a session event.", exception);
			} catch (Exception exception) {
				logger.error("Failed to publish session outbox event {}. It will be retried.", eventId, exception);
				throw new IllegalStateException("Could not publish session event " + eventId + ".", exception);
			}
		}
	}
}
