package dev.softwarefactory.preflight;

import dev.softwarefactory.planning.ImplementationPlan.SourceRequirement;
import java.util.List;
import java.util.Locale;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Versioned, evidence-backed description of the current generated-app surface. */
@Component
public class PreflightCapabilityCatalog {
    public static final String VERSION = "1.2";

    public record Capability(String id, String label, String evidence) {}
    public record UnsupportedCapability(String id, String label, String explanation, Pattern pattern) {}
    public record UnsupportedMatch(String id, String label, String explanation) {}

    private static final Pattern NEGATED_SUFFIX = Pattern.compile(
            "(?i)\\b(?:no|without|not|never|avoid|exclude|do not|does not)(?:(?!\\bbut\\b)[\\s,]+[\\w-]+){0,12}[\\s,]*$");

    private static final List<Capability> CAPABILITIES = List.of(
            new Capability("CRUD_WEB_APP", "Spring Boot and React CRUD application",
                    "templates/crud-app; backend and frontend generation stages; E4 backend/frontend/integration checks"),
            new Capability("LOCAL_CATALOG_SEARCH", "Search locally loaded catalog records and show up to three matches",
                    "PlanValidator search rules; FrontendCrudScaffoldWriter local ranking; E4 frontend and integration checks"),
            new Capability("READ_ONLY_SELECTOR", "Single-page selector over records returned by a collection API",
                    "FrontendCrudScaffoldWriter selection mode; E4 frontend tests"),
            new Capability("LOCAL_THREEJS_SELECTOR", "Single-page selector with locally modeled animated Three.js figures",
                    "FigureWandererSource; E4 frontend checks; E6 figure-selector browser journey"));

    private static final List<UnsupportedCapability> UNSUPPORTED = List.of(
            unsupported("AUTHENTICATION", "Authentication and role-based access",
                    "Login, OAuth, and role-based access are not implemented by the current app template.",
                    "\\b(authentication|authorization|oauth|login|sign[ -]?in|role-based|permissions?)\\b"),
            unsupported("PAYMENTS", "Payment processing",
                    "Payment gateways, subscriptions, and checkout are not implemented.",
                    "\\b(payment|payments|checkout|stripe|paypal|subscription)\\b"),
            unsupported("EXTERNAL_INTEGRATIONS", "External service integrations",
                    "The factory does not configure or verify third-party service integrations.",
                    "\\b(external|third[ -]party) service integrations?\\b|\\b(external|third[ -]party) integrations?\\b"),
            unsupported("VIDEO_SERVICES", "Live video consultations",
                    "Live video and teleconference services are not implemented.",
                    "\\b(twilio|video consultations?|video calls?|teleconference)\\b"),
            unsupported("AUDIO_PLAYBACK", "Audio playback",
                    "Audio playback and its media controls are not implemented by the current generated-app template.",
                    "\\b(audio|music|sound) playback\\b|\\b(play|stream) (?:audio|music|sound)\\b"),
            unsupported("REAL_TIME_MESSAGING", "Real-time messaging",
                    "Real-time messaging and its transport are not implemented.",
                    "\\b(websocket|real[ -]time (messaging|chat|messages?))\\b"),
            unsupported("FILE_STORAGE", "File uploads and object storage",
                    "File upload and remote object storage are not implemented.",
                    "\\b(file uploads?|upload files?|file storage|object storage|amazon s3|\\bs3\\b)\\b"),
            unsupported("NOTIFICATIONS", "Email, SMS, and push delivery",
                    "Email, SMS, and push notification delivery are not implemented.",
                    "\\b(email|sms|push) notifications?\\b|\\bsend (email|sms)\\b"),
            unsupported("BACKGROUND_JOBS", "Background and scheduled jobs",
                    "Background workers and scheduled jobs are not implemented.",
                    "\\b(background|scheduled) jobs?\\b|\\bscheduled (?:[\\w-]+\\s+){0,2}(reminders?|tasks?)\\b"),
            unsupported("MULTI_TENANCY", "Multi-tenant data isolation",
                    "Tenant-aware isolation and access control are not implemented.",
                    "\\b(multi[ -]tenant|tenant isolation|tenant-aware)\\b"),
            unsupported("NATIVE_MOBILE", "Native iOS and Android applications",
                    "The current generator creates browser-based React applications, not native mobile apps.",
                    "\\b(native )?(ios|android)( and (native )?(ios|android))? (applications?|apps?)\\b|\\bnative mobile apps?\\b|\\bmobile applications?\\b"),
            unsupported("REMOTE_DEPLOYMENT", "Remote deployment and hosting",
                    "The factory generates local project files but does not deploy or host applications.",
                    "\\b(remote|cloud|production) deployment\\b|\\bdeploy(?:ment)? to (?:aws|azure|gcp|production|the cloud)\\b|\\bhost(?:ing)? (?:the app|the application|online|in the cloud)\\b"));

    public String version() { return VERSION; }

    public List<Capability> capabilities() { return CAPABILITIES; }

    public List<UnsupportedCapability> unsupportedCapabilities() { return UNSUPPORTED; }

    /** Deterministically recognizes known unsupported requests without relying on model output. */
    public List<UnsupportedMatch> unsupportedIn(SourceRequirement requirement) {
        String text = requirement == null || requirement.description() == null ? "" : requirement.description();
        List<UnsupportedMatch> matches = new ArrayList<>();
        for (UnsupportedCapability capability : UNSUPPORTED) {
            Matcher matcher = capability.pattern().matcher(text);
            boolean requested = false;
            while (matcher.find()) {
                String preceding = text.substring(0, matcher.start());
                String recent = preceding.substring(Math.max(0, preceding.length() - 96));
                if (!NEGATED_SUFFIX.matcher(recent).find()) { requested = true; break; }
            }
            if (requested) matches.add(new UnsupportedMatch(capability.id(), capability.label(), capability.explanation()));
        }
        return List.copyOf(matches);
    }

    public Capability forRequirement(SourceRequirement requirement) {
        String text = (requirement.id() + " " + requirement.description()).toLowerCase(Locale.ROOT);
        if (text.contains("three.js") || text.contains("three js") || text.contains("3d figure"))
            return CAPABILITIES.get(3);
        if (text.matches("(?s).*\\b(search|catalog|recommend|top three|top 3)\\b.*"))
            return CAPABILITIES.get(1);
        if (text.matches("(?s).*\\b(select|selector|choose|choice|pick)\\b.*"))
            return CAPABILITIES.get(2);
        return CAPABILITIES.getFirst();
    }

    private static UnsupportedCapability unsupported(String id, String label, String explanation, String regex) {
        return new UnsupportedCapability(id, label, explanation, Pattern.compile(regex, Pattern.CASE_INSENSITIVE));
    }
}
