package com.checkmateai.coach;

import java.util.List;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.PermissionDeniedException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.errors.UnauthorizedException;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;

/**
 * Claude implementation of {@link CoachModelClient}, using the official Anthropic Java SDK.
 * Used when COACH_PROVIDER=anthropic (see {@link CoachModelConfig}).
 */
public class AnthropicCoachClient implements CoachModelClient {

    private static final Logger log = LoggerFactory.getLogger(AnthropicCoachClient.class);
    /** Server-side refusal fallback (beta): a declined request is retried on a suitable model automatically. */
    private static final String FALLBACK_BETA = "server-side-fallback-2026-07-01";

    private final CoachProperties props;
    private volatile AnthropicClient client;

    public AnthropicCoachClient(CoachProperties props) {
        this.props = props;
    }

    @Override
    public boolean configured() {
        return props.configured();
    }

    @Override
    public String provider() {
        return "anthropic";
    }

    @Override
    public String model() {
        return props.model();
    }

    @Override
    public Reply complete(String systemPrompt, List<Turn> conversation) {
        if (!configured()) {
            throw new CoachException(HttpStatus.SERVICE_UNAVAILABLE, "COACH_NOT_CONFIGURED",
                    "The AI Coach is not configured. Set ANTHROPIC_API_KEY on the backend.");
        }
        MessageCreateParams.Builder params = MessageCreateParams.builder()
                .model(props.model())
                .maxTokens(props.maxTokens())
                .system(systemPrompt)
                .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.MEDIUM).build())
                .putAdditionalHeader("anthropic-beta", FALLBACK_BETA)
                .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"));
        for (Turn t : conversation) {
            if (t.role().equals("assistant")) {
                params.addAssistantMessage(t.content());
            } else {
                params.addUserMessage(t.content());
            }
        }
        try {
            Message response = client().messages().create(params.build());
            if (response.stopReason().isPresent() && response.stopReason().get().equals(StopReason.REFUSAL)) {
                throw new CoachException(HttpStatus.UNPROCESSABLE_ENTITY, "COACH_DECLINED",
                        "The coach declined to answer this request. Try rephrasing your question about the game.");
            }
            String text = response.content().stream()
                    .flatMap(block -> block.text().stream())
                    .map(t -> t.text())
                    .collect(Collectors.joining("\n"))
                    .trim();
            if (text.isEmpty()) {
                throw new CoachException(HttpStatus.BAD_GATEWAY, "COACH_EMPTY", "The coach returned an empty response.");
            }
            return new Reply(text, response.model().asString());
        } catch (UnauthorizedException | PermissionDeniedException e) {
            throw new CoachException(HttpStatus.SERVICE_UNAVAILABLE, "COACH_AUTH_FAILED",
                    "The AI provider rejected the API key. Check ANTHROPIC_API_KEY.");
        } catch (RateLimitException e) {
            throw new CoachException(HttpStatus.TOO_MANY_REQUESTS, "COACH_RATE_LIMITED",
                    "The AI provider is rate limiting requests. Please try again shortly.");
        } catch (AnthropicServiceException e) {
            log.warn("AI provider error {}: {}", e.statusCode(), e.getMessage());
            throw new CoachException(HttpStatus.BAD_GATEWAY, "COACH_PROVIDER_ERROR",
                    "The AI provider returned an error (" + e.statusCode() + "). Please try again.");
        } catch (AnthropicIoException e) {
            throw new CoachException(HttpStatus.BAD_GATEWAY, "COACH_UNREACHABLE",
                    "Could not reach the AI provider. Check your network connection.");
        }
    }

    private AnthropicClient client() {
        AnthropicClient c = client;
        if (c == null) {
            synchronized (this) {
                if (client == null) {
                    client = AnthropicOkHttpClient.builder().apiKey(props.apiKey()).build();
                }
                c = client;
            }
        }
        return c;
    }
}
