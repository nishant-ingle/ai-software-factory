package dev.softwarefactory.agents;

import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

/** Safe, actionable provider errors. Never includes provider response bodies or configured URLs. */
public final class ProviderErrorMessages {
    private ProviderErrorMessages() {}

    public static String describe(String provider, String model, Exception error) {
        String name = providerName(provider);
        if (error instanceof HttpStatusCodeException httpError) {
            int status = httpError.getStatusCode().value();
            return switch (status) {
                case 401, 403 -> name + " rejected the credentials or account permissions (HTTP " + status
                        + "). Check the configured API key and account access.";
                case 404 -> name + " could not find the configured endpoint or model (HTTP 404). Check the provider URL and model name.";
                case 429 -> name + " rate limited the request or the account has insufficient quota (HTTP 429). Check usage limits, billing, and retry later.";
                default -> status >= 500
                        ? name + " had a server error (HTTP " + status + "). Retry in a moment."
                        : name + " rejected the request (HTTP " + status + "). Check the provider URL, model, and request configuration.";
            };
        }
        if (error instanceof ResourceAccessException) {
            return "Could not connect to " + name + " for model '" + model
                    + "'. Check that the provider is running and that its configured URL is reachable.";
        }
        if (error instanceof RestClientException) {
            return "The request to " + name + " for model '" + model
                    + "' failed before a valid response was received. Check provider connectivity and retry.";
        }
        return name + " returned a response that could not be processed. Check that the configured model supports the requested JSON response format.";
    }

    private static String providerName(String provider) {
        return switch (provider) {
            case "openai" -> "OpenAI";
            case "ollama" -> "Ollama";
            default -> "The configured LLM provider ('" + provider + "')";
        };
    }
}
