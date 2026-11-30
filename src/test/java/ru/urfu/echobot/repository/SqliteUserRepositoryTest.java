package ru.urfu.echobot.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.urfu.echobot.model.User;
import ru.urfu.echobot.model.UserRole;

/// Проверяет сохранение пользователей и их ролей в SQLite.
final class SqliteUserRepositoryTest {
    @TempDir
    private Path temporaryDirectory;
    private SqliteDatabase database;

    /// Создаёт отдельную базу данных для каждого теста.
    @BeforeEach
    void setUp() {
        database = new SqliteDatabase(temporaryDirectory.resolve("bookings.db").toString());
    }

    /// Имя пользователя ищется без учёта регистра и символа `@`, а последнее имя заменяет прежнее.
    @Test
    void userIsFoundByNormalizedUsernameAndNameIsUpdated() {
        SqliteUserRepository users = new SqliteUserRepository(database);

        users.remember(201, "@Ivan_Admin");
        users.remember(201, "ivan_new");

        User loaded = users.findByUsername("@IVAN_NEW").orElseThrow();
        assertEquals(201, loaded.id());
        assertEquals("ivan_new", loaded.username());
        assertEquals(UserRole.USER, loaded.role());
        assertTrue(users.findByUsername("ivan_admin").isEmpty());
    }

    /// Обычный пользователь становится администратором и снова понижается до обычного.
    @Test
    void administratorRoleIsAssignedAndRemoved() {
        SqliteUserRepository users = new SqliteUserRepository(database);
        users.remember(201, "anna_admin");

        users.assignRole(201, UserRole.ADMIN);

        assertEquals(UserRole.ADMIN, users.roleOf(201));
        assertEquals(1, users.findAdministrators().size());
        assertEquals("anna_admin", users.findAdministrators().getFirst().username());

        users.assignRole(201, UserRole.USER);

        assertEquals(UserRole.USER, users.roleOf(201));
        assertTrue(users.findAdministrators().isEmpty());
    }

    /// Владельцы из конфигурации сохраняются, а исключённый владелец понижается до обычного.
    @Test
    void ownersAreSynchronizedWithConfigurationAndSurviveRecreation() {
        SqliteUserRepository users = new SqliteUserRepository(database);
        users.syncOwners(Set.of(301L, 302L));

        assertEquals(UserRole.OWNER, users.roleOf(301));
        assertEquals(UserRole.OWNER, users.roleOf(302));

        users.syncOwners(Set.of(301L));

        SqliteDatabase reopened = new SqliteDatabase(temporaryDirectory.resolve("bookings.db").toString());
        SqliteUserRepository reopenedUsers = new SqliteUserRepository(reopened);
        assertEquals(UserRole.OWNER, reopenedUsers.roleOf(301));
        assertEquals(UserRole.USER, reopenedUsers.roleOf(302));
    }

    /// Роль владельца сохраняется при запоминании нового имени пользователя.
    @Test
    void rememberingUsernameKeepsOwnerRole() {
        SqliteUserRepository users = new SqliteUserRepository(database);
        users.syncOwners(Set.of(301L));

        users.remember(301, "owner_name");

        assertEquals(UserRole.OWNER, users.roleOf(301));
        assertEquals("owner_name", users.findById(301).orElseThrow().username());
    }
}
