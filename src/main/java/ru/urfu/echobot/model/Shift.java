package ru.urfu.echobot.model;

import java.time.LocalDate;
import org.jetbrains.annotations.NotNull;

/// Смена одного администратора на конкретной базе в конкретный день.
///
/// @param id        идентификатор смены
/// @param baseId    идентификатор базы
/// @param adminId   идентификатор администратора
/// @param date      день смены
/// @param status    состояние предложения смены
/// @param offeredOn день, в который смена была предложена администратору
public record Shift(long id, long baseId, long adminId, @NotNull LocalDate date,
                    @NotNull ShiftStatus status, @NotNull LocalDate offeredOn) {

    /// Проверяет значения смены.
    public Shift {
        if (baseId <= 0) {
            throw new IllegalArgumentException("Идентификатор базы должен быть положительным");
        }
        if (adminId <= 0) {
            throw new IllegalArgumentException("Идентификатор администратора должен быть положительным");
        }
    }

    /// Возвращает копию смены с другим состоянием.
    ///
    /// @param value новое состояние
    /// @return смена с изменённым состоянием
    public Shift withStatus(@NotNull ShiftStatus value) {
        return new Shift(id, baseId, adminId, date, value, offeredOn);
    }
}
