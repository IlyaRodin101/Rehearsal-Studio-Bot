package ru.urfu.echobot.model;

import java.util.Locale;
import org.jetbrains.annotations.NotNull;

/// Пользователь мессенджера, который хотя бы раз писал боту.
///
/// @param id       идентификатор пользователя в мессенджере
/// @param username имя пользователя без символа `@` в нижнем регистре; может быть пустым
/// @param role     роль пользователя в боте
public record User(long id, @NotNull String username, @NotNull UserRole role) {

    /// Приводит имя пользователя к единому виду и проверяет роль.
    public User {
        String value = username == null ? "" : username.trim();
        if (value.startsWith("@")) {
            value = value.substring(1);
        }
        username = value.toLowerCase(Locale.ROOT);
        if (role == null) {
            throw new IllegalArgumentException("Роль пользователя не может быть пустой");
        }
    }

    /// Создаёт обычного пользователя без административных прав.
    ///
    /// @param id       идентификатор пользователя в мессенджере
    /// @param username имя пользователя
    public User(long id, @NotNull String username) {
        this(id, username, UserRole.USER);
    }

    /// Возвращает имя пользователя для показа в сообщениях.
    ///
    /// @return упоминание пользователя или его идентификатор, если имя неизвестно
    public String displayName() {
        return username.isEmpty() ? String.valueOf(id) : "@" + username;
    }
}
