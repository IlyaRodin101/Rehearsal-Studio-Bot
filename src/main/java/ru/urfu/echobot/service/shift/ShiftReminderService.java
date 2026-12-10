package ru.urfu.echobot.service.shift;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.urfu.echobot.bot.Bot;
import ru.urfu.echobot.model.Base;
import ru.urfu.echobot.model.Shift;
import ru.urfu.echobot.repository.BaseRepository;
import ru.urfu.echobot.repository.BookingRepository;
import ru.urfu.echobot.repository.ShiftRepository;
import ru.urfu.echobot.service.Button;
import ru.urfu.echobot.service.Message;

/// Отправляет напоминания администраторам и владельцам о завтрашних сменах.
public final class ShiftReminderService {
    /// Час, после которого отправляются напоминания за день (по времени базы).
    private static final int REMINDER_HOUR = 18;

    /// Журнал напоминаний.
    private final Logger logger = LoggerFactory.getLogger(ShiftReminderService.class);
    /// Хранилище баз.
    private final BaseRepository bases;
    /// Хранилище броней.
    private final BookingRepository bookings;
    /// Хранилище смен.
    private final ShiftRepository shifts;
    /// Тексты и клавиатуры напоминаний.
    private final ShiftReminderMessaging messaging = new ShiftReminderMessaging();

    /// Создаёт сервис напоминаний.
    ///
    /// @param bases    хранилище баз
    /// @param bookings хранилище броней
    /// @param shifts   хранилище смен
    public ShiftReminderService(BaseRepository bases, BookingRepository bookings, ShiftRepository shifts) {
        this.bases = bases;
        this.bookings = bookings;
        this.shifts = shifts;
    }

    /// Отправляет все напоминания, срок которых наступил.
    ///
    /// @param bot   бот для отправки
    /// @param clock часы для тестов и расчёта дня базы
    /// @return число отправленных напоминаний
    public int sendDueReminders(Bot bot, Clock clock) {
        int sent = 0;
        for (Base base : bases.findAll()) {
            sent += sendAdminReminders(base, bot, clock);
            sent += sendOwnerReminder(base, bot, clock);
        }
        return sent;
    }

    /// Отправляет напоминания администраторам базы.
    ///
    /// @param base  база смен
    /// @param bot   бот для отправки
    /// @param clock часы расчёта дня
    /// @return число отправленных напоминаний
    private int sendAdminReminders(Base base, Bot bot, Clock clock) {
        LocalDateTime now = localNow(base, clock);
        LocalDate today = now.toLocalDate();
        int sent = 0;
        for (LocalDate date : List.of(today, today.plusDays(1))) {
            for (Shift shift : shifts.findAcceptedByDate(date)) {
                if (shift.baseId() == base.id() && isAdminDue(shift, today, now)
                        && shifts.claimAdminReminder(shift.id(), shift.date(), now)
                        && send(bot, shift.adminId(), adminText(base, shift.date(), today), List.of())) {
                    sent++;
                }
            }
        }
        return sent;
    }

    /// Проверяет, наступил ли срок напоминания администратору.
    ///
    /// @param shift смена администратора
    /// @param today сегодняшний день базы
    /// @param now   текущее время базы
    /// @return true, если напоминание пора отправить
    private boolean isAdminDue(Shift shift, LocalDate today, LocalDateTime now) {
        if (today.equals(shift.date())) {
            return true;
        }
        return today.equals(shift.date().minusDays(1))
                && !now.toLocalTime().isBefore(LocalTime.of(REMINDER_HOUR, 0));
    }

    /// Формирует напоминание администратору о смене.
    ///
    /// @param base      база смены
    /// @param shiftDate день смены
    /// @param today     сегодняшний день базы
    /// @return текст напоминания
    private String adminText(Base base, LocalDate shiftDate, LocalDate today) {
        return messaging.adminText(base, shiftDate, today, bookings.findByBaseAndDate(base.id(), shiftDate));
    }

    /// Отправляет напоминание владельцу о дне с бронями без администратора.
    ///
    /// @param base  база смен
    /// @param bot   бот для отправки
    /// @param clock часы расчёта дня
    /// @return число отправленных напоминаний
    private int sendOwnerReminder(Base base, Bot bot, Clock clock) {
        LocalDateTime now = localNow(base, clock);
        LocalDate tomorrow = now.toLocalDate().plusDays(1);
        if (now.toLocalTime().isBefore(LocalTime.of(REMINDER_HOUR, 0))
                || bookings.findByBaseAndDate(base.id(), tomorrow).isEmpty()
                || !shifts.findActiveByBaseAndDate(base.id(), tomorrow).isEmpty()
                || !shifts.claimOwnerReminder(base.id(), tomorrow, now)) {
            return 0;
        }
        return send(bot, base.ownerId(), messaging.ownerText(base, tomorrow),
                messaging.ownerKeyboard(base, tomorrow)) ? 1 : 0;
    }

    /// Возвращает текущее время в часовом поясе базы.
    ///
    /// @param base  база смен
    /// @param clock часы расчёта
    /// @return локальное время базы
    private LocalDateTime localNow(Base base, Clock clock) {
        return LocalDateTime.now(clock.withZone(ZoneId.of(base.timezone())));
    }

    /// Отправляет сообщение, не прерывая обработку остальных получателей.
    ///
    /// @param bot      бот для отправки
    /// @param chatId   идентификатор получателя
    /// @param text     текст сообщения
    /// @param keyboard клавиатура сообщения
    /// @return true, если сообщение отправлено
    private boolean send(Bot bot, long chatId, String text, List<List<Button>> keyboard) {
        try {
            bot.sendMessage(new Message(text, null, keyboard), chatId);
            return true;
        } catch (RuntimeException exception) {
            logger.warn("Не удалось отправить напоминание о смене", exception);
            return false;
        }
    }
}
