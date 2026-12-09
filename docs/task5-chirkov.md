# Задача 5. Смены администраторов. Техническое задание для второго разработчика (Chirkov)

## Роль и границы работы

Ветка: `task5/Chirkov`, создаётся от общей ветки `Task-5`.

Rodin в ветке `task5/Rodin` уже реализовал ядро задачи:

- модель смены `Shift`, состояния `ShiftStatus` (`OFFERED`, `ACCEPTED`, `REJECTED`);
- контракт `ShiftRepository` и SQLite-реализацию `SqliteShiftRepository`;
- таблицу `shifts` и индексы в `SqliteDatabase`;
- календарь `ShiftSchedule` (дни следующей недели, свободные администраторы, дни без администратора);
- `ShiftManagementService`: меню `[Смены]`, назначение по дням, ответы администратора,
  повторное назначение, список дней без администратора, автоматическое отклонение
  `expireOffers(Bot)`;
- пункт `[Смены]` в главном меню, callback-пространство `shift:*`, ленивый вызов
  `expireOffers` из `BookingMessageProcessingService.processMessage`.

Chirkov реализует **только** отложенные и событийные уведомления по сменам,
периодический запуск задач и хранение отметок об отправке:

1. уведомление администратора о новой брони и об отмене брони в день его смены;
2. напоминание администратору за день до смены о рабочем времени по броням;
3. напоминание владельцу за день до дня с бронями, если администратор не назначен;
4. периодический планировщик, не зависящий от входящих сообщений;
5. сохранение факта отправки напоминаний в SQLite, чтобы после перезапуска
   не отправлять их повторно и не терять пропущенные.

Клиентские напоминания и оценки из README (задача «Напоминания и оценки»)
в эту ветку **не входят**. Не создавать для них таблицы и сервисы.

Правила назначения смен, тексты предложений, ответы администратора и
автоматическое отклонение уже реализованы Rodin. Их не переделывать.
Допустимо менять общие классы только в точках интеграции, перечисленных ниже.

## Термины

- **День смены** — календарная дата в часовом поясе базы. Часовой пояс хранится
  в `Base.timezone()`.
- **Активная смена** — смена в состоянии `OFFERED` или `ACCEPTED`
  (`ShiftStatus.isActive()`).
- **Принятая смена** — смена в состоянии `ACCEPTED`.
- **Рабочее время дня** — от начала самой ранней брони базы на этот день
  до окончания самой поздней брони.
- **Напоминание за день** — сообщение, отправленное в день `shiftDate - 1`
  после `REMINDER_HOUR` по времени базы.

## Существующие контракты, на которые можно опираться

```java
// repository/ShiftRepository.java (добавлено Rodin)
Optional<Shift> findById(long shiftId);
List<Shift> findOffered();
List<Shift> findOfferedByAdmin(long adminId);
Optional<Shift> findActiveByAdminAndDate(long adminId, LocalDate date);
Optional<Shift> findActiveByBaseAndDate(long baseId, LocalDate date);
Optional<Shift> findAcceptedByBaseAndDate(long baseId, LocalDate date);
List<Shift> findAcceptedByDate(LocalDate date);
List<Shift> findActiveBetween(LocalDate from, LocalDate to);
boolean accept(long shiftId);
boolean reject(long shiftId);
```

`Shift` содержит `id`, `baseId`, `adminId`, `date`, `status`, `offeredOn`.
`Base` содержит `id`, `ownerId`, `name`, `timezone()`.
`Booking` содержит `roomId`, `userId`, `start`, `hours`, `customerName`, `phone`,
`comment`, а `end()` возвращает время окончания.

`ShiftMessaging` можно переиспользовать: он публичный и умеет форматировать
`dayAndDate(LocalDate)`, `shiftName(Base, LocalDate)`, `uncoveredText(List<ShiftGap>)`,
а также содержит константы `LATER_TEXT = "Позже"` и `LATER_CALLBACK = "shift:later"`.

Callback `shift:later` уже обрабатывается `ShiftManagementService` и отвечает
пользователю `Хорошо.` Кнопку с этим callback можно использовать в напоминании владельцу.

## 1. Запрос броней базы на день

### Контракт

Добавить в `BookingRepository`:

```java
/// Возвращает брони всех залов базы на указанный день по часовому поясу базы.
///
/// @param baseId идентификатор базы
/// @param date   день в часовом поясе базы
/// @return брони, отсортированные по времени начала
List<Booking> findByBaseAndDate(long baseId, LocalDate date);
```

Реализация в `SqliteBookingRepository`:

```sql
SELECT b.room_id, b.user_id, b.start_time, b.hours,
       b.customer_name, b.phone, b.comment
FROM bookings b
JOIN rooms r ON r.id = b.room_id
WHERE r.base_id = ?
  AND b.start_time >= ?
  AND b.start_time < ?
ORDER BY b.start_time, b.id
```

Параметры: `baseId`, `date.atStartOfDay().toString()`,
`date.plusDays(1).atStartOfDay().toString()`. Время в SQLite хранится в ISO-формате
(`LocalDateTime.toString()`), поэтому лексикографическое сравнение корректно.

Закрытые и удалённые залы не фильтровать: история броней важна для расчёта
рабочего времени. Брони удалённых залов уже не создаются.

## 2. Хранение отметок об отправке напоминаний

### Таблица

Добавить в `SqliteDatabase` при инициализации схемы:

```sql
CREATE TABLE IF NOT EXISTS shift_notifications (
    kind TEXT NOT NULL,
    reference_id INTEGER NOT NULL,
    shift_date TEXT NOT NULL,
    sent_at TEXT NOT NULL,
    PRIMARY KEY (kind, reference_id, shift_date)
);
```

- `kind` — `ADMIN_DAY_BEFORE` или `OWNER_UNASSIGNED`;
- `reference_id` — `shifts.id` для напоминания администратору,
  `bases.id` для напоминания владельцу;
- `shift_date` — день смены в формате ISO (`uuuu-MM-dd`);
- `sent_at` — момент отправки в ISO-формате.

### Контракт

Чтобы не менять число параметров композиционного корня, методы добавляются
в существующий `ShiftRepository` (реализация — тот же `SqliteShiftRepository`):

```java
/// Атомарно занимает право отправить напоминание администратору.
///
/// @param shiftId  идентификатор смены
/// @param date     день смены
/// @param sentAt   момент отправки
/// @return true, если напоминание ещё не отправлялось и отметка создана
boolean claimAdminReminder(long shiftId, LocalDate date, LocalDateTime sentAt);

/// Атомарно занимает право отправить напоминание владельцу.
///
/// @param baseId идентификатор базы
/// @param date   день смены
/// @param sentAt момент отправки
/// @return true, если напоминание ещё не отправлялось и отметка создана
boolean claimOwnerReminder(long baseId, LocalDate date, LocalDateTime sentAt);
```

Обе реализации выполняют `INSERT OR IGNORE` и возвращают `executeUpdate() == 1`.
Отправлять сообщение разрешено только при `true`. Это защищает от дублей при
одновременных тиках планировщика и при перезапуске бота.

## 3. Уведомления о бронях в день смены

### Контракт

Создать в пакете `service.shift`:

```java
/// Уведомляет администратора смены о событиях с бронями.
public interface ShiftBookingNotifier {

    /// Сообщает о новой брони на день смены.
    void bookingCreated(Base base, Room room, Booking booking, Bot bot);

    /// Сообщает об отмене брони на день смены.
    ///
    /// @param cancellerId тот, кто отменил бронь
    void bookingCancelled(Base base, Room room, Booking booking, long cancellerId, Bot bot);
}
```

Реализация `ShiftBookingNotifierService(ShiftRepository)`:

1. Определяет день брони: `booking.start().toLocalDate()` (время уже по поясу базы).
2. Ищет принятую смену: `shiftRepository.findAcceptedByBaseAndDate(base.id(), date)`.
   Если смены нет — ничего не отправлять.
3. Если `shift.adminId() == booking.userId()` при создании брони или
   `shift.adminId() == cancellerId` при отмене — не отправлять: администратор
   сам создал или отменил бронь.
4. Отправляет сообщение администратору `shift.adminId()`.

### Тексты

Новая бронь (комментарий добавляется только если он не пустой):

```
Новая бронь на сегодня:
База «Центр», Зал 2, 20:00-22:00.
Клиент: Анна, +79991234567.
Комментарий: Запись: барабаны и бас, 8 дорожек.
```

Отмена брони:

```
Отменена бронь на сегодня:
База «Центр», Зал 1, 18:00-20:00.
```

Время форматировать через `RussianDateFormatter.timeRange(start, end)`.
Название базы и зала — из переданных `Base` и `Room`.

### Точки вызова

**Создание брони.** В `BookingFormService.confirmBooking` сейчас нет `Bot`.
Изменить сигнатуру:

```java
public boolean confirmBooking(long userId, BookingStep flow, Bot bot)
```

и обновить вызов в `BookingNavigationController.confirm(BookingCallback, Bot)`:
`formService.confirmBooking(context.userId(), flow, bot)`.

После успешного `addIfFree(...)` вызвать `notifier.bookingCreated(base, room, booking, bot)`.
`confirmBooking` уже получает `Base` и `Room`, поэтому повторно их читать не нужно.

`BookingFormService` уже имеет 7 параметров конструктора — больше нельзя
(`ParameterNumber` в Checkstyle). Поэтому внедрить notifier сеттером:

```java
private ShiftBookingNotifier shiftNotifier = (base, room, booking, bot) -> { };

public void setShiftNotifier(ShiftBookingNotifier notifier) {
    this.shiftNotifier = notifier;
}
```

**Отмена клиентом.** В `BookingCancellationService.cancelBooking` после успешного
`deleteByUserAndRoomAndStart(...)` вызвать:

```java
shiftNotifier.bookingCancelled(booking.base(), booking.room(), booking.booking(), userId, bot);
```

**Отмена администратором или владельцем.** В `ScheduleCancellationService.cancelFound`
после успешного `deleteByRoomAndStart(...)` вызвать:

```java
shiftNotifier.bookingCancelled(base, room, booking, cancellerId, bot);
```

В обоих сервисах использовать тот же сеттер и no-op реализацию по умолчанию.
Сеттер вызывается один раз в композиционном корне при сборке зависимостей.
Не отправлять уведомление об отмене, если запись уже началась или удаление не удалось.

## 4. Напоминания за день до смены

Создать `ShiftReminderService` в пакете `service.shift`.

```java
/// Отправляет напоминания администраторам и владельцам о завтрашних сменах.
public final class ShiftReminderService {

    /// Час, после которого отправляются напоминания за день (по времени базы).
    private static final int REMINDER_HOUR = 18;

    /// Создаёт сервис напоминаний.
    public ShiftReminderService(BaseRepository bases, BookingRepository bookings,
                                ShiftRepository shifts);

    /// Отправляет все напоминания, срок которых наступил.
    ///
    /// @param bot   бот для отправки
    /// @param clock часы для тестов и расчёта дня базы
    /// @return число отправленных напоминаний
    public int sendDueReminders(Bot bot, Clock clock);
}
```

Зависимостей 3, `Clock` передаётся параметром метода — это позволяет тестам
фиксировать время без дополнительного конструктора.

### 4.1. Напоминание администратору

Для каждой базы из `bases.findAll()`:

1. `today = LocalDate.now(clock.withZone(ZoneId.of(base.timezone())))`.
2. `tomorrow = today.plusDays(1)`.
3. Рассматривать принятые смены базы на `tomorrow`
   (`shifts.findAcceptedByDate(tomorrow)` и фильтр по `baseId`).
4. Отправлять, если сейчас `today == shiftDate - 1` и локальное время
   `>= REMINDER_HOUR`, либо если сейчас `today == shiftDate` (догоняющий режим
   после перезапуска). Если `today > shiftDate` — пропустить.
5. Перед отправкой вызвать `claimAdminReminder(shift.id(), shift.date(), now)`.
   Отправлять только при `true`.
6. Рабочее время: брони базы на `shiftDate` через `findByBaseAndDate`.
   Если брони есть, взять минимальное начало и максимальный конец.

Тексты (для догоняющего режима заменить «Завтра» на «Сегодня»,
а «на завтра» — на «на сегодня»):

```
Завтра ваша смена на базе «Центр». Рабочее время по броням: 12:00-22:00.
```

```
Завтра ваша смена на базе «Центр». Броней на завтра пока нет.
```

Сообщение отправляется администратору `shift.adminId()` без клавиатуры.

### 4.2. Напоминание владельцу

Для каждой базы:

1. `today` и `tomorrow` считаются так же, как выше.
2. Напоминание отправляется только в день `tomorrow - 1` после `REMINDER_HOUR`.
   Догоняющий режим в день брони не нужен: текст «На завтра» к этому моменту
   уже неактуален.
3. Есть ли брони на `tomorrow`: `findByBaseAndDate(base.id(), tomorrow)` не пуст.
4. Администратор не назначен, если
   `shifts.findActiveByBaseAndDate(base.id(), tomorrow).isEmpty()`.
   Смена в состоянии `OFFERED` считается назначением в процессе и напоминание
   не отправляется. Это согласовано с `shift:reassign`: пока есть активная смена,
   повторное назначение запрещено.
5. Перед отправкой вызвать `claimOwnerReminder(base.id(), tomorrow, now)`.
6. Отправить владельцу `base.ownerId()`:

```
На завтра, Вт 20 окт, на базе «Центр» есть брони, но администратор не назначен.
Назначить администратора?
```

Клавиатура:

- `[Назначить]` → `shift:reassign:<baseId>:<uuuu-MM-dd>`;
- `[Позже]` → `shift:later` (`ShiftMessaging.LATER_TEXT`, `ShiftMessaging.LATER_CALLBACK`).

Дата в callback — ISO (`LocalDate.toString()`), как ожидает парсер
`ShiftManagementService`.

### 4.3. Порядок и идемпотентность

- Сначала обрабатываются напоминания администраторам, затем владельцам.
- Повторный вызов `sendDueReminders` в тот же день не отправляет сообщения повторно:
  отметки уже стоят.
- Если база удалена, её смены удаляются каскадом; напоминания для неё не создаются.
- Ошибка отправки одному получателю не должна прерывать обработку остальных.

## 5. Периодический планировщик

Сейчас автоматическое отклонение вызывается лениво из
`BookingMessageProcessingService.processMessage`. Нужен фоновый запуск,
чтобы обещания «в тот же день» и «за день до смены» выполнялись без входящих сообщений.

### Требования

- Один демон-поток, интервал 60 секунд.
- Немедленный первый запуск после старта бота (догоняющий режим).
- Каждый тик:
  1. `shiftService.expireOffers(bot)`;
  2. `reminderService.sendDueReminders(bot, Clock.systemUTC())`.
- Исключение в одном тике логируется и не останавливает следующие тики.
- Поток демонский, чтобы остановка бота завершала JVM.
- Метод `runScheduledTasks(Bot)` должен быть доступен для тестов и вызывать
  один тик синхронно.

### Интеграция

В `BookingMessageProcessingService`:

```java
/// Выполняет один цикл фоновых задач смен.
///
/// @param bot бот для отправки
public void runScheduledTasks(Bot bot) {
    shiftService.expireOffers(bot);
    reminderService.sendDueReminders(bot, Clock.systemUTC());
}

/// Запускает периодические задачи смен.
///
/// @param bot бот для отправки
public void startScheduledTasks(Bot bot) {
    // ScheduledExecutorService с демонским потоком "shift-scheduler",
    // период 60 секунд, немедленный первый запуск runScheduledTasks(bot).
}
```

`reminderService` создаётся в конструкторе `BookingMessageProcessingService`
из уже имеющихся `baseRepository`, `bookingRepository`, `shiftRepository`.
Дополнительных параметров конструктора не добавлять: их уже 7
(`ParameterNumber` в Checkstyle).

В `Application`:

- изменить возвращаемый тип `createService` на `BookingMessageProcessingService`;
- после создания `TelegramBot` вызвать `service.startScheduledTasks(bot)`;
- перед `bot.start()`.

Планировщик хранить в поле сервиса; при необходимости реализовать `AutoCloseable`
и останавливать executor. Для тестов достаточно прямого вызова
`runScheduledTasks(bot)`.

## 6. Сообщения и callback-имена

Новые callback-и не вводить, кроме уже существующих:

- `shift:reassign:<baseId>:<date>` — начать назначение другого администратора;
- `shift:later` — закрыть напоминание.

Новые тексты:

| Событие | Получатель | Текст |
|---|---|---|
| Новая бронь | администратор смены | `Новая бронь на сегодня: ...` |
| Отмена брони | администратор смены | `Отменена бронь на сегодня: ...` |
| Смена завтра | администратор смены | `Завтра ваша смена на базе «…». ...` |
| День без администратора | владелец | `На завтра, …, на базе «…» есть брони, но администратор не назначен. ...` |

## 7. Тесты

Обязательные тесты (SQLite-backed, через `DummyBot`, без `InMemory*`):

### `SqliteBookingRepositoryTest`

1. `findByBaseAndDate` возвращает брони всех залов нужной базы за день.
2. Не возвращает брони других баз и других дней.
3. Сортирует по времени начала.

### `SqliteShiftRepositoryTest`

4. `claimAdminReminder` первый раз возвращает `true`, второй — `false`.
5. Отметки разных смен и разных дней независимы.
6. `claimOwnerReminder` идемпотентен и не конфликтует с отметкой администратора.
7. После пересоздания репозитория на том же файле БД отметки сохраняются.

### `ShiftBookingNotifierTest`

8. При принятой смене новая бронь отправляет администратору базу, зал, время,
   имя, телефон и комментарий.
9. Без принятой смены уведомление не отправляется.
10. Бронь, созданная самим администратором, не дублируется ему.
11. Отмена брони отправляет администратору сообщение об отмене.
12. Отмена брони самим администратором не отправляет ему уведомление.
13. Отмена брони на другой день или другой базе не уведомляет администратора.

### `ShiftReminderServiceTest` (фиксированные `Clock` и даты)

14. За день до смены после 18:00 администратор получает рабочее время
    от первой до последней брони.
15. Если броней нет — сообщение «Броней … пока нет».
16. До 18:00 напоминание не отправляется.
17. Повторный вызов не отправляет напоминание второй раз.
18. В день смены после перезапуска напоминание администратору отправляется
    с текстом «Сегодня…».
19. Владелец получает напоминание, если на завтра есть брони и нет активной смены.
20. Владелец не получает напоминание, если смена `OFFERED` или `ACCEPTED`,
    либо если броней на завтра нет.
21. В напоминании владельцу кнопки ведут на `shift:reassign:<baseId>:<date>`
    и `shift:later`.
22. Часовой пояс базы учитывается: при фиксированном мгновении дата базы
    в `Europe/Moscow` отличается от UTC.

### Сквозные тесты

23. Владелец назначает смену, администратор принимает; новая бронь на этот день
    приходит администратору; отмена приходит администратору.
24. `runScheduledTasks(bot)` отклоняет просроченное предложение и отправляет
    напоминания, не завися от входящих сообщений.
25. Ошибка отправки одному получателю не мешает отправить остальным.

## 8. Регламент

- Java 25, Maven, без Lombok.
- JavaDoc у классов, полей и методов.
- `static` только для констант (`String` и примитивы).
- CamelCase для классов, методов и переменных.
- Константы — `UPPER_SNAKE_CASE`.
- Не больше 7 параметров у метода и конструктора, не больше 2 вложенных циклов.
- Строки не длиннее 120 символов.
- Каждый класс — не больше 200 строк, ответственность одна.
- Только SQLite, без `InMemory*` репозиториев.
- `mvn verify` (тесты и Checkstyle) должен проходить без нарушений.

## 9. Критерии приёмки

- Администратор с принятой сменой получает новую бронь и отмену брони этого дня
  с базой, залом, временем, именем, телефоном и комментарием.
- Администратор получает напоминание за день до смены с рабочим временем
  или сообщением об отсутствии броней; после перезапуска пропущенное
  напоминание отправляется.
- Владелец получает напоминание за день до дня с бронями, если администратор
  не назначен; кнопка `[Назначить]` открывает назначение на этот день.
- Напоминания не дублируются после повторных тиков и перезапусков.
- Автоматическое отклонение и напоминания работают без входящих сообщений.
- Новые репозитории покрыты тестами, `mvn verify` проходит.
