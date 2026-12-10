package ru.urfu.echobot.service.shift;

import java.util.List;

/// Хранит очередь дней, которые владелец назначает за один проход.
final class ShiftAssignmentSession {
    /// Дни, которые осталось назначить.
    private final List<ShiftSlot> slots;
    /// Позиция текущего дня.
    private int index;
    /// Сколько предложений отправлено за проход.
    private int offerCount;

    /// Создаёт проход по указанным дням.
    ///
    /// @param slots дни назначения
    ShiftAssignmentSession(List<ShiftSlot> slots) {
        this.slots = List.copyOf(slots);
    }

    /// Возвращает текущий день или null, если проход завершён.
    ///
    /// @return текущий день назначения
    ShiftSlot current() {
        return index < slots.size() ? slots.get(index) : null;
    }

    /// Переходит к следующему дню.
    void advance() {
        index++;
    }

    /// Запоминает отправленное предложение.
    void markOffer() {
        offerCount++;
    }

    /// Возвращает число отправленных предложений.
    ///
    /// @return количество предложений
    int offerCount() {
        return offerCount;
    }
}
