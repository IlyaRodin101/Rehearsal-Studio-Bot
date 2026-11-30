package ru.urfu.echobot.repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import ru.urfu.echobot.model.User;
import ru.urfu.echobot.model.UserRole;

/// Хранилище пользователей бота и их ролей.
public interface UserRepository {

    /// Запоминает идентификатор и имя пользователя, не меняя его роль.
    ///
    /// @param userId   идентификатор пользователя в мессенджере
    /// @param username имя пользователя
    void remember(long userId, String username);

    /// Ищет пользователя по идентификатору.
    ///
    /// @param userId идентификатор пользователя в мессенджере
    /// @return найденный пользователь или пустой результат
    Optional<User> findById(long userId);

    /// Ищет пользователя по имени без учёта регистра и символа `@`.
    ///
    /// @param username имя пользователя
    /// @return найденный пользователь или пустой результат
    Optional<User> findByUsername(String username);

    /// Возвращает пользователей с ролью администратора.
    ///
    /// @return администраторы, отсортированные по имени пользователя
    List<User> findAdministrators();

    /// Назначает пользователю роль. Если пользователь ещё не сохранён, создаёт его.
    ///
    /// @param userId идентификатор пользователя в мессенджере
    /// @param role   новая роль
    void assignRole(long userId, UserRole role);

    /// Синхронизирует владельцев с настройками приложения.
    ///
    /// @param ownerIds идентификаторы владельцев из конфигурации
    void syncOwners(Set<Long> ownerIds);

    /// Возвращает роль пользователя.
    ///
    /// @param userId идентификатор пользователя в мессенджере
    /// @return роль пользователя или [UserRole#USER], если он ещё не сохранён
    default UserRole roleOf(long userId) {
        return findById(userId).map(User::role).orElse(UserRole.USER);
    }
}
