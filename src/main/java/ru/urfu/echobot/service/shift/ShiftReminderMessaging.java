package ru.urfu.echobot.service.shift;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import ru.urfu.echobot.model.Base;
import ru.urfu.echobot.model.Booking;
import ru.urfu.echobot.service.Button;
import ru.urfu.echobot.service.booking.RussianDateFormatter;

/// Собирает тексты и клавиатуры напоминаний о сменах.
public final class ShiftReminderMessaging {
    /// Слово «Завтра» в напоминании администратору.
    private static final String TOMORROW = "Завтра";
    /// Слово «Сегодня» в догоняющем напоминании администратору.
    private static final String TODAY = "Сегодня";
    /// Оборот «на завтра» в сообщении об отсутствии броней.
    private static final String TOMORROW_LOWER = "на завтра";
    /// Оборот «на сегодня» в догоняющем сообщении об отсутствии броней.
    private static final String TODAY_LOWER = "на сегодня";
    /// Продолжение напоминания администратору после дня.
    private static final String ADMIN_MIDDLE = " ваша смена на базе «";
    /// Начало строки с рабочим временем.
    private static final String WORK_TIME = "». Рабочее время по броням: ";
    /// Начало сообщения об отсутствии броней.
    private static final String NO_BOOKINGS = "». Броней ";
    /// Окончание сообщения об отсутствии броней.
    private static final String NO_BOOKINGS_END = " пока нет.";
    /// Начало напоминания владельцу.
    private static final String OWNER_PREFIX = "На завтра, ";
    /// Продолжение напоминания владельцу после даты.
    private static final String OWNER_MIDDLE = ", на базе «";
    /// Окончание напоминания владельцу.
    private static final String OWNER_END = "» есть брони, но администратор не назначен.\n"
            + "Назначить администратора?";
    /// Подпись кнопки назначения администратора.
    private static final String ASSIGN_TEXT = "Назначить";
    /// Начало callback назначения другого администратора.
    private static final String REASSIGN_CALLBACK = "shift:reassign:";
    /// Разделитель дня недели и даты.
    private static final String DAY_SEPARATOR = ", ";

    /// Форматер времени.
    private final RussianDateFormatter formatter = new RussianDateFormatter();
    /// Сообщения и клавиатуры смен.
    private final ShiftMessaging messaging = new ShiftMessaging();

    /// Формирует напоминание администратору о смене.
    ///
    /// @param base      база смены
    /// @param shiftDate день смены
    /// @param today     сегодняшний день базы
    /// @param bookings  брони дня смены
    /// @return текст напоминания
    public String adminText(Base base, LocalDate shiftDate, LocalDate today, List<Booking> bookings) {
        boolean catchUp = shiftDate.equals(today);
        String workTime = workingTime(bookings);
        StringBuilder text = new StringBuilder(catchUp ? TODAY : TOMORROW)
                .append(ADMIN_MIDDLE).append(base.name());
        if (workTime == null) {
            text.append(NO_BOOKINGS).append(catchUp ? TODAY_LOWER : TOMORROW_LOWER).append(NO_BOOKINGS_END);
        } else {
            text.append(WORK_TIME).append(workTime).append('.');
        }
        return text.toString();
    }

    /// Формирует напоминание владельцу о дне без администратора.
    ///
    /// @param base база смен
    /// @param date день смены
    /// @return текст напоминания
    public String ownerText(Base base, LocalDate date) {
        String day = messaging.dayAndDate(date).replace(DAY_SEPARATOR, " ");
        return OWNER_PREFIX + day + OWNER_MIDDLE + base.name() + OWNER_END;
    }

    /// Создаёт клавиатуру напоминания владельцу.
    ///
    /// @param base база смен
    /// @param date день смены
    /// @return кнопки назначения и отложения
    public List<List<Button>> ownerKeyboard(Base base, LocalDate date) {
        String reassign = REASSIGN_CALLBACK + base.id() + ":" + date;
        return messaging.choices(messaging.button(ASSIGN_TEXT, reassign),
                messaging.button(ShiftMessaging.LATER_TEXT, ShiftMessaging.LATER_CALLBACK));
    }

    /// Рассчитывает рабочее время по броням дня.
    ///
    /// @param bookings брони дня смены
    /// @return промежуток от первой до последней брони или null, если броней нет
    private String workingTime(List<Booking> bookings) {
        if (bookings.isEmpty()) {
            return null;
        }
        LocalDateTime first = bookings.getFirst().start();
        LocalDateTime last = bookings.getFirst().end();
        for (Booking booking : bookings) {
            if (booking.start().isBefore(first)) {
                first = booking.start();
            }
            if (booking.end().isAfter(last)) {
                last = booking.end();
            }
        }
        return formatter.timeRange(first, last);
    }
}
