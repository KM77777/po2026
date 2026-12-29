package application.configuration;

import application.execution.OperationError;
import application.repository.RepositoryException;
import application.repository.RuleConfigurationRepository;
import domain.RuleConfiguration;
import infrastructure.persistence.LocalRuleConfigurationRepository;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static application.configuration.RuleConfigurationPolicy.FAILED_LOGIN;
import static org.junit.jupiter.api.Assertions.*;

class RuleConfigurationServiceTest {
    private final RuleConfigurationPolicy policy = new RuleConfigurationPolicy();
    private final ConfigurationDraft draft = ConfigurationDraft.from(policy.createDefaults());
    private final TestRepository repository = new TestRepository();
    private final RuleConfigurationService service = new RuleConfigurationService(repository, policy);

    @Test
    void firstReadDoesNotSaveDefaultsAndSuccessfulSaveUsesSnapshot() {
        assertTrue(service.loadAll().isEmpty());
        assertEquals(0, repository.writes);
        ConfigurationDraft snapshot = draft.snapshot();
        draft.applyChanges(FAILED_LOGIN, Map.of("threshold", "1"));
        assertTrue(service.saveDraft(snapshot).isEmpty());
        assertEquals(1, repository.writes);
        assertEquals(policy.createDefaults(), service.loadAll().orElseThrow());
    }

    @Test
    void invalidDraftDoesNotReachRepository() {
        draft.applyChanges(FAILED_LOGIN, Map.of("enabled", "unknown"));
        assertEquals("enabled", service.saveDraft(draft).getFirst().field());
        assertThrows(NullPointerException.class, () -> service.saveDraft(null));
        assertEquals(0, repository.writes);
    }

    @Test
    void readAndWriteFailuresPropagate() {
        repository.failure = new RepositoryException(new OperationError("Awaria repozytorium."));
        assertSame(repository.failure, assertThrows(RepositoryException.class, service::loadAll));
        assertSame(repository.failure, assertThrows(RepositoryException.class, () -> service.saveDraft(draft)));
    }

    @Test
    void sqlitePreservesSavedVersionAfterInvalidEdit(@TempDir Path directory) {
        Path file = directory.resolve("test.db");
        var first = new RuleConfigurationService(new LocalRuleConfigurationRepository(file), policy);
        assertTrue(first.loadAll().isEmpty());
        assertTrue(first.saveDraft(draft.snapshot()).isEmpty());
        draft.applyChanges(FAILED_LOGIN, Map.of("windowSeconds", "0"));
        assertFalse(first.saveDraft(draft.snapshot()).isEmpty());
        var second = new RuleConfigurationService(new LocalRuleConfigurationRepository(file), policy);
        assertEquals(policy.createDefaults(), second.loadAll().orElseThrow());
    }

    private static final class TestRepository implements RuleConfigurationRepository {
        private RepositoryException failure;
        private int writes;
        private Optional<List<RuleConfiguration>> saved = Optional.empty();

        public Optional<List<RuleConfiguration>> loadAll() {
            if (failure != null) {
                throw failure;
            }
            return saved;
        }

        public Optional<List<RuleConfiguration>> loadActiveConfigurations() {
            throw new AssertionError();
        }

        public void saveAll(ValidatedRuleSettings settings) {
            writes++;
            if (failure != null) {
                throw failure;
            }
            saved = Optional.of(settings.configurations());
        }
    }
}
