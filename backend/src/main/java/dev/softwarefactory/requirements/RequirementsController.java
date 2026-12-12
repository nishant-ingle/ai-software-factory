package dev.softwarefactory.requirements;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.*;

@RestController @RequestMapping("/api/requirements")
public class RequirementsController {
 private final JdbcTemplate db; private final ObjectMapper json;
 public RequirementsController(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;}
 @PostMapping @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> start(@Valid @RequestBody StartRequest r)throws Exception{
  UUID id=UUID.randomUUID();Instant now=Instant.now();String reply="I’ll help shape this into a buildable app. Who will use it, and what is the main thing they need to accomplish?";
  db.update("INSERT INTO requirement_session VALUES(?,?,?,?,?,?)",id.toString(),"DRAFT",json.writeValueAsString(RequirementDraft.empty()),1,java.sql.Timestamp.from(now),java.sql.Timestamp.from(now));
  message(id,"user",r.prompt());message(id,"assistant",reply);return get(id);
 }
 @GetMapping("/{id}") public Map<String,Object> get(@PathVariable UUID id){
  Map<String,Object> s=db.queryForMap("SELECT * FROM requirement_session WHERE id=?",id.toString());
  List<Map<String,Object>> messages=db.queryForList("SELECT id,role,content,created_at FROM conversation_message WHERE session_id=? ORDER BY id",id.toString());
  try{s.put("draft",json.readValue((String)s.remove("draft_json"),RequirementDraft.class));}catch(Exception e){throw new IllegalStateException(e);}
  return Map.of("session",s,"messages",messages);
 }
 private void message(UUID id,String role,String content){db.update("INSERT INTO conversation_message(session_id,role,content,created_at) VALUES(?,?,?,?)",id.toString(),role,content,java.sql.Timestamp.from(Instant.now()));}
 public record StartRequest(@NotBlank @Size(max=8000) String prompt){}
}
