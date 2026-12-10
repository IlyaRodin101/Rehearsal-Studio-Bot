package ru.urfu.echobot.repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import ru.urfu.echobot.model.Shift;
import ru.urfu.echobot.model.ShiftStatus;

/// Хранит смены администраторов в SQLite.
public final class SqliteShiftRepository implements ShiftRepository {
    /// Начало запроса выборки смен.
    private static final String SELECT_SHIFTS =
            "SELECT id,base_id,admin_id,shift_date,status,offered_on FROM shifts";
    /// Условие выбора только незавершённых смен.
    private static final String ACTIVE_CONDITION = " AND status<>?";
    /// Сортировка предложений по дате.
    private static final String ORDER_BY_DATE = " ORDER BY shift_date,id";
    /// Выбор первой подходящей смены.
    private static final String FIRST_MATCH = " ORDER BY id LIMIT 1";
    /// Запрос обновления состояния предложения.
    private static final String UPDATE_STATUS = "UPDATE shifts SET status=? WHERE id=? AND status=?";
    /// Колонка базы в проверке занятости.
    private static final String BASE_COLUMN = "base_id";
    /// Колонка администратора в проверке занятости.
    private static final String ADMIN_COLUMN = "admin_id";
    /// Позиция единственного параметра в простых запросах.
    private static final int SINGLE_PARAMETER = 1;
    /// Позиция второго параметра.
    private static final int SECOND_PARAMETER = 2;
    /// Позиция третьего параметра.
    private static final int THIRD_PARAMETER = 3;
    /// Позиция четвёртого параметра.
    private static final int FOURTH_PARAMETER = 4;
    /// Позиция пятого параметра.
    private static final int FIFTH_PARAMETER = 5;
    /// Вид отметки о напоминании администратору.
    private static final String ADMIN_REMINDER = "ADMIN_DAY_BEFORE";
    /// Вид отметки о напоминании владельцу.
    private static final String OWNER_REMINDER = "OWNER_UNASSIGNED";
    /// Запрос отметки об отправленном напоминании.
    private static final String CLAIM_REMINDER = "INSERT OR IGNORE INTO shift_notifications"
            + "(kind,reference_id,shift_date,sent_at) VALUES(?,?,?,?)";

    /// База данных, через которую выполняются запросы.
    private final SqliteDatabase database;

    /// Создаёт хранилище смен.
    ///
    /// @param database база данных SQLite
    public SqliteShiftRepository(SqliteDatabase database) {
        this.database = database;
    }

    /// Предлагает смену, если база и администратор свободны в этот день.
    ///
    /// @param shift новое предложение смены
    /// @return сохранённая смена или пустой результат, если день уже занят
    @Override
    public Optional<Shift> offerIfAvailable(Shift shift) {
        try (Connection connection = database.open();
             SqliteTransaction transaction = new SqliteTransaction(connection)) {
            transaction.beginImmediate();
            if (isBusy(connection, BASE_COLUMN, shift.baseId(), shift.date())
                    || isBusy(connection, ADMIN_COLUMN, shift.adminId(), shift.date())) {
                transaction.rollback();
                return Optional.empty();
            }
            long shiftId = insert(connection, shift);
            transaction.commit();
            return Optional.of(new Shift(shiftId, shift.baseId(), shift.adminId(), shift.date(),
                    shift.status(), shift.offeredOn()));
        } catch (SQLException exception) {
            throw new IllegalStateException("Не удалось предложить смену", exception);
        }
    }

    /// Ищет смену по идентификатору.
    ///
    /// @param shiftId идентификатор смены
    /// @return найденная смена или пустой результат
    @Override
    public Optional<Shift> findById(long shiftId) {
        return query(SELECT_SHIFTS + " WHERE id=?", shiftId).stream().findFirst();
    }

    /// Возвращает все предложения, ожидающие ответа администратора.
    ///
    /// @return предложения смен, отсортированные по дате
    @Override
    public List<Shift> findOffered() {
        return query(SELECT_SHIFTS + " WHERE status=?" + ORDER_BY_DATE, ShiftStatus.OFFERED.name());
    }

    /// Возвращает ожидающие ответа предложения администратора.
    ///
    /// @param adminId идентификатор администратора
    /// @return предложения администратора, отсортированные по дате
    @Override
    public List<Shift> findOfferedByAdmin(long adminId) {
        return query(SELECT_SHIFTS + " WHERE admin_id=? AND status=?" + ORDER_BY_DATE,
                adminId, ShiftStatus.OFFERED.name());
    }

    /// Ищет активную смену администратора в указанный день.
    ///
    /// @param adminId идентификатор администратора
    /// @param date    день смены
    /// @return активная смена или пустой результат
    @Override
    public Optional<Shift> findActiveByAdminAndDate(long adminId, LocalDate date) {
        return query(SELECT_SHIFTS + " WHERE admin_id=? AND shift_date=?" + ACTIVE_CONDITION
                + FIRST_MATCH, adminId, date.toString(), ShiftStatus.REJECTED.name())
                .stream().findFirst();
    }

    /// Ищет активную смену базы в указанный день.
    ///
    /// @param baseId идентификатор базы
    /// @param date   день смены
    /// @return активная смена или пустой результат
    @Override
    public Optional<Shift> findActiveByBaseAndDate(long baseId, LocalDate date) {
        return query(SELECT_SHIFTS + " WHERE base_id=? AND shift_date=?" + ACTIVE_CONDITION
                + FIRST_MATCH, baseId, date.toString(), ShiftStatus.REJECTED.name())
                .stream().findFirst();
    }

    /// Ищет принятую смену базы в указанный день.
    ///
    /// @param baseId идентификатор базы
    /// @param date   день смены
    /// @return принятая смена или пустой результат
    @Override
    public Optional<Shift> findAcceptedByBaseAndDate(long baseId, LocalDate date) {
        return query(SELECT_SHIFTS + " WHERE base_id=? AND shift_date=? AND status=?" + FIRST_MATCH,
                baseId, date.toString(), ShiftStatus.ACCEPTED.name()).stream().findFirst();
    }

    /// Возвращает принятые смены указанного дня.
    ///
    /// @param date день смены
    /// @return принятые смены, отсортированные по базе
    @Override
    public List<Shift> findAcceptedByDate(LocalDate date) {
        return query(SELECT_SHIFTS + " WHERE shift_date=? AND status=? ORDER BY base_id,id",
                date.toString(), ShiftStatus.ACCEPTED.name());
    }

    /// Возвращает активные смены за указанный промежуток дней.
    ///
    /// @param from первый день промежутка включительно
    /// @param to   последний день промежутка включительно
    /// @return активные смены, отсортированные по дате и базе
    @Override
    public List<Shift> findActiveBetween(LocalDate from, LocalDate to) {
        return query(SELECT_SHIFTS + " WHERE shift_date>=? AND shift_date<=? AND status<>?"
                + " ORDER BY shift_date,base_id,id", from.toString(), to.toString(),
                ShiftStatus.REJECTED.name());
    }

    /// Принимает ожидающую смену.
    ///
    /// @param shiftId идентификатор смены
    /// @return true, если смена была в состоянии предложения и принята
    @Override
    public boolean accept(long shiftId) {
        return updateStatus(shiftId, ShiftStatus.ACCEPTED);
    }

    /// Отклоняет ожидающую смену.
    ///
    /// @param shiftId идентификатор смены
    /// @return true, если смена была в состоянии предложения и отклонена
    @Override
    public boolean reject(long shiftId) {
        return updateStatus(shiftId, ShiftStatus.REJECTED);
    }

    /// Атомарно занимает право отправить напоминание администратору.
    ///
    /// @param shiftId идентификатор смены
    /// @param date    день смены
    /// @param sentAt  момент отправки
    /// @return true, если напоминание ещё не отправлялось и отметка создана
    @Override
    public boolean claimAdminReminder(long shiftId, LocalDate date, LocalDateTime sentAt) {
        return claim(ADMIN_REMINDER, shiftId, date, sentAt);
    }

    /// Атомарно занимает право отправить напоминание владельцу.
    ///
    /// @param baseId идентификатор базы
    /// @param date   день смены
    /// @param sentAt момент отправки
    /// @return true, если напоминание ещё не отправлялось и отметка создана
    @Override
    public boolean claimOwnerReminder(long baseId, LocalDate date, LocalDateTime sentAt) {
        return claim(OWNER_REMINDER, baseId, date, sentAt);
    }

    /// Вставляет отметку об отправке напоминания, если такой ещё нет.
    ///
    /// @param kind        вид напоминания
    /// @param referenceId идентификатор смены или базы
    /// @param date        день смены
    /// @param sentAt      момент отправки
    /// @return true, если отметка создана
    private boolean claim(String kind, long referenceId, LocalDate date, LocalDateTime sentAt) {
        try (Connection connection = database.open();
             PreparedStatement statement = connection.prepareStatement(CLAIM_REMINDER)) {
            statement.setString(SINGLE_PARAMETER, kind);
            statement.setLong(SECOND_PARAMETER, referenceId);
            statement.setString(THIRD_PARAMETER, date.toString());
            statement.setString(FOURTH_PARAMETER, sentAt.toString());
            return statement.executeUpdate() == 1;
        } catch (SQLException exception) {
            throw new IllegalStateException("Не удалось сохранить отметку о напоминании", exception);
        }
    }

    /// Меняет состояние ожидающей смены.
    ///
    /// @param shiftId идентификатор смены
    /// @param status  новое состояние
    /// @return true, если строка обновлена
    private boolean updateStatus(long shiftId, ShiftStatus status) {
        try (Connection connection = database.open();
             PreparedStatement statement = connection.prepareStatement(UPDATE_STATUS)) {
            statement.setString(SINGLE_PARAMETER, status.name());
            statement.setLong(SECOND_PARAMETER, shiftId);
            statement.setString(THIRD_PARAMETER, ShiftStatus.OFFERED.name());
            return statement.executeUpdate() == 1;
        } catch (SQLException exception) {
            throw new IllegalStateException("Не удалось изменить состояние смены", exception);
        }
    }

    /// Проверяет, занят ли день базой или администратором.
    ///
    /// @param connection соединение внутри транзакции
    /// @param column     колонка базы или администратора
    /// @param id         идентификатор базы или администратора
    /// @param date       день смены
    /// @return true, если активная смена уже существует
    /// @throws SQLException если запрос не удался
    private boolean isBusy(Connection connection, String column, long id, LocalDate date) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                SELECT_SHIFTS + " WHERE " + column + "=? AND shift_date=?" + ACTIVE_CONDITION + " LIMIT 1")) {
            statement.setLong(SINGLE_PARAMETER, id);
            statement.setString(SECOND_PARAMETER, date.toString());
            statement.setString(THIRD_PARAMETER, ShiftStatus.REJECTED.name());
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    /// Вставляет предложение смены и возвращает его идентификатор.
    ///
    /// @param connection открытое соединение внутри транзакции
    /// @param shift      сохраняемая смена
    /// @return идентификатор новой смены
    /// @throws SQLException если вставка не удалась
    private long insert(Connection connection, Shift shift) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO shifts(base_id,admin_id,shift_date,status,offered_on) VALUES(?,?,?,?,?)",
                Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(SINGLE_PARAMETER, shift.baseId());
            statement.setLong(SECOND_PARAMETER, shift.adminId());
            statement.setString(THIRD_PARAMETER, shift.date().toString());
            statement.setString(FOURTH_PARAMETER, shift.status().name());
            statement.setString(FIFTH_PARAMETER, shift.offeredOn().toString());
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("SQLite не вернул идентификатор новой смены");
                }
                return keys.getLong(SINGLE_PARAMETER);
            }
        }
    }

    /// Выполняет запрос выборки смен.
    ///
    /// @param sql    запрос выборки
    /// @param values значения параметров по порядку
    /// @return найденные смены
    private List<Shift> query(String sql, Object... values) {
        try (Connection connection = database.open();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                statement.setObject(index + SINGLE_PARAMETER, values[index]);
            }
            try (ResultSet rows = statement.executeQuery()) {
                List<Shift> shifts = new ArrayList<>();
                while (rows.next()) {
                    shifts.add(readShift(rows));
                }
                return shifts;
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Не удалось прочитать смены", exception);
        }
    }

    /// Создаёт смену из текущей строки результата.
    ///
    /// @param rows строка результата запроса
    /// @return прочитанная смена
    /// @throws SQLException если поля смены не прочитаны
    private Shift readShift(ResultSet rows) throws SQLException {
        return new Shift(rows.getLong("id"), rows.getLong(BASE_COLUMN), rows.getLong(ADMIN_COLUMN),
                LocalDate.parse(rows.getString("shift_date")),
                ShiftStatus.valueOf(rows.getString("status")),
                LocalDate.parse(rows.getString("offered_on")));
    }
}
