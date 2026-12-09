package ru.urfu.echobot.service.shift;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import ru.urfu.echobot.model.Base;
import ru.urfu.echobot.model.Shift;
import ru.urfu.echobot.model.User;
import ru.urfu.echobot.repository.BaseRepository;
import ru.urfu.echobot.repository.ShiftRepository;

/// Строит календарь смен: свободные дни следующей недели и дни без администратора.
public final class ShiftSchedule {
    /// Число дней в неделе.
    private static final int DAYS_PER_WEEK = 7;

    /// Хранилище баз.
    private final BaseRepository baseRepository;
    /// Хранилище смен.
    private final ShiftRepository shiftRepository;
    /// Часы для определения текущего дня баз.
    private final Clock clock;

    /// Создаёт календарь смен.
    ///
    /// @param baseRepository  хранилище баз
    /// @param shiftRepository хранилище смен
    /// @param clock           часы для определения текущего дня
    public ShiftSchedule(BaseRepository baseRepository, ShiftRepository shiftRepository, Clock clock) {
        this.baseRepository = baseRepository;
        this.shiftRepository = shiftRepository;
        this.clock = clock;
    }

    /// Возвращает базы владельца.
    ///
    /// @param ownerId идентификатор владельца
    /// @return базы владельца в порядке добавления
    public List<Base> bases(long ownerId) {
        return baseRepository.findByOwnerId(ownerId);
    }

    /// Возвращает дни следующей недели, на которые ещё не назначен администратор.
    ///
    /// Дни, когда база закрыта, не предлагаются. Уже занятые дни пропускаются,
    /// чтобы повторный запуск назначения не создавал вторую смену.
    ///
    /// @param ownerId идентификатор владельца
    /// @return свободные дни по порядку: сначала все дни первой базы, затем следующей
    public List<ShiftSlot> upcomingSlots(long ownerId) {
        List<ShiftSlot> slots = new ArrayList<>();
        for (Base base : baseRepository.findByOwnerId(ownerId)) {
            LocalDate weekStart = nextWeekStart(today(base));
            for (int offset = 0; offset < DAYS_PER_WEEK; offset++) {
                LocalDate date = weekStart.plusDays(offset);
                if (isOpen(base, date) && shiftRepository.findActiveByBaseAndDate(base.id(), date).isEmpty()) {
                    slots.add(new ShiftSlot(base, date));
                }
            }
        }
        return slots;
    }

    /// Возвращает дни без администратора от сегодняшнего дня до конца следующей недели.
    ///
    /// @param ownerId идентификатор владельца
    /// @return дни без администратора по базам и датам
    public List<ShiftGap> uncovered(long ownerId) {
        List<ShiftGap> gaps = new ArrayList<>();
        for (Base base : baseRepository.findByOwnerId(ownerId)) {
            gaps.addAll(uncovered(base, today(base)));
        }
        return gaps;
    }

    /// Возвращает администраторов, свободных в день смены.
    ///
    /// @param slot   день смены
    /// @param admins все администраторы
    /// @return администраторы без активной смены в этот день
    public List<User> freeAdmins(@NotNull ShiftSlot slot, @NotNull List<User> admins) {
        List<User> free = new ArrayList<>();
        for (User admin : admins) {
            if (shiftRepository.findActiveByAdminAndDate(admin.id(), slot.date()).isEmpty()) {
                free.add(admin);
            }
        }
        return free;
    }

    /// Возвращает сегодняшнюю дату базы.
    ///
    /// @param base база
    /// @return текущая дата в часовом поясе базы
    public LocalDate today(@NotNull Base base) {
        return LocalDate.now(clock.withZone(ZoneId.of(base.timezone())));
    }

    /// Возвращает понедельник следующей недели.
    ///
    /// @param today сегодняшняя дата
    /// @return понедельник следующей недели
    public LocalDate nextWeekStart(@NotNull LocalDate today) {
        return today.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
    }

    /// Возвращает дни без администратора для одной базы.
    ///
    /// @param base  база
    /// @param today сегодняшняя дата базы
    /// @return дни без администратора
    private List<ShiftGap> uncovered(Base base, LocalDate today) {
        LocalDate from = today;
        LocalDate to = nextWeekStart(today).plusDays(DAYS_PER_WEEK - 1L);
        Set<LocalDate> covered = new HashSet<>();
        for (Shift shift : shiftRepository.findActiveBetween(from, to)) {
            if (shift.baseId() == base.id()) {
                covered.add(shift.date());
            }
        }
        List<ShiftGap> gaps = new ArrayList<>();
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            if (isOpen(base, date) && !covered.contains(date)) {
                gaps.add(new ShiftGap(base, date));
            }
        }
        return gaps;
    }

    /// Проверяет, что база работает в указанный день.
    ///
    /// @param base база
    /// @param date день
    /// @return true, если в этот день у базы есть часы работы
    private boolean isOpen(Base base, LocalDate date) {
        return base.hoursOn(date.getDayOfWeek()).isPresent();
    }
}
