package dev.softwarefactory.runs;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class RunsControllerTest {
    @Test
    void runDetailsExposeArtifactAvailabilityForTheRequestedRun() {
        RunService runs=mock(RunService.class);RunArtifactService artifacts=mock(RunArtifactService.class);UUID id=UUID.randomUUID();
        when(runs.get(id)).thenReturn(Map.of("run",Map.of("id",id.toString(),"status","FAILED")));
        when(artifacts.describe(id,"FAILED")).thenReturn(Map.of("available",true,"fileCount",3,"downloadUrl","/api/runs/"+id+"/project.zip","status","FAILED"));
        Map<String,Object> result=new RunsController(runs,artifacts).get(id);
        assertEquals(true,((Map<?,?>)result.get("artifact")).get("available"));
        assertEquals(3,((Map<?,?>)result.get("artifact")).get("fileCount"));
    }

    @Test
    void archiveEndpointReturnsRunSpecificZipDownloadHeaders() {
        RunService runs=mock(RunService.class);RunArtifactService artifacts=mock(RunArtifactService.class);UUID id=UUID.randomUUID();byte[] archive={80,75,3,4};
        when(artifacts.download(id)).thenReturn(archive);
        var response=new RunsController(runs,artifacts).download(id);
        assertEquals(HttpStatus.OK,response.getStatusCode());
        assertArrayEquals(archive,response.getBody());
        assertEquals("application/zip",response.getHeaders().getContentType().toString());
        assertTrue(response.getHeaders().getFirst("Content-Disposition").contains("software-factory-"+id+".zip"));
    }
}
