package rw.rpcloud.tool_session_api;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class StudentDetailsService implements UserDetailsService {

	private final JdbcTemplate jdbcTemplate;

	public StudentDetailsService(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	@Override
	public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
		try {
			return jdbcTemplate.queryForObject("""
					SELECT student_id, college_id, email, password_hash, account_status, role
					FROM students
					WHERE email = ?
					""",
					(row, rowNumber) -> new StudentPrincipal(
							row.getLong("student_id"),
							row.getLong("college_id"),
							row.getString("email"),
							row.getString("password_hash"),
							row.getString("account_status"),
							row.getString("role")),
					username.trim());
		} catch (EmptyResultDataAccessException exception) {
			throw new UsernameNotFoundException("Authenticated student was not found.");
		}
	}
}
