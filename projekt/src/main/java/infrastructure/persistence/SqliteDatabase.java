package infrastructure.persistence;

import application.execution.OperationError;
import application.repository.RepositoryException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Properties;

/** Wspólny plik i granice transakcji JDBC. Połączenie istnieje tylko na czas operacji. */
final class SqliteDatabase {
    static final Path DEFAULT_FILE = Path.of("mini-siem.db");
    private final String url;

    SqliteDatabase(Path file) {
        url = "jdbc:sqlite:" + file.toAbsolutePath().toUri().toASCIIString();
    }

    private Connection connect() throws SQLException {
        Properties options = new Properties();
        options.setProperty("foreign_keys", "true");
        return DriverManager.getConnection(url, options);
    }

    void initialize(String... statements) {
        transaction("Nie udało się przygotować bazy danych.", connection -> {
            for (String sql : statements) {
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    statement.executeUpdate();
                }
            }
            return null;
        });
    }

    @FunctionalInterface
    interface Work<T> {
        T execute(Connection connection) throws SQLException;
    }

    /** Wynik opuszcza metodę po zatwierdzeniu. Szczegóły JDBC nie trafiają do diagnostyki. */
    <T> T transaction(String message, Work<T> work) {
        try (Connection connection = connect()) {
            connection.setAutoCommit(false);
            try {
                T result = work.execute(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException ex) {
                connection.rollback();
                throw ex;
            }
        } catch (SQLException ex) {
            throw new RepositoryException(new OperationError(message));
        }
    }
}
