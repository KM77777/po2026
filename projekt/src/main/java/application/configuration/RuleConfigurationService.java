package application.configuration;

import application.repository.RuleConfigurationRepository;
import domain.RuleConfiguration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Koordynuje edycję i zapis. Awarie repozytorium propaguje do klienta. */
public final class RuleConfigurationService {
    private final RuleConfigurationRepository configurations;
    private final RuleConfigurationPolicy policy;

    public RuleConfigurationService(RuleConfigurationRepository configurations, RuleConfigurationPolicy policy) {
        this.configurations = Objects.requireNonNull(configurations, "configurations");
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    /** Tylko pusty Optional pozwala klientowi użyć ustawień domyślnych. */
    public Optional<List<RuleConfiguration>> loadAll() {
        return configurations.loadAll().map(List::copyOf);
    }

    /** Błędy walidacji pomijają zapis. Pustą listę zwraca dopiero po potwierdzeniu transakcji. */
    public List<FieldError> saveDraft(ConfigurationDraft draftSnapshot) {
        ValidationResult result = policy.validate(draftSnapshot);
        if (!result.isValid()) {
            return result.errors();
        }
        configurations.saveAll(result.settings().orElseThrow());
        return List.of();
    }
}
