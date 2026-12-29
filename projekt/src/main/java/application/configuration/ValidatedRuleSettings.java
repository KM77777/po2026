package application.configuration;

import domain.RuleConfiguration;
import java.util.List;

/** Niezmienny zestaw przeznaczony do zapisu. Tworzy go polityka konfiguracji. */
public final class ValidatedRuleSettings {
    private final List<RuleConfiguration> configurations;

    ValidatedRuleSettings(List<RuleConfiguration> configurations) {
        this.configurations = List.copyOf(configurations);
        if (!RuleConfigurationPolicy.hasExpectedRules(this.configurations)) {
            throw new IllegalArgumentException("Expected the complete set of rules with matching parameters");
        }
    }

    public List<RuleConfiguration> configurations() {
        return configurations;
    }
}
