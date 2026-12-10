package ru.urfu.echobot.service.shift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.urfu.echobot.bot.Bot;
import ru.urfu.echobot.bot.DummyBot;
import ru.urfu.echobot.model.Base;
import ru.urfu.echobot.model.Booking;
import ru.urfu.echobot.model.OpeningHours;
import ru.urfu.echobot.model.Room;
import ru.urfu.echobot.model.Shift;
import ru.urfu.echobot.model.ShiftStatus;
import ru.urfu.echobot.repository.SqliteBaseRepository;
import ru.urfu.echobot.repository.SqliteBookingRepository;
import ru.urfu.echobot.repository.SqliteDatabase;
import ru.urfu.echobot.repository.SqliteRoomRepository;
import ru.urfu.echobot.repository.SqliteShiftRepository;
import ru.urfu.echobot.service.Button;
import ru.urfu.echobot.service.Message;

/// Проверяет напоминания администраторам и владельцам о завтрашних сменах.
final class ShiftReminderServiceTest {
    /// Владелец основной базы.
    private static final long OWNER = 101;
    /// Владелец второй базы.
    private static final long OTHER_OWNER = 102;
    /// Администратор смены.
    private static final long ADMIN = 201;
    /// День смены.
    private static final LocalDate SHIFT_DATE = LocalDate.of(2026, 10, 20);
    /// Вечер дня перед сменой по Москве.
    private static final String EVENING = "2026-10-19T16:00:00Z";
    /// Утро дня перед сменой по Москве.
    private static final String MORNING = "2026-10-19T11:00:00Z";
    /// Утро дня смены по Москве.
    private static final String SHIFT_MORNING = "2026-10-20T07:00:00Z";
    /// Поздний вечер UTC, когда в Москве уже следующий день.
    private static final String LATE_UTC = "2026-10-19T22:30:00Z";

    @TempDir
    private Path temporaryDirectory;
    private SqliteBaseRepository bases;
    private SqliteBookingRepository bookings;
    private SqliteRoomRepository rooms;
    private SqliteShiftRepository shifts;
    private ShiftReminderService service;
    private DummyBot bot;
    private Base center;
    private Room centerRoom;

    /// Создаёт базу, зал и сервис напоминаний.
    @BeforeEach
    void setUp() {
        SqliteDatabase database = new SqliteDatabase(temporaryDirectory.resolve("bookings.db").toString());
        bases = new SqliteBaseRepository(database);
        bookings = new SqliteBookingRepository(database);
        rooms = new SqliteRoomRepository(database);
        shifts = new SqliteShiftRepository(database);
        service = new ShiftReminderService(bases, bookings, shifts);
        bot = new DummyBot();
        center = bases.save(base("Центр", OWNER));
        centerRoom = rooms.save(new Room(0, center.id(), "Зал 1", false));
    }

    /// Напоминание администратору содержит рабочее время от первой до последней брони.
    @Test
    void administratorGetsWorkingTimeOfShiftDay() {
        acceptedShift(center, ADMIN, SHIFT_DATE);
        bookings.addIfFree(booking(centerRoom.id(), SHIFT_DATE.atTime(12, 0), 1));
        bookings.addIfFree(booking(centerRoom.id(), SHIFT_DATE.atTime(20, 0), 2));

        assertEquals(1, service.sendDueReminders(bot, clock(EVENING)));
        assertEquals("Завтра ваша смена на базе «Центр». Рабочее время по броням: 12:00-22:00.",
                bot.messagesTo(ADMIN).getFirst().text());
    }

    /// Без броней администратор получает сообщение об их отсутствии.
    @Test
    void administratorGetsMessageWhenThereAreNoBookings() {
        acceptedShift(center, ADMIN, SHIFT_DATE);

        assertEquals(1, service.sendDueReminders(bot, clock(EVENING)));
        assertEquals("Завтра ваша смена на базе «Центр». Броней на завтра пока нет.",
                bot.messagesTo(ADMIN).getFirst().text());
    }

    /// До 18:00 напоминание администратору не отправляется.
    @Test
    void administratorReminderIsNotSentBeforeEvening() {
        acceptedShift(center, ADMIN, SHIFT_DATE);

        assertEquals(0, service.sendDueReminders(bot, clock(MORNING)));
        assertTrue(bot.messagesTo(ADMIN).isEmpty());
    }

    /// Повторный вызов не отправляет напоминание второй раз.
    @Test
    void administratorReminderIsSentOnlyOnce() {
        acceptedShift(center, ADMIN, SHIFT_DATE);

        assertEquals(1, service.sendDueReminders(bot, clock(EVENING)));
        assertEquals(0, service.sendDueReminders(bot, clock(EVENING)));
        assertEquals(1, bot.messagesTo(ADMIN).size());
    }

    /// В день смены после перезапуска администратор получает догоняющее напоминание.
    @Test
    void administratorGetsCatchUpReminderOnShiftDay() {
        acceptedShift(center, ADMIN, SHIFT_DATE);

        assertEquals(1, service.sendDueReminders(bot, clock(SHIFT_MORNING)));
        assertEquals("Сегодня ваша смена на базе «Центр». Броней на сегодня пока нет.",
                bot.messagesTo(ADMIN).getFirst().text());
    }

    /// Владелец получает напоминание о завтрашнем дне с бронями без администратора.
    @Test
    void ownerGetsReminderWhenTomorrowHasBookingsAndNoShift() {
        bookings.addIfFree(booking(centerRoom.id(), SHIFT_DATE.atTime(18, 0), 1));

        assertEquals(1, service.sendDueReminders(bot, clock(EVENING)));
        String text = bot.messagesTo(OWNER).getFirst().text();
        assertTrue(text.startsWith("На завтра,"));
        assertTrue(text.contains("на базе «Центр» есть брони, но администратор не назначен."));
        assertTrue(text.contains("Назначить администратора?"));
    }

    /// Предложенная смена считается назначением в процессе и гасит напоминание владельцу.
    @Test
    void ownerDoesNotGetReminderWhenShiftIsOffered() {
        offeredShift(center, ADMIN, SHIFT_DATE);
        bookings.addIfFree(booking(centerRoom.id(), SHIFT_DATE.atTime(18, 0), 1));

        assertEquals(0, service.sendDueReminders(bot, clock(EVENING)));
        assertTrue(bot.messagesTo(OWNER).isEmpty());
    }

    /// Принятая смена гасит напоминание владельцу, но администратор получает своё.
    @Test
    void ownerDoesNotGetReminderWhenShiftIsAccepted() {
        acceptedShift(center, ADMIN, SHIFT_DATE);
        bookings.addIfFree(booking(centerRoom.id(), SHIFT_DATE.atTime(18, 0), 1));

        assertEquals(1, service.sendDueReminders(bot, clock(EVENING)));
        assertTrue(bot.messagesTo(OWNER).isEmpty());
    }

    /// Без броней на завтра владелец не получает напоминание.
    @Test
    void ownerDoesNotGetReminderWithoutBookings() {
        assertEquals(0, service.sendDueReminders(bot, clock(EVENING)));
        assertTrue(bot.messagesTo(OWNER).isEmpty());
    }

    /// Кнопки напоминания владельцу открывают назначение и откладывают его.
    @Test
    void ownerReminderButtonsPointToAssignmentAndLater() {
        bookings.addIfFree(booking(centerRoom.id(), SHIFT_DATE.atTime(18, 0), 1));
        service.sendDueReminders(bot, clock(EVENING));

        Message message = bot.messagesTo(OWNER).getFirst();
        String reassign = callback(message, "Назначить");
        assertEquals("shift:reassign:" + center.id() + ":" + SHIFT_DATE, reassign);
        assertEquals("shift:later", callback(message, "Позже"));
    }

    /// Часовой пояс базы определяет дату: в UTC ещё вечер, а в Москве уже день смены.
    @Test
    void baseTimezoneDecidesWhichReminderTextIsUsed() {
        acceptedShift(center, ADMIN, SHIFT_DATE);

        assertEquals(1, service.sendDueReminders(bot, clock(LATE_UTC)));
        assertTrue(bot.messagesTo(ADMIN).getFirst().text().startsWith("Сегодня ваша смена"));
    }

    /// Ошибка отправки одному владельцу не мешает отправить напоминание остальным.
    @Test
    void failedDeliveryDoesNotStopOtherRecipients() {
        Base north = bases.save(base("Север", OTHER_OWNER));
        Room northRoom = rooms.save(new Room(0, north.id(), "Зал 1", false));
        bookings.addIfFree(booking(centerRoom.id(), SHIFT_DATE.atTime(18, 0), 1));
        bookings.addIfFree(booking(northRoom.id(), SHIFT_DATE.atTime(18, 0), 1));
        FailingBot failingBot = new FailingBot(OWNER);

        assertEquals(1, service.sendDueReminders(failingBot, clock(EVENING)));
        assertEquals(List.of(OTHER_OWNER), failingBot.delivered());
    }

    /// Создаёт базу с ежедневным графиком.
    ///
    /// @param name    название базы
    /// @param ownerId владелец
    /// @return сохранённая база
    private Base base(String name, long ownerId) {
        Map<DayOfWeek, OpeningHours> schedule = new EnumMap<>(DayOfWeek.class);
        for (DayOfWeek day : DayOfWeek.values()) {
            schedule.put(day, new OpeningHours(9, 24));
        }
        return new Base(0, ownerId, name, "Ленина, 1", "Europe/Moscow", 2, "Оборудование", schedule);
    }

    /// Создаёт принятую смену.
    ///
    /// @param base    база смены
    /// @param adminId администратор
    /// @param date    день смены
    private void acceptedShift(Base base, long adminId, LocalDate date) {
        Shift offered = offeredShift(base, adminId, date);
        assertTrue(shifts.accept(offered.id()));
    }

    /// Создаёт предложенную смену.
    ///
    /// @param base    база смены
    /// @param adminId администратор
    /// @param date    день смены
    /// @return сохранённая смена
    private Shift offeredShift(Base base, long adminId, LocalDate date) {
        return shifts.offerIfAvailable(new Shift(0, base.id(), adminId, date, ShiftStatus.OFFERED,
                date.minusDays(1))).orElseThrow();
    }

    /// Создаёт тестовую бронь.
    ///
    /// @param roomId зал
    /// @param start  начало
    /// @param hours  длительность
    /// @return бронь
    private Booking booking(long roomId, LocalDateTime start, int hours) {
        return new Booking(roomId, 42, start, hours, "Анна", "+79991234567", "");
    }

    /// Возвращает фиксированные часы.
    ///
    /// @param instant момент в UTC
    /// @return часы для расчёта дня базы
    private Clock clock(String instant) {
        return Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
    }

    /// Возвращает callback кнопки с указанной подписью.
    ///
    /// @param message сообщение
    /// @param text    подпись кнопки
    /// @return данные кнопки
    private String callback(Message message, String text) {
        return message.keyboard().stream().flatMap(List::stream)
                .filter(button -> text.equals(button.text()))
                .map(Button::data)
                .findFirst()
                .orElseThrow();
    }

    /// Бот, который не может отправить сообщение одному получателю.
    private static final class FailingBot implements Bot {
        /// Получатель, которому отправка не удаётся.
        private final long failingId;
        /// Получатели успешно отправленных сообщений.
        private final List<Long> delivered = new ArrayList<>();

        /// Создаёт бота с недоступным получателем.
        ///
        /// @param failingId идентификатор недоступного получателя
        private FailingBot(long failingId) {
            this.failingId = failingId;
        }

        /// Отправляет сообщение или имитирует ошибку.
        ///
        /// @param msg сообщение
        /// @param id  получатель
        @Override
        public void sendMessage(Message msg, long id) {
            if (id == failingId) {
                throw new IllegalStateException("Получатель недоступен");
            }
            delivered.add(id);
        }

        /// Возвращает получателей успешных отправок.
        ///
        /// @return идентификаторы получателей
        private List<Long> delivered() {
            return List.copyOf(delivered);
        }
    }
}
