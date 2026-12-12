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
import org.springframework.http.HttpStatus;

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
 @PostMapping("/{id}/messages") public Map<String,Object> chat(@PathVariable UUID id,@Valid @RequestBody ChatRequest r)throws Exception{
  Map<String,Object> session=get(id); if(!"DRAFT".equals(session.get("session") instanceof Map<?,?> m?m.get("status"):null)) throw new IllegalStateException("This session is not editable");
  message(id,"user",r.content());
  RequirementDraft draft=RequirementDraft.empty();
  String assistant="Thanks, that helps. What are the main things users need to do in the app?";
  // Model-backed requirement gathering is configured in the next setup slice; retain a useful clarification turn by default.
  db.update("UPDATE requirement_session SET version=version+1,updated_at=? WHERE id=?",java.sql.Timestamp.from(Instant.now()),id.toString());
  message(id,"assistant",assistant); return get(id);
 }
 @PutMapping("/{id}/draft") public Map<String,Object> updateDraft(@PathVariable UUID id,@RequestBody DraftUpdate update)throws Exception{
  Map<String,Object> current=get(id); Map<?,?> raw=(Map<?,?>)current.get("session");
  if(!"DRAFT".equals(raw.get("status")))throw new IllegalStateException("Confirmed requirements cannot be edited; create a new draft.");
  int version=((Number)raw.get("version")).intValue();if(update.version()!=version)throw new org.springframework.web.server.ResponseStatusException(HttpStatus.CONFLICT,"Draft changed; reload before editing.");
  RequirementDraft d=update.draft(); if(d.purpose()==null||d.purpose().isBlank())throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,"App purpose is required.");
  db.update("UPDATE requirement_session SET draft_json=?,version=version+1,updated_at=? WHERE id=? AND version=?",json.writeValueAsString(d),java.sql.Timestamp.from(Instant.now()),id.toString(),version);
  return get(id);
 }
 private void message(UUID id,String role,String content){db.update("INSERT INTO conversation_message(session_id,role,content,created_at) VALUES(?,?,?,?)",id.toString(),role,content,java.sql.Timestamp.from(Instant.now()));}
 public record StartRequest(@NotBlank @Size(max=8000) String prompt){}
 public record ChatRequest(@NotBlank @Size(max=8000) String content){}
 public record DraftUpdate(int version,RequirementDraft draft){}
}
