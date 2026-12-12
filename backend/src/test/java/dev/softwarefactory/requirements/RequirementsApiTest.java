package dev.softwarefactory.requirements;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.web.client.RestClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest @AutoConfigureMockMvc class RequirementsApiTest {
 @Autowired MockMvc mvc;
 @TestConfiguration static class StubConfig {
  @Bean @Primary RequirementGatherer gatherer(){return new RequirementGatherer(RestClient.builder(),new ObjectMapper(),"ollama","test","http://localhost","","http://localhost"){
   @Override public Turn respond(String initial,RequirementDraft prior,java.util.List<java.util.Map<String,Object>> history,String message){
    var questions="A sensitive app".equals(initial)?java.util.List.of("Who can see it?"):java.util.List.<String>of();
    return new Turn("Who will use this app?",new RequirementDraft("Books","Track books",java.util.List.of(),java.util.List.of(),java.util.List.of("Add book"),java.util.List.of(),"None",java.util.List.of(),java.util.List.of(),questions));
   }
  };}
 }
 @Test void createsAndResumesDraftSession() throws Exception {
  String response=mvc.perform(post("/api/requirements").contentType("application/json").content("{\"prompt\":\"A book tracker\"}"))
   .andExpect(status().isCreated()).andExpect(jsonPath("$.session.status").value("DRAFT"))
   .andExpect(jsonPath("$.messages.length()").value(2)).andReturn().getResponse().getContentAsString();
  String id=response.replaceAll(".*\\\"id\\\":\\\"([^\\\"]+)\\\".*","$1");
  mvc.perform(get("/api/requirements/"+id)).andExpect(status().isOk()).andExpect(jsonPath("$.messages[0].content").value("A book tracker"));
 }
 @Test void rejectsBlankInitialPrompt() throws Exception {
  mvc.perform(post("/api/requirements").contentType("application/json").content("{\"prompt\":\" \"}"))
   .andExpect(status().isBadRequest());
 }
 @Test void confirmsExactDraftAndIsIdempotent() throws Exception {
  String response=mvc.perform(post("/api/requirements").contentType("application/json").content("{\"prompt\":\"Book tracker\"}"))
   .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
  String id=response.replaceAll(".*\\\"id\\\":\\\"([^\\\"]+)\\\".*","$1");
  mvc.perform(post("/api/requirements/"+id+"/confirm").contentType("application/json").content("{\"version\":1}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.snapshot.version").value(1)).andExpect(jsonPath("$.submission.session_id").value(id));
  mvc.perform(post("/api/requirements/"+id+"/confirm").contentType("application/json").content("{\"version\":1}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.submission.session_id").value(id));
  mvc.perform(post("/api/requirements/"+id+"/messages").contentType("application/json").content("{\"content\":\"change\"}"))
   .andExpect(status().isConflict());
 }
 @Test void draftEditsPreserveUnsubmittedFieldsAndRejectStaleVersions() throws Exception {
  String response=mvc.perform(post("/api/requirements").contentType("application/json").content("{\"prompt\":\"Book tracker\"}"))
   .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
  String id=response.replaceAll(".*\\\"id\\\":\\\"([^\\\"]+)\\\".*","$1");
  mvc.perform(put("/api/requirements/"+id+"/draft").contentType("application/json").content("{\"version\":1,\"draft\":{\"appName\":\"Reading log\"}}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.session.draft.appName").value("Reading log"))
   .andExpect(jsonPath("$.session.draft.purpose").value("Track books"));
  mvc.perform(put("/api/requirements/"+id+"/draft").contentType("application/json").content("{\"version\":1,\"draft\":{\"appName\":\"Stale edit\"}}"))
   .andExpect(status().isConflict());
 }
 @Test void chatPersistsBothSidesAndAdvancesDraftVersion() throws Exception {
  String response=mvc.perform(post("/api/requirements").contentType("application/json").content("{\"prompt\":\"Book tracker\"}"))
   .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
  String id=response.replaceAll(".*\\\"id\\\":\\\"([^\\\"]+)\\\".*","$1");
  mvc.perform(post("/api/requirements/"+id+"/messages").contentType("application/json").content("{\"content\":\"Add search\"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.session.version").value(2))
   .andExpect(jsonPath("$.messages.length()").value(4)).andExpect(jsonPath("$.messages[2].content").value("Add search"));
 }
 @Test void unresolvedQuestionsBlockConfirmationAndRevisionStartsANewDraft() throws Exception {
  String response=mvc.perform(post("/api/requirements").contentType("application/json").content("{\"prompt\":\"A sensitive app\"}"))
   .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
  String id=response.replaceAll(".*\\\"id\\\":\\\"([^\\\"]+)\\\".*","$1");
  mvc.perform(post("/api/requirements/"+id+"/confirm").contentType("application/json").content("{\"version\":1}"))
   .andExpect(status().isBadRequest());
  String ok=mvc.perform(post("/api/requirements").contentType("application/json").content("{\"prompt\":\"Book tracker\"}"))
   .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
  String confirmedId=ok.replaceAll(".*\\\"id\\\":\\\"([^\\\"]+)\\\".*","$1");
  mvc.perform(post("/api/requirements/"+confirmedId+"/confirm").contentType("application/json").content("{\"version\":1}"))
   .andExpect(status().isOk());
  mvc.perform(post("/api/requirements/"+confirmedId+"/confirm").contentType("application/json").content("{\"version\":0}"))
   .andExpect(status().isConflict());
  mvc.perform(post("/api/requirements/"+confirmedId+"/revisions"))
   .andExpect(status().isCreated()).andExpect(jsonPath("$.session.status").value("DRAFT"))
   .andExpect(jsonPath("$.session.version").value(1)).andExpect(jsonPath("$.session.draft.purpose").value("Track books"));
 }
}
