package ru.urfu.echobot.service.shift;

import ru.urfu.echobot.bot.Bot;
import ru.urfu.echobot.model.Base;
import ru.urfu.echobot.model.Booking;
import ru.urfu.echobot.model.Room;

/// Уведомитель смен, который ничего не отправляет.
public final class NoopShiftBookingNotifier implements ShiftBookingNotifier {

    /// Не отправляет уведомление о новой брони.
    ///
    /// @param base    база брони
    /// @param room    зал брони
    /// @param booking созданная бронь
    /// @param bot     бот для отправки
    @Override
    public void bookingCreated(Base base, Room room, Booking booking, Bot bot) {
    }

    /// Не отправляет уведомление об отмене брони.
    ///
    /// @param base        база брони
    /// @param room        зал брони
    /// @param booking     отменённая бронь
    /// @param cancellerId тот, кто отменил бронь
    /// @param bot         бот для отправки
    @Override
    public void bookingCancelled(Base base, Room room, Booking booking, long cancellerId, Bot bot) {
    }
}
