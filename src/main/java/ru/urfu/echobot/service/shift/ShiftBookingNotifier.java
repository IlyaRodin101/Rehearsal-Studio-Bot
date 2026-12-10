package ru.urfu.echobot.service.shift;

import ru.urfu.echobot.bot.Bot;
import ru.urfu.echobot.model.Base;
import ru.urfu.echobot.model.Booking;
import ru.urfu.echobot.model.Room;

/// Уведомляет администратора смены о событиях с бронями.
public interface ShiftBookingNotifier {

    /// Сообщает о новой брони на день смены.
    ///
    /// @param base    база брони
    /// @param room    зал брони
    /// @param booking созданная бронь
    /// @param bot     бот для отправки
    void bookingCreated(Base base, Room room, Booking booking, Bot bot);

    /// Сообщает об отмене брони на день смены.
    ///
    /// @param base        база брони
    /// @param room        зал брони
    /// @param booking     отменённая бронь
    /// @param cancellerId тот, кто отменил бронь
    /// @param bot         бот для отправки
    void bookingCancelled(Base base, Room room, Booking booking, long cancellerId, Bot bot);
}
