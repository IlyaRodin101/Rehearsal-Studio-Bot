package ru.urfu.echobot.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import ru.urfu.echobot.model.Booking;

/// Хранилище броней.
public interface BookingRepository {

    /// Добавляет бронь, если зал в это время свободен. Проверка и добавление выполняются как одна
    /// неделимая операция, поэтому из двух одновременных попыток на одно время успешна только одна.
    ///
    /// @param booking новая бронь
    /// @return true, если бронь добавлена; false, если время пересекается с другой бронью
    boolean addIfFree(Booking booking);

    /// Проверяет, пересекается ли промежуток времени с существующими бронями зала.
    ///
    /// @param roomId идентификатор зала
    /// @param start  начало промежутка
    /// @param end    конец промежутка
    /// @return true, если зал в этот промежуток занят хотя бы частично
    boolean hasConflict(long roomId, LocalDateTime start, LocalDateTime end);

    /// Возвращает все брони клиента, в том числе уже прошедшие.
    ///
    /// @param userId идентификатор клиента
    /// @return брони клиента, отсортированные по времени начала
    List<Booking> findByUser(long userId);

    /// Возвращает все брони зала, в том числе уже прошедшие.
    ///
    /// @param roomId идентификатор зала
    /// @return брони зала, отсортированные по времени начала
    List<Booking> findByRoom(long roomId);

    /// Возвращает брони всех залов базы на указанный день по часовому поясу базы.
    ///
    /// @param baseId идентификатор базы
    /// @param date   день в часовом поясе базы
    /// @return брони, отсортированные по времени начала
    List<Booking> findByBaseAndDate(long baseId, LocalDate date);

    /// Ищет бронь зала по точному времени начала.
    ///
    /// @param roomId идентификатор зала
    /// @param start  время начала
    /// @return бронь или пустой результат
    Optional<Booking> findByRoomAndStart(long roomId, LocalDateTime start);

    /// Удаляет бронь зала по точному времени начала без проверки владельца.
    ///
    /// @param roomId идентификатор зала
    /// @param start  время начала
    /// @return true, если удалена ровно одна бронь
    boolean deleteByRoomAndStart(long roomId, LocalDateTime start);

    /// Удаляет бронь клиента, если она относится к указанному залу и времени.
    ///
    /// @param userId клиент, которому принадлежит бронь
    /// @param roomId идентификатор зала
    /// @param start  время начала брони
    /// @return true, если бронь удалена
    boolean deleteByUserAndRoomAndStart(long userId, long roomId, LocalDateTime start);
}
