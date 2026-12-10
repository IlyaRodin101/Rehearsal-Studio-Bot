package ru.urfu.echobot.service.shift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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

/// Проверяет уведомления администратора смены о бронях её дня.
final class ShiftBookingNotifierTest {
    /// Владелец тестовых баз.
    private static final long OWNER = 101;
    /// Администратор смены.
    private static final long ADMIN = 201;
    /// Клиент, создающий и отменяющий брони.
    private static final long CLIENT = 42;
    /// День смены.
    private static final LocalDate SHIFT_DATE = LocalDate.of(2026, 10, 19);

    @TempDir
    private Path temporaryDirectory;
    private SqliteBaseRepository bases;
    private SqliteRoomRepository rooms;
    private SqliteShiftRepository shifts;
    private ShiftBookingNotifier notifier;
    private DummyBot bot;
    private Base center;
    private Base north;
    private Room centerRoom;
    private Room northRoom;

    /// Создаёт базы, залы, репозитории и уведомитель.
    @BeforeEach
    void setUp() {
        SqliteDatabase database = new SqliteDatabase(temporaryDirectory.resolve("bookings.db").toString());
        bases = new SqliteBaseRepository(database);
        rooms = new SqliteRoomRepository(database);
        shifts = new SqliteShiftRepository(database);
        notifier = new ShiftBookingNotifierService(shifts);
        bot = new DummyBot();
        Map<DayOfWeek, OpeningHours> schedule = new EnumMap<>(DayOfWeek.class);
        for (DayOfWeek day : DayOfWeek.values()) {
            schedule.put(day, new OpeningHours(9, 24));
        }
        center = bases.save(new Base(0, OWNER, "Центр", "Ленина, 1", "Europe/Moscow", 2,
                "Оборудование", schedule));
        north = bases.save(new Base(0, OWNER, "Север", "Ленина, 15", "Europe/Moscow", 2,
                "Оборудование", schedule));
        centerRoom = rooms.save(new Room(0, center.id(), "Зал 2", false));
        northRoom = rooms.save(new Room(0, north.id(), "Зал 1", false));
    }

    /// Новая бронь приходит администратору с базой, залом, временем и клиентом.
    @Test
    void createdBookingIsSentToShiftAdministrator() {
        acceptedShift(center, ADMIN, SHIFT_DATE);
        Booking booking = booking(centerRoom.id(), CLIENT, SHIFT_DATE.atTime(20, 0), 2,
                "Запись: барабаны и бас, 8 дорожек.");

        notifier.bookingCreated(center, centerRoom, booking, bot);

        assertEquals(1, bot.messagesTo(ADMIN).size());
        String text = bot.messagesTo(ADMIN).getFirst().text();
        assertEquals("Новая бронь на сегодня:\n"
                + "База «Центр», Зал 2, 20:00-22:00.\n"
                + "Клиент: Анна, +79991234567.\n"
                + "Комментарий: Запись: барабаны и бас, 8 дорожек.", text);
    }

    /// Без принятой смены уведомление не отправляется.
    @Test
    void createdBookingWithoutAcceptedShiftIsIgnored() {
        offeredShift(center, ADMIN, SHIFT_DATE);
        Booking booking = booking(centerRoom.id(), CLIENT, SHIFT_DATE.atTime(20, 0), 2, "");

        notifier.bookingCreated(center, centerRoom, booking, bot);

        assertEquals(0, bot.sentCount());
    }

    /// Бронь, созданная самим администратором, не дублируется ему.
    @Test
    void bookingCreatedByAdministratorIsNotSentBack() {
        acceptedShift(center, ADMIN, SHIFT_DATE);
        Booking booking = booking(centerRoom.id(), ADMIN, SHIFT_DATE.atTime(20, 0), 2, "");

        notifier.bookingCreated(center, centerRoom, booking, bot);

        assertEquals(0, bot.messagesTo(ADMIN).size());
    }

    /// Отмена брони отправляет администратору сообщение об отмене.
    @Test
    void cancelledBookingIsSentToShiftAdministrator() {
        acceptedShift(center, ADMIN, SHIFT_DATE);
        Booking booking = booking(centerRoom.id(), CLIENT, SHIFT_DATE.atTime(18, 0), 2, "");

        notifier.bookingCancelled(center, centerRoom, booking, CLIENT, bot);

        assertEquals(1, bot.messagesTo(ADMIN).size());
        assertEquals("Отменена бронь на сегодня:\n"
                + "База «Центр», Зал 2, 18:00-20:00.", bot.messagesTo(ADMIN).getFirst().text());
    }

    /// Отмена брони самим администратором не уведомляет его.
    @Test
    void cancellationByAdministratorIsNotSentBack() {
        acceptedShift(center, ADMIN, SHIFT_DATE);
        Booking booking = booking(centerRoom.id(), CLIENT, SHIFT_DATE.atTime(18, 0), 2, "");

        notifier.bookingCancelled(center, centerRoom, booking, ADMIN, bot);

        assertEquals(0, bot.messagesTo(ADMIN).size());
    }

    /// Отмена брони другого дня или другой базы не уведомляет администратора.
    @Test
    void cancellationOnAnotherDayOrBaseIsIgnored() {
        acceptedShift(center, ADMIN, SHIFT_DATE);
        Booking otherDay = booking(centerRoom.id(), CLIENT, SHIFT_DATE.plusDays(1).atTime(18, 0), 2, "");
        Booking otherBase = booking(northRoom.id(), CLIENT, SHIFT_DATE.atTime(18, 0), 2, "");

        notifier.bookingCancelled(center, centerRoom, otherDay, CLIENT, bot);
        notifier.bookingCancelled(north, northRoom, otherBase, CLIENT, bot);

        assertEquals(0, bot.messagesTo(ADMIN).size());
    }

    /// Создаёт принятую смену базы.
    ///
    /// @param base    база смены
    /// @param adminId администратор
    /// @param date    день смены
    private void acceptedShift(Base base, long adminId, LocalDate date) {
        Shift offered = offeredShift(base, adminId, date);
        assertTrue(shifts.accept(offered.id()));
    }

    /// Создаёт предложенную смену базы.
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
    /// @param roomId  зал
    /// @param userId  клиент
    /// @param start   начало
    /// @param hours   длительность
    /// @param comment комментарий
    /// @return бронь
    private Booking booking(long roomId, long userId, LocalDateTime start, int hours, String comment) {
        return new Booking(roomId, userId, start, hours, "Анна", "+79991234567", comment);
    }
}
