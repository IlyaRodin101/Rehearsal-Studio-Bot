package ru.urfu.echobot.service.shift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
import ru.urfu.echobot.model.UserRole;
import ru.urfu.echobot.repository.SqliteBaseRepository;
import ru.urfu.echobot.repository.SqliteDatabase;
import ru.urfu.echobot.repository.SqliteShiftRepository;
import ru.urfu.echobot.repository.SqliteUserRepository;
import ru.urfu.echobot.service.Button;

/// Tests owner assignment, administrator responses and automatic rejection of shifts.
final class ShiftManagementServiceTest {
    private static final long OWNER = 101;
    private static final long ANNA = 201;
    private static final long OLEG = 202;
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 15);
    private static final LocalDate MONDAY = LocalDate.of(2026, 10, 19);
    private static final LocalDate TUESDAY = LocalDate.of(2026, 10, 20);

    @TempDir
    private Path temporaryDirectory;
    private SqliteBaseRepository bases;
    private SqliteShiftRepository shifts;
    private SqliteUserRepository users;
    private ShiftManagementService service;
    private DummyBot bot;
    private Base center;
    private Base north;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-10-15T08:00:00Z"), ZoneOffset.UTC);
        SqliteDatabase database = new SqliteDatabase(temporaryDirectory.resolve("bookings.db").toString());
        bases = new SqliteBaseRepository(database);
        shifts = new SqliteShiftRepository(database);
        users = new SqliteUserRepository(database);
        users.syncOwners(Set.of(OWNER));
        users.remember(ANNA, "anna");
        users.assignRole(ANNA, UserRole.ADMIN);
        users.remember(OLEG, "oleg");
        users.assignRole(OLEG, UserRole.ADMIN);
        Map<DayOfWeek, OpeningHours> schedule = new EnumMap<>(DayOfWeek.class);
        for (DayOfWeek day : DayOfWeek.values()) {
            schedule.put(day, new OpeningHours(9, 24));
        }
        center = bases.save(new Base(0, OWNER, "Центр", "Ленина, 1", "Europe/Moscow", 2,
                "Оборудование", schedule));
        north = bases.save(new Base(0, OWNER, "Север", "Ленина, 15", "Europe/Moscow", 2,
                "Оборудование", schedule));
        service = new ShiftManagementService(bases, shifts, users, clock);
        bot = new DummyBot();
    }

    /// Владелец видит меню смен с назначением и списком свободных дней.
    @Test
    void ownerSeesShiftMenu() {
        press(OWNER, "shift:menu");

        assertTrue(lastText().startsWith("Смены:"));
        assertTrue(lastButtons().containsAll(List.of("Назначить смены", "Дни без администратора", "Назад")));
    }

    /// Назначение идёт по дням следующей недели и отправляет предложение администратору.
    @Test
    void ownerAssignsShiftAndAdministratorGetsOffer() {
        press(OWNER, "shift:assign");

        assertEquals("База «Центр». Назначьте администратора на Пн, 19 окт:", lastText());
        assertTrue(lastButtons().containsAll(List.of("@anna", "@oleg", "Пропустить")));

        press(OWNER, "shift:pick:" + ANNA);

        assertEquals("База «Центр». Назначьте администратора на Вт, 20 окт:", lastText());
        assertEquals("Вам предложена смена: база «Центр», Пн, 19 окт",
                lastTextTo(ANNA));
        Shift offered = shifts.findOffered().getFirst();
        assertEquals(ANNA, offered.adminId());
        assertEquals(ShiftStatus.OFFERED, offered.status());
        assertEquals(List.of("Принять", "Отклонить"), buttonTextsTo(ANNA));
    }

    /// Принятая смена уведомляет владельца.
    @Test
    void administratorAcceptsShiftAndOwnerIsNotified() {
        Shift offered = offer(center, ANNA, MONDAY, TODAY);

        press(ANNA, "shift:accept:" + offered.id());

        assertEquals(ShiftStatus.ACCEPTED, shifts.findById(offered.id()).orElseThrow().status());
        assertEquals("Смена принята, владелец уведомлён.", lastTextTo(ANNA));
        assertEquals("Смена «Центр», Пн, 19 окт принята администратором @anna.", lastTextTo(OWNER));
    }

    /// После ответа администратор получает следующее предложение смены.
    @Test
    void administratorGetsNextOfferAfterAccepting() {
        Shift first = offer(center, ANNA, MONDAY, TODAY);
        offer(north, ANNA, TUESDAY, TODAY);

        press(ANNA, "shift:accept:" + first.id());

        assertEquals("Следующая: база «Север», Вт, 20 окт", lastTextTo(ANNA));
        assertEquals(List.of("Принять", "Отклонить"), buttonTextsTo(ANNA));
    }

    /// Отклонение уведомляет владельца и позволяет назначить другого администратора.
    @Test
    void administratorRejectsShiftAndOwnerCanReassign() {
        Shift offered = offer(center, ANNA, MONDAY, TODAY);

        press(ANNA, "shift:reject:" + offered.id());

        assertEquals(ShiftStatus.REJECTED, shifts.findById(offered.id()).orElseThrow().status());
        assertTrue(lastTextTo(OWNER).contains("Смена «Центр», Пн, 19 окт отклонена администратором @anna."));
        String reassign = callbackTo(OWNER, "Назначить другого");
        assertTrue(reassign.startsWith("shift:reassign:" + center.id() + ":"));

        press(OWNER, reassign);
        assertTrue(lastButtons().containsAll(List.of("@anna", "@oleg", "Пропустить")));
        press(OWNER, "shift:pick:" + OLEG);

        Shift replacement = shifts.findOffered().getFirst();
        assertEquals(OLEG, replacement.adminId());
        assertEquals(MONDAY, replacement.date());
    }

    /// Список дней без администратора показывает свободные дни базы.
    @Test
    void uncoveredListShowsDaysWithoutAdministrator() {
        press(OWNER, "shift:uncovered");

        assertTrue(lastText().contains("Остались дни без администратора"));
        assertTrue(lastText().contains("База «Центр»:"), lastText());
        assertTrue(lastText().contains("Пн, 19 окт"), lastText());
        assertTrue(lastButtons().containsAll(List.of("Назначить смены", "Назад")));
    }

    /// Администратор, занятый на другой базе, не предлагается на этот день.
    @Test
    void busyAdministratorIsNotOfferedForAnotherBase() {
        offer(north, ANNA, TUESDAY, TODAY);

        press(OWNER, "shift:reassign:" + center.id() + ":" + TUESDAY);

        assertTrue(lastButtons().contains("@oleg"));
        assertFalse(lastButtons().contains("@anna"));
    }

    /// Молчание администратора в день предложения автоматически отклоняет смену.
    @Test
    void unansweredOfferIsAutomaticallyRejected() {
        Shift offered = offer(center, ANNA, MONDAY, TODAY.minusDays(1));

        assertEquals(1, service.expireOffers(bot));

        assertEquals(ShiftStatus.REJECTED, shifts.findById(offered.id()).orElseThrow().status());
        assertTrue(lastTextTo(OWNER).contains(
                "Нет ответа от администратора @anna на смену «Центр», Пн, 19 окт. Смена автоматически отклонена."));
        assertTrue(buttonTextsTo(OWNER).contains("Назначить другого"));
    }

    /// Принятые смены не отклоняются автоматически.
    @Test
    void acceptedShiftDoesNotExpire() {
        Shift offered = offer(center, ANNA, MONDAY, TODAY.minusDays(1));
        assertTrue(shifts.accept(offered.id()));

        assertEquals(0, service.expireOffers(bot));
        assertEquals(ShiftStatus.ACCEPTED, shifts.findById(offered.id()).orElseThrow().status());
    }

    /// Администратор не управляет назначением смен.
    @Test
    void administratorCannotAssignShifts() {
        press(ANNA, "shift:assign");

        assertEquals(ShiftMessaging.UNAVAILABLE, lastText());
    }

    /// Чужое предложение нельзя принять.
    @Test
    void administratorCannotAnswerAnotherAdministratorsOffer() {
        Shift offered = offer(center, ANNA, MONDAY, TODAY);

        press(OLEG, "shift:accept:" + offered.id());

        assertEquals("Предложение смены не найдено.", lastTextTo(OLEG));
        assertEquals(ShiftStatus.OFFERED, shifts.findById(offered.id()).orElseThrow().status());
    }

    /// Назначенная и принятая смена получает уведомления о брони и её отмене.
    @Test
    void acceptedShiftReceivesBookingAndCancellation() {
        press(OWNER, "shift:assign");
        press(OWNER, "shift:pick:" + ANNA);
        Shift offered = shifts.findOffered().getFirst();
        press(ANNA, "shift:accept:" + offered.id());
        Shift accepted = shifts.findById(offered.id()).orElseThrow();
        Room room = new Room(1, center.id(), "Зал 1", false);
        Booking booking = new Booking(room.id(), 42, accepted.date().atTime(18, 0), 2,
                "Анна", "+79991234567", "");
        ShiftBookingNotifier notifier = new ShiftBookingNotifierService(shifts);

        notifier.bookingCreated(center, room, booking, bot);
        assertTrue(lastTextTo(ANNA).startsWith("Новая бронь на сегодня:"));

        notifier.bookingCancelled(center, room, booking, 42, bot);
        assertTrue(lastTextTo(ANNA).startsWith("Отменена бронь на сегодня:"));
    }

    /// Создаёт предложение смены напрямую в хранилище.
    ///
    /// @param base       база смены
    /// @param adminId    идентификатор администратора
    /// @param date       день смены
    /// @param offeredOn  день предложения
    /// @return сохранённая смена
    private Shift offer(Base base, long adminId, LocalDate date, LocalDate offeredOn) {
        Optional<Shift> saved = shifts.offerIfAvailable(new Shift(0, base.id(), adminId, date,
                ShiftStatus.OFFERED, offeredOn));
        return saved.orElseThrow();
    }

    /// Нажимает кнопку от имени пользователя.
    ///
    /// @param userId идентификатор пользователя
    /// @param data   данные кнопки
    private void press(long userId, String data) {
        service.handleCallback(userId, data.split(":"), bot);
    }

    /// Возвращает текст последнего сообщения.
    ///
    /// @return текст сообщения
    private String lastText() {
        return bot.lastMessage().text();
    }

    /// Возвращает подписи кнопок последнего сообщения.
    ///
    /// @return подписи кнопок
    private List<String> lastButtons() {
        return bot.lastMessage().keyboard().stream().flatMap(List::stream).map(Button::text).toList();
    }

    /// Возвращает текст последнего сообщения пользователю.
    ///
    /// @param userId идентификатор пользователя
    /// @return текст сообщения
    private String lastTextTo(long userId) {
        return bot.messagesTo(userId).getLast().text();
    }

    /// Возвращает подписи кнопок последнего сообщения пользователю.
    ///
    /// @param userId идентификатор пользователя
    /// @return подписи кнопок
    private List<String> buttonTextsTo(long userId) {
        return bot.messagesTo(userId).getLast().keyboard().stream()
                .flatMap(List::stream).map(Button::text).toList();
    }

    /// Возвращает callback кнопки последнего сообщения пользователю.
    ///
    /// @param userId идентификатор пользователя
    /// @param text   подпись кнопки
    /// @return данные кнопки
    private String callbackTo(long userId, String text) {
        return bot.messagesTo(userId).getLast().keyboard().stream()
                .flatMap(List::stream)
                .filter(button -> text.equals(button.text()))
                .map(Button::data)
                .findFirst()
                .orElseThrow();
    }
}
