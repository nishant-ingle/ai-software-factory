package dev.softwarefactory.backend;

import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import dev.softwarefactory.planning.ImplementationPlan.PlannedField;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Supplies deterministic local catalog records for catalog shapes the factory explicitly supports. */
@Component
public class BackendCatalogSeedData {
    private static final List<String> CAT_BREEDS = List.of(
            "Abyssinian", "American Bobtail", "American Curl", "American Shorthair", "American Wirehair",
            "Balinese", "Bengal", "Birman", "Bombay", "British Shorthair", "Burmese", "Burmilla",
            "Chartreux", "Cornish Rex", "Cymric", "Devon Rex", "Egyptian Mau", "Exotic Shorthair",
            "Havana Brown", "Himalayan", "Japanese Bobtail", "Korat", "LaPerm", "Maine Coon", "Manx",
            "Munchkin", "Nebelung", "Norwegian Forest", "Ocicat", "Oriental Shorthair", "Persian",
            "Peterbald", "Pixiebob", "Ragamuffin", "Ragdoll", "Russian Blue", "Savannah", "Scottish Fold",
            "Selkirk Rex", "Siamese", "Siberian", "Singapura", "Snowshoe", "Somali", "Sphynx", "Tonkinese",
            "Turkish Angora", "Turkish Van", "Toyger", "Scottish Straight");
    private static final Map<String, CatDetails> HIGHLIGHTS = Map.of(
            "Maine Coon", new CatDetails(
                    "Affectionate, gentle, playful and sociable with the family.",
                    "Friendly family companion with a calm, gentle nature.",
                    "Fluffy long coat, tufted ears and a big friendly presence."),
            "Norwegian Forest", new CatDetails(
                    "Gentle and affectionate; enjoys calm time near family.",
                    "Friendly, patient family companion with a soft temperament.",
                    "Fluffy double coat built for cold forests and cozy homes."),
            "Siberian", new CatDetails(
                    "Affectionate, gentle, playful and people oriented.",
                    "Friendly family companion that enjoys being close to people.",
                    "Fluffy triple-layer coat and an adventurous, gentle spirit."));

    /** Returns supported preloaded records for the given entity, or an empty list for other app types. */
    public List<Map<String, String>> forEntity(ImplementationPlan plan, PlannedEntity entity) {
        if (plan == null || entity == null || !isCatBreedPlan(plan, entity)) return List.of();
        if (entity.fields() == null || entity.fields().isEmpty()
                || entity.fields().stream().noneMatch(field -> isNameField(field.name()))) {
            throw new IllegalArgumentException("A preloaded cat catalog must define a breed name field.");
        }
        List<Map<String, String>> rows = new ArrayList<>();
        for (int index = 0; index < CAT_BREEDS.size(); index++) {
            String breed = CAT_BREEDS.get(index);
            CatDetails highlight = HIGHLIGHTS.get(breed);
            Map<String, String> row = new LinkedHashMap<>();
            for (PlannedField field : entity.fields()) {
                row.put(field.name(), value(field.name(), breed, index, highlight));
            }
            rows.add(Map.copyOf(row));
        }
        return List.copyOf(rows);
    }

    private boolean isCatBreedPlan(ImplementationPlan plan, PlannedEntity entity) {
        String scope = entity.name() + " " + entity.description() + " " + plan.appName() + " " + plan.purpose() + " "
                + safe(plan.acceptanceCriteria()).stream().map(ImplementationPlan.AcceptanceCriterion::description)
                        .collect(java.util.stream.Collectors.joining(" ")) + " "
                + safe(plan.assumptions()).stream().map(ImplementationPlan.PlanAssumption::statement)
                        .collect(java.util.stream.Collectors.joining(" "));
        boolean breedEntity = Pattern.compile("(?i)\\bcat\\s*breed\\b|\\bbreed\\s*of\\s*cat\\b")
                .matcher(entity.name() + " " + entity.description()).find();
        if (Pattern.compile("(?i)\\bnot\\s+(?:required|preloaded|loaded|available)\\b|\\bno\\s+(?:local\\s+)?catalog\\b|\\bwithout\\s+(?:a\\s+)?(?:local\\s+)?catalog\\b")
                .matcher(scope).find()) return false;
        boolean requestedLocalCatalog = Pattern.compile("(?i)\\b(?:local|preloaded|loaded)\\b.*\\b(?:catalog|database|data set|records)\\b"
                + "|\\b(?:catalog|database|data set|records)\\b.*\\b(?:local|preloaded|loaded)\\b")
                .matcher(scope).find();
        return breedEntity && requestedLocalCatalog;
    }

    private String value(String field, String breed, int index, CatDetails highlight) {
        String normalized = field.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (normalized.equals("name") || normalized.equals("breed") || normalized.endsWith("breedname")) return breed;
        if (normalized.contains("photo") || normalized.contains("image")) return catIllustration(index);
        if (normalized.contains("behavior") || normalized.contains("temperament")) {
            return highlight == null ? "Curious, alert and observant in a familiar home." : highlight.behavior();
        }
        if (normalized.contains("habitat") || normalized.contains("environment")) {
            return index % 2 == 0 ? "Comfortable indoors with places to climb and rest."
                    : "Enjoys a calm home with room to explore.";
        }
        if (normalized.contains("diet") || normalized.contains("food")) return "Balanced complete cat food with fresh water.";
        if (normalized.contains("nature") || normalized.contains("personality")) {
            return highlight == null ? "Independent, clever and quietly affectionate." : highlight.nature();
        }
        if (normalized.contains("size")) return index % 3 == 0 ? "Medium" : index % 3 == 1 ? "Small to medium" : "Medium to large";
        if (normalized.contains("special") || normalized.contains("feature")) {
            return highlight == null ? "Distinctive coat and a curious personality." : highlight.speciality();
        }
        return "A distinctive trait of the " + breed + " cat breed.";
    }

    private String catIllustration(int index) {
        String[] colors = {"#c79b6b", "#a7b27c", "#9c819f", "#d28c72", "#718f9c"};
        String svg = "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 32 32'><path fill='" + colors[index % colors.length]
                + "' d='M4 13 3 2l10 7h6l10-7-1 11a11 11 0 1 1-24 0'/></svg>";
        return "data:image/svg+xml," + URLEncoder.encode(svg, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private boolean isNameField(String field) {
        String name = field.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return name.equals("name") || name.equals("breed") || name.endsWith("breedname");
    }

    private <T> List<T> safe(List<T> values) { return values == null ? List.of() : values; }

    private record CatDetails(String behavior, String nature, String speciality) {}
}
