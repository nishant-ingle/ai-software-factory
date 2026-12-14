package dev.softwarefactory.requirements;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.context.ApplicationEventPublisher;
import dev.softwarefactory.runs.ConfirmedRequirementsEvent;

@RestController @RequestMapping("/api/requirements")
public class RequirementsController {
 private final JdbcTemplate db; private final ObjectMapper json; private final RequirementGatherer gatherer; private final RequirementWriteService writes; private final ApplicationEventPublisher events;
 public RequirementsController(JdbcTemplate db,ObjectMapper json,RequirementGatherer gatherer,RequirementWriteService writes,ApplicationEventPublisher events){this.db=db;this.json=json;this.gatherer=gatherer;this.writes=writes;this.events=events;}
 @PostMapping @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> start(@Valid @RequestBody StartRequest r)throws Exception{
  RequirementGatherer.Turn turn=gatherer.respond(r.prompt(),RequirementDraft.empty(),List.of(),null);
  UUID id=writes.createSession(turn.draft(),r.prompt(),turn.reply());return get(id);
 }
 @GetMapping("/{id}") public Map<String,Object> get(@PathVariable UUID id){
  List<Map<String,Object>> sessions=db.queryForList("SELECT id AS \"id\",status AS \"status\",draft_json AS \"draft_json\",version AS \"version\",created_at AS \"created_at\",updated_at AS \"updated_at\" FROM requirement_session WHERE id=?",id.toString());
  if(sessions.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Requirements session not found.");
  Map<String,Object> s=sessions.get(0);
  List<Map<String,Object>> messages=db.queryForList("SELECT id AS \"id\",role AS \"role\",content AS \"content\",created_at AS \"created_at\" FROM conversation_message WHERE session_id=? ORDER BY id",id.toString());
  try{s.put("draft",json.readValue((String)s.remove("draft_json"),RequirementDraft.class));}catch(Exception e){throw new IllegalStateException(e);}
  return Map.of("session",s,"messages",messages);
 }
 @PostMapping("/{id}/messages") public Map<String,Object> chat(@PathVariable UUID id,@Valid @RequestBody ChatRequest r)throws Exception{
  Map<String,Object> session=get(id);Map<?,?> row=(Map<?,?>)session.get("session");
  if(!"DRAFT".equals(row.get("status")))throw new ResponseStatusException(HttpStatus.CONFLICT,"This session is confirmed and cannot be changed.");
  RequirementDraft draft=(RequirementDraft)row.get("draft");List<Map<String,Object>> history=db.queryForList("SELECT role,content FROM conversation_message WHERE session_id=? ORDER BY id",id.toString());
  RequirementGatherer.Turn turn=gatherer.respond(null,draft,history,r.content());
  int version=((Number)row.get("version")).intValue();
  writes.appendTurn(id,version,r.content(),turn);return get(id);
 }
 @PutMapping("/{id}/draft") public Map<String,Object> updateDraft(@PathVariable UUID id,@RequestBody DraftUpdate update)throws Exception{
  Map<String,Object> current=get(id); Map<?,?> raw=(Map<?,?>)current.get("session");
  if(!"DRAFT".equals(raw.get("status")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Confirmed requirements cannot be edited; create a new draft.");
  int version=((Number)raw.get("version")).intValue();if(update.version()!=version)throw new org.springframework.web.server.ResponseStatusException(HttpStatus.CONFLICT,"Draft changed; reload before editing.");
  if(update.draft()==null||!update.draft().isObject())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Draft must be a JSON object.");
  ObjectNode merged=json.valueToTree((RequirementDraft)raw.get("draft"));ObjectNode editable=((ObjectNode)update.draft()).deepCopy();editable.remove("entities");merged.setAll(editable);
  RequirementDraft d;try{d=json.treeToValue(merged,RequirementDraft.class);}catch(Exception e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Draft fields are invalid.");}
  if(d.purpose()==null||d.purpose().isBlank())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"App purpose is required.");
  int changed=db.update("UPDATE requirement_session SET draft_json=?,version=version+1,updated_at=? WHERE id=? AND version=? AND status='DRAFT'",json.writeValueAsString(d),java.sql.Timestamp.from(Instant.now()),id.toString(),version);
  if(changed!=1)throw new ResponseStatusException(HttpStatus.CONFLICT,"Draft changed; reload before editing.");
  return get(id);
 }
 @PostMapping("/{id}/confirm") @Transactional public Map<String,Object> confirm(@PathVariable UUID id,@RequestBody ConfirmRequest request)throws Exception{
  Map<String,Object> current=get(id);Map<?,?> raw=(Map<?,?>)current.get("session");int version=((Number)raw.get("version")).intValue();
  if(request.version()!=version)throw new ResponseStatusException(HttpStatus.CONFLICT,"Draft changed; review the latest version.");
  if(!"DRAFT".equals(raw.get("status")))return snapshot(id,version);
  RequirementDraft d=(RequirementDraft)raw.get("draft");if(d.purpose()==null||d.purpose().isBlank())throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,"Add the app purpose before confirming.");
  if(d.openQuestions()!=null&&!d.openQuestions().isEmpty())throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,"Resolve open questions before confirming.");
  int changed=db.update("UPDATE requirement_session SET status='CONFIRMED',updated_at=? WHERE id=? AND version=? AND status='DRAFT'",java.sql.Timestamp.from(Instant.now()),id.toString(),version);
  if(changed!=1)throw new ResponseStatusException(HttpStatus.CONFLICT,"Draft changed; review the latest version.");
  db.update("INSERT INTO requirement_snapshot(session_id,version,draft_json,confirmed_at) VALUES(?,?,?,?)",id.toString(),version,json.writeValueAsString(d),java.sql.Timestamp.from(Instant.now()));
  db.update("INSERT INTO confirmed_submission(id,session_id,version,created_at) VALUES(?,?,?,?)",UUID.randomUUID().toString(),id.toString(),version,java.sql.Timestamp.from(Instant.now()));
  events.publishEvent(new ConfirmedRequirementsEvent(id,version));
  return snapshot(id,version);
 }
 @PostMapping("/{id}/revisions") @ResponseStatus(HttpStatus.CREATED) @Transactional public Map<String,Object> revise(@PathVariable UUID id){
  Map<String,Object> confirmed=get(id);Map<?,?> prior=(Map<?,?>)confirmed.get("session");
  if(!"CONFIRMED".equals(prior.get("status")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Only confirmed requirements can be revised.");
  RequirementDraft draft=(RequirementDraft)prior.get("draft");UUID next=UUID.randomUUID();Instant now=Instant.now();
  try{db.update("INSERT INTO requirement_session VALUES(?,?,?,?,?,?)",next.toString(),"DRAFT",json.writeValueAsString(draft),1,java.sql.Timestamp.from(now),java.sql.Timestamp.from(now));}
  catch(Exception e){throw new IllegalStateException("Could not create a revision.",e);}
  message(next,"assistant","This is a new draft based on your confirmed requirements. Tell me what you would like to change, or edit the summary directly.");
  return get(next);
 }
 private Map<String,Object> snapshot(UUID id,int version){Map<String,Object> result=db.queryForMap("SELECT id AS \"id\",session_id AS \"session_id\",version AS \"version\",draft_json AS \"draft_json\",confirmed_at AS \"confirmed_at\" FROM requirement_snapshot WHERE session_id=? AND version=?",id.toString(),version);Map<String,Object> submission=db.queryForMap("SELECT id AS \"id\",session_id AS \"session_id\",version AS \"version\",created_at AS \"created_at\" FROM confirmed_submission WHERE session_id=? AND version=?",id.toString(),version);return Map.of("snapshot",result,"submission",submission);}
 private void message(UUID id,String role,String content){db.update("INSERT INTO conversation_message(session_id,role,content,created_at) VALUES(?,?,?,?)",id.toString(),role,content,java.sql.Timestamp.from(Instant.now()));}
 public record StartRequest(@NotBlank @Size(max=8000) String prompt){}
 public record ChatRequest(@NotBlank @Size(max=8000) String content){}
 public record DraftUpdate(int version,JsonNode draft){}
 public record ConfirmRequest(int version){}
}
