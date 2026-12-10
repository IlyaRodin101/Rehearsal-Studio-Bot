package ru.urfu.echobot.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.urfu.echobot.model.Base;
import ru.urfu.echobot.model.OpeningHours;
import ru.urfu.echobot.model.Shift;
import ru.urfu.echobot.model.ShiftStatus;

/// Tests SQLite storage and the one-shift-per-day rules for administrators.
final class SqliteShiftRepositoryTest {
    private static final long OWNER = 101;
    private static final long ADMIN = 201;
    private static final long OTHER_ADMIN = 202;
    private static final LocalDate SHIFT_DATE = LocalDate.of(2026, 10, 19);
    private static final LocalDate OFFER_DATE = LocalDate.of(2026, 10, 12);

    @TempDir
    private Path temporaryDirectory;
    private Path databasePath;
    private SqliteBaseRepository bases;
    private SqliteShiftRepository shifts;
    private Base center;
    private Base north;

    @BeforeEach
    void setUp() {
        databasePath = temporaryDirectory.resolve("bookings.db");
        SqliteDatabase database = new SqliteDatabase(databasePath.toString());
        bases = new SqliteBaseRepository(database);
        shifts = new SqliteShiftRepository(database);
        Map<DayOfWeek, OpeningHours> schedule = new EnumMap<>(DayOfWeek.class);
        schedule.put(DayOfWeek.MONDAY, new OpeningHours(9, 24));
        center = bases.save(new Base(0, OWNER, "Центр", "Ленина, 1", "Europe/Moscow", 2,
                "Оборудование", schedule));
        north = bases.save(new Base(0, OWNER, "Север", "Ленина, 15", "Europe/Moscow", 2,
                "Оборудование", schedule));
    }

    /// Предложение сохраняется и находится всеми основными запросами.
    @Test
    void savesOfferedShiftAndFindsIt() {
        Shift saved = offer(center, ADMIN).orElseThrow();

        assertTrue(saved.id() > 0);
        assertEquals(ShiftStatus.OFFERED, saved.status());
        assertEquals(saved, shifts.findById(saved.id()).orElseThrow());
        assertEquals(List.of(saved), shifts.findOffered());
        assertEquals(List.of(saved), shifts.findOfferedByAdmin(ADMIN));
        assertEquals(saved, shifts.findActiveByBaseAndDate(center.id(), SHIFT_DATE).orElseThrow());
        assertEquals(saved, shifts.findActiveByAdminAndDate(ADMIN, SHIFT_DATE).orElseThrow());
        assertEquals(List.of(saved), shifts.findActiveBetween(SHIFT_DATE, SHIFT_DATE));
    }

    /// На один день базы нельзя предложить второго администратора.
    @Test
    void doesNotOfferSecondShiftForSameBaseAndDate() {
        assertTrue(offer(center, ADMIN).isPresent());
        assertTrue(offer(center, OTHER_ADMIN).isEmpty());
    }

    /// Один администратор не может быть предложен на две базы в один день.
    @Test
    void doesNotOfferSameAdministratorOnDifferentBases() {
        assertTrue(offer(center, ADMIN).isPresent());
        assertTrue(offer(north, ADMIN).isEmpty());
    }

    /// Отклонение освобождает базу и администратора для нового предложения.
    @Test
    void rejectedShiftFreesBaseAndAdministrator() {
        Shift saved = offer(center, ADMIN).orElseThrow();

        assertTrue(shifts.reject(saved.id()));
        assertFalse(shifts.reject(saved.id()));
        assertTrue(shifts.findActiveByBaseAndDate(center.id(), SHIFT_DATE).isEmpty());
        assertTrue(shifts.findActiveByAdminAndDate(ADMIN, SHIFT_DATE).isEmpty());
        assertTrue(offer(center, OTHER_ADMIN).isPresent());
    }

    /// Принятая смена попадает в список дежурств дня и больше не меняется.
    @Test
    void acceptedShiftIsReturnedForShiftDay() {
        Shift saved = offer(center, ADMIN).orElseThrow();

        assertTrue(shifts.accept(saved.id()));
        assertFalse(shifts.accept(saved.id()));
        assertFalse(shifts.reject(saved.id()));
        assertEquals(List.of(saved.withStatus(ShiftStatus.ACCEPTED)),
                shifts.findAcceptedByDate(SHIFT_DATE));
        assertEquals(saved.withStatus(ShiftStatus.ACCEPTED),
                shifts.findAcceptedByBaseAndDate(center.id(), SHIFT_DATE).orElseThrow());
    }

    /// Удаление базы удаляет и её смены.
    @Test
    void deletingBaseRemovesItsShifts() {
        Shift saved = offer(center, ADMIN).orElseThrow();
        offer(north, OTHER_ADMIN);

        assertTrue(bases.deleteByIdAndOwnerId(center.id(), OWNER));
        assertTrue(shifts.findById(saved.id()).isEmpty());
        assertEquals(1, shifts.findActiveBetween(SHIFT_DATE, SHIFT_DATE).size());
    }

    /// Отметка о напоминании администратору ставится только один раз.
    @Test
    void claimAdminReminderIsIdempotent() {
        Shift saved = offer(center, ADMIN).orElseThrow();
        LocalDateTime sentAt = shiftDayEvening();

        assertTrue(shifts.claimAdminReminder(saved.id(), SHIFT_DATE, sentAt));
        assertFalse(shifts.claimAdminReminder(saved.id(), SHIFT_DATE, sentAt.plusHours(1)));
    }

    /// Отметки разных смен и разных дней не конфликтуют.
    @Test
    void adminRemindersOfDifferentShiftsAndDaysAreIndependent() {
        Shift first = offer(center, ADMIN).orElseThrow();
        Shift second = offer(north, OTHER_ADMIN).orElseThrow();

        assertTrue(shifts.claimAdminReminder(first.id(), SHIFT_DATE, shiftDayEvening()));
        assertTrue(shifts.claimAdminReminder(first.id(), SHIFT_DATE.plusDays(1), shiftDayEvening()));
        assertTrue(shifts.claimAdminReminder(second.id(), SHIFT_DATE, shiftDayEvening()));
        assertFalse(shifts.claimAdminReminder(second.id(), SHIFT_DATE, shiftDayEvening()));
    }

    /// Отметка владельцу идемпотентна и не конфликтует с отметкой администратора.
    @Test
    void ownerReminderIsIdempotentAndIndependentFromAdminReminder() {
        Shift saved = offer(center, ADMIN).orElseThrow();

        assertTrue(shifts.claimOwnerReminder(center.id(), SHIFT_DATE, shiftDayEvening()));
        assertFalse(shifts.claimOwnerReminder(center.id(), SHIFT_DATE, shiftDayEvening()));
        assertTrue(shifts.claimAdminReminder(saved.id(), SHIFT_DATE, shiftDayEvening()));
    }

    /// Отметки сохраняются после пересоздания репозитория на том же файле.
    @Test
    void reminderMarksSurviveRepositoryRecreation() {
        Shift saved = offer(center, ADMIN).orElseThrow();
        assertTrue(shifts.claimAdminReminder(saved.id(), SHIFT_DATE, shiftDayEvening()));
        assertTrue(shifts.claimOwnerReminder(center.id(), SHIFT_DATE, shiftDayEvening()));

        SqliteShiftRepository recreated = new SqliteShiftRepository(new SqliteDatabase(databasePath.toString()));

        assertFalse(recreated.claimAdminReminder(saved.id(), SHIFT_DATE, shiftDayEvening()));
        assertFalse(recreated.claimOwnerReminder(center.id(), SHIFT_DATE, shiftDayEvening()));
    }

    /// Возвращает вечер дня перед сменой.
    ///
    /// @return момент отправки напоминания
    private LocalDateTime shiftDayEvening() {
        return SHIFT_DATE.minusDays(1).atTime(19, 0);
    }

    /// Создаёт предложение смены на тестовую дату.
    ///
    /// @param base  база смены
    /// @param admin идентификатор администратора
    /// @return сохранённая смена
    private Optional<Shift> offer(Base base, long admin) {
        return shifts.offerIfAvailable(new Shift(0, base.id(), admin, SHIFT_DATE,
                ShiftStatus.OFFERED, OFFER_DATE));
    }
}
