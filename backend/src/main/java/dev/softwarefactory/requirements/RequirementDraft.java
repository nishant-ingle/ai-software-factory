package dev.softwarefactory.requirements;
import java.util.List;
public record RequirementDraft(String appName, String purpose, List<String> users,
 List<Entity> entities, List<String> features, List<String> screens, String authentication,
 List<String> constraints, List<String> assumptions, List<String> openQuestions) {
 public RequirementDraft {
  users=users==null?List.of():List.copyOf(users); entities=entities==null?List.of():List.copyOf(entities);
  features=features==null?List.of():List.copyOf(features); screens=screens==null?List.of():List.copyOf(screens);
  constraints=constraints==null?List.of():List.copyOf(constraints); assumptions=assumptions==null?List.of():List.copyOf(assumptions);
  openQuestions=openQuestions==null?List.of():List.copyOf(openQuestions);
 }
 public record Entity(String name,List<Field> fields) { }
 public record Field(String name,String type,boolean optional) {
  public Field(String name,String type) { this(name,type,false); }
 }
 public static RequirementDraft empty() { return new RequirementDraft("","",List.of(),List.of(),List.of(),List.of(),"",List.of(),List.of(),List.of()); }
}
