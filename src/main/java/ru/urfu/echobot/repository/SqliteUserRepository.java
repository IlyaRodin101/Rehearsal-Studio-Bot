package ru.urfu.echobot.repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import ru.urfu.echobot.model.User;
import ru.urfu.echobot.model.UserRole;

/// Хранит пользователей и их роли в SQLite.
public final class SqliteUserRepository implements UserRepository {
    /// Первая позиция параметра в запросах пользователей.
    private static final int FIRST_PARAMETER = 1;
    /// Вторая позиция параметра в запросах пользователей.
    private static final int SECOND_PARAMETER = 2;
    /// Третья позиция параметра в запросах пользователей.
    private static final int THIRD_PARAMETER = 3;
    /// Начало запроса вставки или обновления пользователя.
    private static final String UPSERT_USER =
            "INSERT INTO known_users(id,username,role) VALUES(?,?,?) ";
    /// Обновление роли при конфликте идентификатора.
    private static final String UPDATE_ROLE_ON_CONFLICT =
            "ON CONFLICT(id) DO UPDATE SET role=excluded.role";
    /// Сообщение об ошибке поиска пользователя.
    private static final String FIND_USER_ERROR = "Не удалось найти пользователя";

    /// База данных, через которую выполняются запросы.
    private final SqliteDatabase database;

    /// Создаёт хранилище пользователей.
    ///
    /// @param database база данных SQLite
    public SqliteUserRepository(SqliteDatabase database) {
        this.database = database;
    }

    /// Запоминает идентификатор и имя пользователя.
    ///
    /// @param userId   идентификатор пользователя в мессенджере
    /// @param username имя пользователя
    @Override
    public void remember(long userId, String username) {
        String normalized = normalize(username);
        if (normalized.isEmpty()) {
            return;
        }
        try (Connection connection = database.open();
             PreparedStatement statement = connection.prepareStatement(
                     UPSERT_USER + "ON CONFLICT(id) DO UPDATE SET username=excluded.username")) {
            statement.setLong(FIRST_PARAMETER, userId);
            statement.setString(SECOND_PARAMETER, normalized);
            statement.setString(THIRD_PARAMETER, UserRole.USER.name());
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Не удалось сохранить пользователя", exception);
        }
    }

    /// Ищет пользователя по идентификатору.
    ///
    /// @param userId идентификатор пользователя в мессенджере
    /// @return найденный пользователь или пустой результат
    @Override
    public Optional<User> findById(long userId) {
        try (Connection connection = database.open();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT id,username,role FROM known_users WHERE id=?")) {
            statement.setLong(FIRST_PARAMETER, userId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? Optional.of(readUser(rows)) : Optional.empty();
            }
        } catch (SQLException exception) {
            throw new IllegalStateException(FIND_USER_ERROR, exception);
        }
    }

    /// Ищет пользователя по имени без учёта регистра и символа `@`.
    ///
    /// @param username имя пользователя
    /// @return найденный пользователь или пустой результат
    @Override
    public Optional<User> findByUsername(String username) {
        String normalized = normalize(username);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        try (Connection connection = database.open();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT id,username,role FROM known_users WHERE username=? COLLATE NOCASE "
                             + "AND username<>'' ORDER BY id DESC LIMIT 1")) {
            statement.setString(FIRST_PARAMETER, normalized);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? Optional.of(readUser(rows)) : Optional.empty();
            }
        } catch (SQLException exception) {
            throw new IllegalStateException(FIND_USER_ERROR, exception);
        }
    }

    /// Возвращает пользователей с ролью администратора.
    ///
    /// @return администраторы, отсортированные по имени пользователя
    @Override
    public List<User> findAdministrators() {
        try (Connection connection = database.open();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT id,username,role FROM known_users WHERE role=? ORDER BY username")) {
            statement.setString(FIRST_PARAMETER, UserRole.ADMIN.name());
            try (ResultSet rows = statement.executeQuery()) {
                List<User> administrators = new ArrayList<>();
                while (rows.next()) {
                    administrators.add(readUser(rows));
                }
                return administrators;
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Не удалось прочитать администраторов", exception);
        }
    }

    /// Назначает пользователю роль. Если пользователь ещё не сохранён, создаёт его.
    ///
    /// @param userId идентификатор пользователя в мессенджере
    /// @param role   новая роль
    @Override
    public void assignRole(long userId, UserRole role) {
        Objects.requireNonNull(role, "Роль не может быть пустой");
        try (Connection connection = database.open();
             PreparedStatement statement = connection.prepareStatement(
                     UPSERT_USER + UPDATE_ROLE_ON_CONFLICT)) {
            statement.setLong(FIRST_PARAMETER, userId);
            statement.setString(SECOND_PARAMETER, "");
            statement.setString(THIRD_PARAMETER, role.name());
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Не удалось назначить роль пользователю", exception);
        }
    }

    /// Синхронизирует владельцев с настройками приложения.
    ///
    /// @param ownerIds идентификаторы владельцев из конфигурации
    @Override
    public void syncOwners(Set<Long> ownerIds) {
        Objects.requireNonNull(ownerIds, "Список владельцев не может быть пустым");
        try (Connection connection = database.open()) {
            connection.setAutoCommit(false);
            try {
                demoteOwners(connection);
                promoteOwners(connection, ownerIds);
                connection.commit();
            } catch (SQLException exception) {
                connection.rollback();
                throw exception;
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Не удалось синхронизировать владельцев", exception);
        }
    }

    /// Возвращает пользователя из текущей строки результата.
    ///
    /// @param rows строка результата запроса
    /// @return пользователь с ролью
    /// @throws SQLException если значения строки не прочитаны
    private User readUser(ResultSet rows) throws SQLException {
        return new User(rows.getLong("id"), rows.getString("username"),
                UserRole.valueOf(rows.getString("role")));
    }

    /// Понижает всех сохранённых владельцев до обычных пользователей.
    ///
    /// @param connection соединение внутри транзакции
    /// @throws SQLException если роли не обновлены
    private void demoteOwners(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE known_users SET role=? WHERE role=?")) {
            statement.setString(FIRST_PARAMETER, UserRole.USER.name());
            statement.setString(SECOND_PARAMETER, UserRole.OWNER.name());
            statement.executeUpdate();
        }
    }

    /// Назначает роль владельца пользователям из конфигурации.
    ///
    /// @param connection соединение внутри транзакции
    /// @param ownerIds   идентификаторы владельцев
    /// @throws SQLException если роли не сохранены
    private void promoteOwners(Connection connection, Set<Long> ownerIds) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                UPSERT_USER + UPDATE_ROLE_ON_CONFLICT)) {
            for (long ownerId : ownerIds) {
                statement.setLong(FIRST_PARAMETER, ownerId);
                statement.setString(SECOND_PARAMETER, "");
                statement.setString(THIRD_PARAMETER, UserRole.OWNER.name());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    /// Приводит имя пользователя к виду, в котором оно хранится.
    ///
    /// @param username имя пользователя
    /// @return имя без символа `@` в нижнем регистре
    private String normalize(String username) {
        String value = username == null ? "" : username.trim();
        if (value.startsWith("@")) {
            value = value.substring(1);
        }
        return value.toLowerCase(Locale.ROOT);
    }
}
