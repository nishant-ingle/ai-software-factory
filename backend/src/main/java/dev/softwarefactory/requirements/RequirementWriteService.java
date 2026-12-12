package dev.softwarefactory.requirements;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RequirementWriteService {
    private final JdbcTemplate database;
    private final ObjectMapper json;

    public RequirementWriteService(JdbcTemplate database, ObjectMapper json) {
        this.database = database;
        this.json = json;
    }

    @Transactional
    public UUID createSession(RequirementDraft draft, String initialPrompt, String assistantReply) throws Exception {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        database.update("INSERT INTO requirement_session VALUES(?,?,?,?,?,?)", id.toString(), "DRAFT",
                json.writeValueAsString(draft), 1, java.sql.Timestamp.from(now), java.sql.Timestamp.from(now));
        addMessage(id, "user", initialPrompt);
        addMessage(id, "assistant", assistantReply);
        return id;
    }

    @Transactional
    public void appendTurn(UUID id, int expectedVersion, String userMessage, RequirementGatherer.Turn turn) throws Exception {
        int changed = database.update("UPDATE requirement_session SET draft_json=?,version=version+1,updated_at=? WHERE id=? AND version=? AND status='DRAFT'",
                json.writeValueAsString(turn.draft()), java.sql.Timestamp.from(Instant.now()), id.toString(), expectedVersion);
        if (changed != 1)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Draft changed during the conversation. Reload and retry.");
        addMessage(id, "user", userMessage);
        addMessage(id, "assistant", turn.reply());
    }

    private void addMessage(UUID id, String role, String content) {
        database.update("INSERT INTO conversation_message(session_id,role,content,created_at) VALUES(?,?,?,?)",
                id.toString(), role, content, java.sql.Timestamp.from(Instant.now()));
    }
}
