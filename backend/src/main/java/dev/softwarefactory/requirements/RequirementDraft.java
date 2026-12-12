package dev.softwarefactory.requirements;
import java.util.List;
public record RequirementDraft(String appName, String purpose, List<String> users,
 List<Entity> entities, List<String> features, List<String> screens, String authentication,
 List<String> constraints, List<String> assumptions, List<String> openQuestions) {
 public record Entity(String name,List<Field> fields) { }
 public record Field(String name,String type) { }
 public static RequirementDraft empty() { return new RequirementDraft("","",List.of(),List.of(),List.of(),List.of(),"",List.of(),List.of(),List.of()); }
}
