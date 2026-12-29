package application.repository;

import application.configuration.ValidatedRuleSettings;
import domain.RuleConfiguration;
import java.util.List;
import java.util.Optional;

/** Trwałe ustawienia. Awaria odczytu lub zapisu zgłasza RepositoryException. */
public interface RuleConfigurationRepository {
    /** Brak zapisu daje pusty Optional. Zapisany zestaw jest kompletny i niezmienny. */
    Optional<List<RuleConfiguration>> loadAll();

    /** Obecna pusta lista oznacza, że wszystkie zapisane reguły wyłączono. */
    Optional<List<RuleConfiguration>> loadActiveConfigurations();

    /** Zastępuje cały zestaw w jednej transakcji. Przyjmuje wyłącznie zatwierdzone ustawienia. */
    void saveAll(ValidatedRuleSettings settings);
}
