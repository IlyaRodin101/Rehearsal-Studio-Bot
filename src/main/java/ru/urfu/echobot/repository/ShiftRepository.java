package ru.urfu.echobot.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import ru.urfu.echobot.model.Shift;

/// Хранилище смен администраторов.
public interface ShiftRepository {

    /// Предлагает смену, если база и администратор свободны в этот день.
    ///
    /// Проверка и добавление выполняются как одна неделимая операция, поэтому
    /// одновременные попытки занять один и тот же день не создают две активные смены.
    ///
    /// @param shift новое предложение смены
    /// @return сохранённая смена или пустой результат, если день уже занят
    Optional<Shift> offerIfAvailable(Shift shift);

    /// Ищет смену по идентификатору.
    ///
    /// @param shiftId идентификатор смены
    /// @return найденная смена или пустой результат
    Optional<Shift> findById(long shiftId);

    /// Возвращает все предложения, ожидающие ответа администратора.
    ///
    /// @return предложения смен, отсортированные по дате
    List<Shift> findOffered();

    /// Возвращает ожидающие ответа предложения администратора.
    ///
    /// @param adminId идентификатор администратора
    /// @return предложения администратора, отсортированные по дате
    List<Shift> findOfferedByAdmin(long adminId);

    /// Ищет активную смену администратора в указанный день.
    ///
    /// @param adminId идентификатор администратора
    /// @param date    день смены
    /// @return активная смена или пустой результат
    Optional<Shift> findActiveByAdminAndDate(long adminId, LocalDate date);

    /// Ищет активную смену базы в указанный день.
    ///
    /// @param baseId идентификатор базы
    /// @param date   день смены
    /// @return активная смена или пустой результат
    Optional<Shift> findActiveByBaseAndDate(long baseId, LocalDate date);

    /// Ищет принятую смену базы в указанный день.
    ///
    /// @param baseId идентификатор базы
    /// @param date   день смены
    /// @return принятая смена или пустой результат
    Optional<Shift> findAcceptedByBaseAndDate(long baseId, LocalDate date);

    /// Возвращает принятые смены указанного дня.
    ///
    /// @param date день смены
    /// @return принятые смены, отсортированные по базе
    List<Shift> findAcceptedByDate(LocalDate date);

    /// Возвращает активные смены за указанный промежуток дней.
    ///
    /// @param from первый день промежутка включительно
    /// @param to   последний день промежутка включительно
    /// @return активные смены, отсортированные по дате и базе
    List<Shift> findActiveBetween(LocalDate from, LocalDate to);

    /// Принимает ожидающую смену.
    ///
    /// @param shiftId идентификатор смены
    /// @return true, если смена была в состоянии предложения и принята
    boolean accept(long shiftId);

    /// Отклоняет ожидающую смену.
    ///
    /// @param shiftId идентификатор смены
    /// @return true, если смена была в состоянии предложения и отклонена
    boolean reject(long shiftId);

    /// Атомарно занимает право отправить напоминание администратору.
    ///
    /// @param shiftId идентификатор смены
    /// @param date    день смены
    /// @param sentAt  момент отправки
    /// @return true, если напоминание ещё не отправлялось и отметка создана
    boolean claimAdminReminder(long shiftId, LocalDate date, LocalDateTime sentAt);

    /// Атомарно занимает право отправить напоминание владельцу.
    ///
    /// @param baseId идентификатор базы
    /// @param date   день смены
    /// @param sentAt момент отправки
    /// @return true, если напоминание ещё не отправлялось и отметка создана
    boolean claimOwnerReminder(long baseId, LocalDate date, LocalDateTime sentAt);
}
