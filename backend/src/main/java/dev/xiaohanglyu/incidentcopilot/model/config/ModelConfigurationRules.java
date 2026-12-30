package dev.xiaohanglyu.incidentcopilot.model.config;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties.Model;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties.Provider;

/**
 * The rules a model configuration must meet to start. Each violation reads
 * {@code <setting>: <reason>}. Reasons never repeat the configured value.
 */
final class ModelConfigurationRules {

    private static final String PREFIX = "incident-copilot.ai.providers";

    private ModelConfigurationRules() {
    }

    static List<String> violations(ModelProperties properties) {
        List<String> violations = new ArrayList<>();
        Map<String, String> providerPaths = new HashMap<>();
        Map<String, String> modelPaths = new HashMap<>();

        List<Provider> providers = properties.providers();
        for (int providerIndex = 0; providerIndex < providers.size(); providerIndex++) {
            Provider provider = providers.get(providerIndex);
            String providerPath = PREFIX + "[" + providerIndex + "]";
            checkProvider(provider, providerPath, violations);
            checkUnique(provider.id(), providerPath, providerPaths, violations);

            for (int modelIndex = 0; modelIndex < provider.models().size(); modelIndex++) {
                Model model = provider.models().get(modelIndex);
                String modelPath = providerPath + ".models[" + modelIndex + "]";
                checkModel(model, modelPath, violations);
                checkUnique(model.id(), modelPath, modelPaths, violations);
            }
        }

        return List.copyOf(violations);
    }

    private static void checkProvider(Provider provider, String path, List<String> violations) {
        requireText(provider.id(), path + ".id", violations);
        requireText(provider.name(), path + ".name", violations);
        requireText(provider.type(), path + ".type", violations);

        checkBaseUrl(provider, path + ".base-url", violations);
    }

    private static void checkModel(Model model, String path, List<String> violations) {
        requireText(model.id(), path + ".id", violations);
        requireText(model.name(), path + ".name", violations);
        requireText(model.displayName(), path + ".display-name", violations);
        requireText(model.tokenizer(), path + ".tokenizer", violations);

        checkTokenLimits(model, path, violations);
    }

    private static void checkTokenLimits(Model model, String path, List<String> violations) {
        Integer contextWindow = model.contextWindow();
        Integer maxOutputTokens = model.maxOutputTokens();

        if (contextWindow == null) {
            violations.add(path + ".context-window: must be set");
        } else if (contextWindow < 1) {
            violations.add(path + ".context-window: must be at least 1 token");
        }

        if (maxOutputTokens == null) {
            violations.add(path + ".max-output-tokens: must be set");
        } else if (maxOutputTokens < 1) {
            violations.add(path + ".max-output-tokens: must be at least 1 token");
        } else if (contextWindow != null && contextWindow >= 1 && maxOutputTokens > contextWindow) {
            violations.add(path + ".max-output-tokens: must not exceed context-window");
        }
    }

    private static void checkBaseUrl(Provider provider, String path, List<String> violations) {
        if (isBlank(provider.baseUrl())) {
            violations.add(path + ": must be set");
            return;
        }

        URI uri;
        try {
            uri = new URI(provider.baseUrl().strip());
        } catch (URISyntaxException exception) {
            violations.add(path + ": must be a valid absolute URL");
            return;
        }

        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();

        if (!scheme.equals("https") && !scheme.equals("http")) {
            violations.add(path + ": must be an absolute http or https URL");
            return;
        }

        if (uri.getHost() == null) {
            violations.add(path + ": must name a host");
        }

        if (uri.getRawUserInfo() != null) {
            violations.add(path + ": must not contain credentials; set api-key instead");
        }

        if (uri.getRawQuery() != null) {
            violations.add(path + ": must not have a query");
        }

        if (uri.getRawFragment() != null) {
            violations.add(path + ": must not have a fragment");
        }

        if (scheme.equals("http") && provider.hasDeclaredApiKey()) {
            violations.add(path + ": must use https when the provider has an api-key");
        }
    }

    private static void checkUnique(String id, String path, Map<String, String> seen, List<String> violations) {
        if (isBlank(id)) {
            return;
        }

        String firstPath = seen.putIfAbsent(id, path);

        if (firstPath != null) {
            violations.add(path + ".id: must be unique; " + firstPath + ".id has the same value");
        }
    }

    private static void requireText(String value, String path, List<String> violations) {
        if (isBlank(value)) {
            violations.add(path + ": must not be blank");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
