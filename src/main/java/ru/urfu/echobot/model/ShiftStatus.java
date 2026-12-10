package ru.urfu.echobot.model;

/// Состояние предложенной администратору смены.
public enum ShiftStatus {
    /// Смена предложена администратору и ждёт ответа.
    OFFERED,
    /// Администратор принял смену.
    ACCEPTED,
    /// Администратор отклонил смену или не ответил вовремя.
    REJECTED;

    /// Проверяет, что смена ещё занимает день базы.
    ///
    /// @return true, если смена предложена или принята
    public boolean isActive() {
        return this != REJECTED;
    }
}
