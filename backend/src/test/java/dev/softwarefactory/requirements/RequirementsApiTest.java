package dev.softwarefactory.requirements;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest @AutoConfigureMockMvc class RequirementsApiTest {
 @Autowired MockMvc mvc;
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
}
