package ru.urfu.echobot.service.shift;

import java.time.LocalDate;
import java.util.List;
import ru.urfu.echobot.bot.Bot;
import ru.urfu.echobot.model.Base;
import ru.urfu.echobot.model.Booking;
import ru.urfu.echobot.model.Room;
import ru.urfu.echobot.model.Shift;
import ru.urfu.echobot.repository.ShiftRepository;
import ru.urfu.echobot.service.Message;
import ru.urfu.echobot.service.booking.RussianDateFormatter;

/// Отправляет администратору принятой смены сообщения о бронях этого дня.
public final class ShiftBookingNotifierService implements ShiftBookingNotifier {
    /// Заголовок сообщения о новой брони.
    private static final String CREATED = "Новая бронь на сегодня:";
    /// Заголовок сообщения об отменённой брони.
    private static final String CANCELLED = "Отменена бронь на сегодня:";
    /// Начало строки с клиентом.
    private static final String CUSTOMER = "Клиент: ";
    /// Начало строки с комментарием.
    private static final String COMMENT = "Комментарий: ";
    /// Разделитель частей сообщения.
    private static final String NEWLINE = "\n";
    /// Открывающая кавычка названия базы.
    private static final String BASE_OPEN = "База «";
    /// Закрывающая кавычка названия базы с разделителем.
    private static final String BASE_CLOSE = "», ";

    /// Хранилище смен.
    private final ShiftRepository shiftRepository;
    /// Форматер времени брони.
    private final RussianDateFormatter formatter = new RussianDateFormatter();

    /// Создаёт уведомитель администраторов смен.
    ///
    /// @param shiftRepository хранилище смен
    public ShiftBookingNotifierService(ShiftRepository shiftRepository) {
        this.shiftRepository = shiftRepository;
    }

    /// Сообщает о новой брони на день смены.
    ///
    /// @param base    база брони
    /// @param room    зал брони
    /// @param booking созданная бронь
    /// @param bot     бот для отправки
    @Override
    public void bookingCreated(Base base, Room room, Booking booking, Bot bot) {
        notifyAdmin(base, room, booking, booking.userId(), true, bot);
    }

    /// Сообщает об отмене брони на день смены.
    ///
    /// @param base        база брони
    /// @param room        зал брони
    /// @param booking     отменённая бронь
    /// @param cancellerId тот, кто отменил бронь
    /// @param bot         бот для отправки
    @Override
    public void bookingCancelled(Base base, Room room, Booking booking, long cancellerId, Bot bot) {
        notifyAdmin(base, room, booking, cancellerId, false, bot);
    }

    /// Отправляет уведомление администратору принятой смены.
    ///
    /// @param base    база брони
    /// @param room    зал брони
    /// @param booking бронь
    /// @param actorId создатель или отменивший бронь
    /// @param created true, если бронь создана
    /// @param bot     бот для отправки
    private void notifyAdmin(Base base, Room room, Booking booking, long actorId, boolean created, Bot bot) {
        LocalDate date = booking.start().toLocalDate();
        Shift shift = shiftRepository.findAcceptedByBaseAndDate(base.id(), date).orElse(null);
        if (shift == null || shift.adminId() == actorId) {
            return;
        }
        String text = created ? createdText(base, room, booking) : cancelledText(base, room, booking);
        bot.sendMessage(new Message(text, null, List.of()), shift.adminId());
    }

    /// Формирует сообщение о новой брони.
    ///
    /// @param base    база брони
    /// @param room    зал брони
    /// @param booking созданная бронь
    /// @return текст сообщения
    private String createdText(Base base, Room room, Booking booking) {
        StringBuilder text = new StringBuilder(CREATED).append(NEWLINE).append(bookingLine(base, room, booking))
                .append(NEWLINE).append(CUSTOMER).append(booking.customerName()).append(", ")
                .append(booking.phone()).append('.');
        if (!booking.comment().isEmpty()) {
            text.append(NEWLINE).append(COMMENT).append(booking.comment());
        }
        return text.toString();
    }

    /// Формирует сообщение об отменённой брони.
    ///
    /// @param base    база брони
    /// @param room    зал брони
    /// @param booking отменённая бронь
    /// @return текст сообщения
    private String cancelledText(Base base, Room room, Booking booking) {
        return CANCELLED + NEWLINE + bookingLine(base, room, booking);
    }

    /// Формирует строку с базой, залом и временем брони.
    ///
    /// @param base    база брони
    /// @param room    зал брони
    /// @param booking бронь
    /// @return строка с деталями брони
    private String bookingLine(Base base, Room room, Booking booking) {
        return BASE_OPEN + base.name() + BASE_CLOSE + room.name() + ", "
                + formatter.timeRange(booking.start(), booking.end()) + ".";
    }
}
