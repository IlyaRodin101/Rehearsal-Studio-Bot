package ru.urfu.echobot.service.shift;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/// Хранит незавершённые проходы назначения смен по владельцам.
final class ShiftSessions {
    /// Проходы назначения, индексированные по идентификатору владельца.
    private final Map<Long, ShiftAssignmentSession> sessions = new ConcurrentHashMap<>();

    /// Возвращает проход владельца.
    ///
    /// @param userId идентификатор владельца
    /// @return проход или null
    ShiftAssignmentSession get(long userId) {
        return sessions.get(userId);
    }

    /// Сохраняет проход владельца.
    ///
    /// @param userId  идентификатор владельца
    /// @param session новый проход
    void put(long userId, ShiftAssignmentSession session) {
        sessions.put(userId, session);
    }

    /// Удаляет проход владельца.
    ///
    /// @param userId идентификатор владельца
    void remove(long userId) {
        sessions.remove(userId);
    }
}
