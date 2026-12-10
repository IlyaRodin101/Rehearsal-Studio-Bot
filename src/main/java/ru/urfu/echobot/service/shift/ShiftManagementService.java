package ru.urfu.echobot.service.shift;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import ru.urfu.echobot.bot.Bot;
import ru.urfu.echobot.model.Base;
import ru.urfu.echobot.model.Shift;
import ru.urfu.echobot.model.ShiftStatus;
import ru.urfu.echobot.model.User;
import ru.urfu.echobot.repository.BaseRepository;
import ru.urfu.echobot.repository.ShiftRepository;
import ru.urfu.echobot.repository.UserRepository;
import ru.urfu.echobot.service.Button;

/// Распределяет смены администраторов, принимает ответы и напоминает о свободных днях.
public final class ShiftManagementService {
    /// Минимальное число частей callback-команды.
    private static final int MINIMAL_PARTS = 2;
    /// Позиция первого аргумента callback-команды.
    private static final int FIRST_ARGUMENT_PART = 2;
    /// Позиция второго аргумента callback-команды.
    private static final int SECOND_ARGUMENT_PART = 3;
    /// Число кнопок администраторов в строке.
    private static final int ADMINS_PER_ROW = 2;
    /// Callback начала назначения смен.
    private static final String ASSIGN_CALLBACK = "shift:assign";
    /// Callback списка дней без администратора.
    private static final String UNCOVERED_CALLBACK = "shift:uncovered";
    /// Callback пропуска дня.
    private static final String SKIP_CALLBACK = "shift:skip";
    /// Начало callback выбора администратора.
    private static final String PICK_CALLBACK = "shift:pick:";
    /// Начало callback принятия смены.
    private static final String ACCEPT_CALLBACK = "shift:accept:";
    /// Начало callback отклонения смены.
    private static final String REJECT_CALLBACK = "shift:reject:";
    /// Начало callback назначения другого администратора.
    private static final String REASSIGN_CALLBACK = "shift:reassign:";
    /// Callback главного меню.
    private static final String MENU_HOME = "menu:home";
    /// Подпись кнопки назначения смен.
    private static final String ASSIGN_TEXT = "Назначить смены";
    /// Подпись кнопки списка дней без администратора.
    private static final String UNCOVERED_TEXT = "Дни без администратора";
    /// Подпись кнопки пропуска дня.
    private static final String SKIP_TEXT = "Пропустить";
    /// Подпись кнопки принятия смены.
    private static final String ACCEPT_TEXT = "Принять";
    /// Подпись кнопки отклонения смены.
    private static final String REJECT_TEXT = "Отклонить";
    /// Подпись кнопки назначения другого администратора.
    private static final String REASSIGN_TEXT = "Назначить другого";
    /// Текст меню смен.
    private static final String MENU_TEXT = "Смены: распределите дежурства администраторов по базам.";
    /// Сообщение об отсутствии баз.
    private static final String NO_BASES = "У вас пока нет баз.";
    /// Сообщение об отсутствии администраторов.
    private static final String NO_ADMINS = "Администраторов пока нет. Добавьте их в разделе «Администраторы».";
    /// Сообщение о занятых днях.
    private static final String ALL_COVERED = "На следующую неделю все дни уже закрыты.";
    /// Сообщение о завершении прохода без предложений.
    private static final String NOTHING_SENT = "Смены не назначены.";
    /// Сообщение о завершении прохода.
    private static final String OFFERS_SENT = "Предложения отправлены. Сообщу об ответах.";
    /// Приглашение начать назначение.
    private static final String START_ASSIGNMENT = "Начните назначение смен.";
    /// Сообщение о занятом администраторе.
    private static final String ADMIN_BUSY = "Администратор уже занят в этот день.";
    /// Сообщение об отсутствии свободных администраторов.
    private static final String NO_FREE_ADMINS = "\nСвободных администраторов нет.";
    /// Сообщение о ненайденном предложении.
    private static final String OFFER_NOT_FOUND = "Предложение смены не найдено.";
    /// Сообщение об устаревшем предложении.
    private static final String OFFER_STALE = "Предложение смены уже неактуально.";
    /// Сообщение о принятой смене.
    private static final String ACCEPTED = "Смена принята, владелец уведомлён.";
    /// Сообщение об отклонённой смене.
    private static final String DECLINED = "Смена отклонена.";
    /// Ответ на отложенное напоминание.
    private static final String LATER_ACK = "Хорошо.";
    /// Сообщение о уже назначенном администраторе.
    private static final String ALREADY_ASSIGNED = "На этот день уже назначен администратор.";
    /// Начало уведомления владельцу о молчании администратора.
    private static final String NO_ANSWER = "Нет ответа от администратора ";
    /// Разделитель уведомления об автоматическом отклонении.
    private static final String AUTO_REJECTED = " на смену ";
    /// Окончание уведомления об автоматическом отклонении.
    private static final String AUTO_REJECTED_END = ". Смена автоматически отклонена.";
    /// Продолжение уведомления владельцу о принятой смене.
    private static final String ACCEPTED_SHIFT = " принята администратором ";
    /// Продолжение уведомления владельцу об отклонённой смене.
    private static final String DECLINED_SHIFT = " отклонена администратором ";
    /// Начало строки о смене.
    private static final String SHIFT_PREFIX = "Смена ";

    /// Хранилище баз.
    private final BaseRepository baseRepository;
    /// Хранилище смен.
    private final ShiftRepository shiftRepository;
    /// Пользователи и их роли.
    private final UserRepository users;
    /// Календарь смен.
    private final ShiftSchedule schedule;
    /// Сообщения и клавиатуры.
    private final ShiftMessaging messaging;
    /// Проходы назначения смен.
    private final ShiftSessions sessions;

    /// Создаёт сервис смен с системными часами.
    ///
    /// @param baseRepository  хранилище баз
    /// @param shiftRepository хранилище смен
    /// @param users           пользователи и их роли
    public ShiftManagementService(BaseRepository baseRepository, ShiftRepository shiftRepository,
                                  UserRepository users) {
        this(baseRepository, shiftRepository, users, Clock.systemUTC());
    }

    /// Создаёт сервис смен.
    ///
    /// @param baseRepository  хранилище баз
    /// @param shiftRepository хранилище смен
    /// @param users           пользователи и их роли
    /// @param clock           часы для определения текущего дня
    public ShiftManagementService(BaseRepository baseRepository, ShiftRepository shiftRepository,
                                  UserRepository users, Clock clock) {
        this.baseRepository = baseRepository;
        this.shiftRepository = shiftRepository;
        this.users = users;
        schedule = new ShiftSchedule(baseRepository, shiftRepository, clock);
        messaging = new ShiftMessaging();
        sessions = new ShiftSessions();
    }

    /// Показывает меню смен.
    ///
    /// @param userId идентификатор владельца
    /// @param bot    бот для отправки
    public void showMenu(long userId, Bot bot) {
        if (!requireOwner(userId, bot)) {
            return;
        }
        List<List<Button>> rows = new ArrayList<>();
        rows.add(messaging.row(messaging.button(ASSIGN_TEXT, ASSIGN_CALLBACK),
                messaging.button(UNCOVERED_TEXT, UNCOVERED_CALLBACK)));
        rows.add(messaging.row(messaging.button(ShiftMessaging.BACK_TEXT, MENU_HOME)));
        messaging.send(bot, userId, MENU_TEXT, rows);
    }

    /// Обрабатывает callback-команду смен.
    ///
    /// @param userId идентификатор пользователя
    /// @param parts  части callback-команды
    /// @param bot    бот для отправки
    /// @return true, если команда обработана
    public boolean handleCallback(long userId, String[] parts, Bot bot) {
        try {
            if (parts.length < MINIMAL_PARTS) {
                messaging.send(bot, userId, ShiftMessaging.UNAVAILABLE);
            } else {
                execute(userId, parts, bot);
            }
        } catch (RuntimeException exception) {
            messaging.send(bot, userId, ShiftMessaging.UNAVAILABLE);
        }
        return true;
    }

    /// Отклоняет предложения, на которые администраторы не ответили в день предложения.
    ///
    /// @param bot бот для отправки уведомлений
    /// @return число автоматически отклонённых предложений
    public int expireOffers(Bot bot) {
        Set<Long> owners = new HashSet<>();
        int expired = 0;
        for (Shift shift : shiftRepository.findOffered()) {
            Base base = baseRepository.findById(shift.baseId()).orElse(null);
            if (base != null && shift.offeredOn().isBefore(schedule.today(base))
                    && shiftRepository.reject(shift.id())) {
                expired++;
                owners.add(base.ownerId());
                notifyExpired(shift, base, bot);
            }
        }
        for (long ownerId : owners) {
            notifyUncovered(ownerId, bot);
        }
        return expired;
    }

    /// Выполняет действие callback-команды.
    ///
    /// @param userId идентификатор пользователя
    /// @param parts  части callback-команды
    /// @param bot    бот для отправки
    private void execute(long userId, String[] parts, Bot bot) {
        switch (parts[1]) {
            case "menu" -> showMenu(userId, bot);
            case "assign" -> beginAssignment(userId, bot);
            case "uncovered" -> showUncovered(userId, bot);
            case "later" -> messaging.send(bot, userId, LATER_ACK);
            case "skip" -> skip(userId, bot);
            case "pick" -> pick(userId, Long.parseLong(parts[FIRST_ARGUMENT_PART]), bot);
            case "reassign" -> reassign(userId, Long.parseLong(parts[FIRST_ARGUMENT_PART]),
                    LocalDate.parse(parts[SECOND_ARGUMENT_PART]), bot);
            case "accept" -> respond(userId, Long.parseLong(parts[FIRST_ARGUMENT_PART]), true, bot);
            case "reject" -> respond(userId, Long.parseLong(parts[FIRST_ARGUMENT_PART]), false, bot);
            default -> messaging.send(bot, userId, ShiftMessaging.UNAVAILABLE);
        }
    }

    /// Начинает проход по дням следующей недели.
    ///
    /// @param userId идентификатор владельца
    /// @param bot    бот для отправки
    private void beginAssignment(long userId, Bot bot) {
        if (!requireOwner(userId, bot)) {
            return;
        }
        if (users.findAdministrators().isEmpty()) {
            messaging.send(bot, userId, NO_ADMINS);
        } else if (schedule.bases(userId).isEmpty()) {
            messaging.send(bot, userId, NO_BASES);
        } else {
            List<ShiftSlot> slots = schedule.upcomingSlots(userId);
            if (slots.isEmpty()) {
                messaging.send(bot, userId, ALL_COVERED);
            } else {
                sessions.put(userId, new ShiftAssignmentSession(slots));
                showCurrent(userId, bot);
            }
        }
    }

    /// Показывает текущий день назначения.
    ///
    /// @param userId идентификатор владельца
    /// @param bot    бот для отправки
    private void showCurrent(long userId, Bot bot) {
        ShiftAssignmentSession session = sessions.get(userId);
        if (session == null) {
            messaging.send(bot, userId, START_ASSIGNMENT);
        } else {
            ShiftSlot slot = session.current();
            if (slot == null) {
                finish(userId, session, bot);
            } else {
                List<User> free = schedule.freeAdmins(slot, users.findAdministrators());
                messaging.send(bot, userId, prompt(slot, free), adminKeyboard(free));
            }
        }
    }

    /// Формирует приглашение выбрать администратора.
    ///
    /// @param slot день назначения
    /// @param free свободные администраторы
    /// @return текст приглашения
    private String prompt(@NotNull ShiftSlot slot, @NotNull List<User> free) {
        String text = messaging.assignmentPrompt(slot.base(), slot.date());
        return free.isEmpty() ? text + NO_FREE_ADMINS : text;
    }

    /// Создаёт клавиатуру выбора администратора.
    ///
    /// @param free свободные администраторы
    /// @return строки кнопок
    private List<List<Button>> adminKeyboard(@NotNull List<User> free) {
        List<List<Button>> rows = new ArrayList<>();
        for (User admin : free) {
            messaging.addButton(rows, messaging.button(messaging.adminName(admin),
                    PICK_CALLBACK + admin.id()), ADMINS_PER_ROW);
        }
        rows.add(messaging.row(messaging.button(SKIP_TEXT, SKIP_CALLBACK)));
        return rows;
    }

    /// Назначает выбранного администратора на текущий день.
    ///
    /// @param userId  идентификатор владельца
    /// @param adminId идентификатор администратора
    /// @param bot     бот для отправки
    private void pick(long userId, long adminId, Bot bot) {
        if (!requireOwner(userId, bot)) {
            return;
        }
        ShiftSlot slot = currentSlot(userId);
        if (slot == null) {
            messaging.send(bot, userId, START_ASSIGNMENT);
        } else {
            User admin = users.findById(adminId).orElse(null);
            if (!canAssign(admin, slot)) {
                messaging.send(bot, userId, ADMIN_BUSY);
                showCurrent(userId, bot);
            } else {
                offer(userId, slot, admin, bot);
            }
        }
    }

    /// Проверяет, что администратор существует, имеет роль и свободен в этот день.
    ///
    /// @param admin администратор или null
    /// @param slot  день назначения
    /// @return true, если администратора можно назначить
    private boolean canAssign(User admin, @NotNull ShiftSlot slot) {
        return admin != null && admin.role().isAdministrator()
                && shiftRepository.findActiveByAdminAndDate(admin.id(), slot.date()).isEmpty();
    }

    /// Создаёт предложение смены и отправляет его администратору.
    ///
    /// @param userId идентификатор владельца
    /// @param slot   день назначения
    /// @param admin  выбранный администратор
    /// @param bot    бот для отправки
    private void offer(long userId, @NotNull ShiftSlot slot, @NotNull User admin, Bot bot) {
        Shift shift = new Shift(0, slot.base().id(), admin.id(), slot.date(), ShiftStatus.OFFERED,
                schedule.today(slot.base()));
        Optional<Shift> saved = shiftRepository.offerIfAvailable(shift);
        if (saved.isEmpty()) {
            messaging.send(bot, userId, ADMIN_BUSY);
            showCurrent(userId, bot);
            return;
        }
        ShiftAssignmentSession session = sessions.get(userId);
        if (session != null) {
            session.advance();
            session.markOffer();
        }
        sendOffer(admin.id(), slot.base(), slot.date(), saved.get().id(), bot);
        showCurrent(userId, bot);
    }

    /// Отправляет администратору предложение смены с кнопками ответа.
    ///
    /// @param adminId идентификатор администратора
    /// @param base    база смены
    /// @param date    день смены
    /// @param shiftId идентификатор смены
    /// @param bot     бот для отправки
    private void sendOffer(long adminId, @NotNull Base base, @NotNull LocalDate date, long shiftId, Bot bot) {
        sendOffer(adminId, messaging.offerText(base, date), shiftId, bot);
    }

    /// Отправляет администратору следующее предложение смены.
    ///
    /// @param adminId идентификатор администратора
    /// @param base    база смены
    /// @param date    день смены
    /// @param shiftId идентификатор смены
    /// @param bot     бот для отправки
    private void sendNextOffer(long adminId, @NotNull Base base, @NotNull LocalDate date,
                               long shiftId, Bot bot) {
        sendOffer(adminId, messaging.nextOfferText(base, date), shiftId, bot);
    }

    /// Отправляет администратору предложение с указанным текстом.
    ///
    /// @param adminId идентификатор администратора
    /// @param text    текст предложения
    /// @param shiftId идентификатор смены
    /// @param bot     бот для отправки
    private void sendOffer(long adminId, @NotNull String text, long shiftId, Bot bot) {
        messaging.send(bot, adminId, text,
                messaging.choices(messaging.button(ACCEPT_TEXT, ACCEPT_CALLBACK + shiftId),
                        messaging.button(REJECT_TEXT, REJECT_CALLBACK + shiftId)));
    }

    /// Пропускает текущий день.
    ///
    /// @param userId идентификатор владельца
    /// @param bot    бот для отправки
    private void skip(long userId, Bot bot) {
        if (!requireOwner(userId, bot)) {
            return;
        }
        ShiftAssignmentSession session = sessions.get(userId);
        if (session == null) {
            messaging.send(bot, userId, START_ASSIGNMENT);
        } else {
            session.advance();
            showCurrent(userId, bot);
        }
    }

    /// Завершает проход и сообщает администраторам о свободных днях.
    ///
    /// @param userId  идентификатор владельца
    /// @param session завершённый проход
    /// @param bot     бот для отправки
    private void finish(long userId, @NotNull ShiftAssignmentSession session, Bot bot) {
        sessions.remove(userId);
        messaging.send(bot, userId, session.offerCount() == 0 ? NOTHING_SENT : OFFERS_SENT);
        notifyUncovered(userId, bot);
    }

    /// Показывает владельцу дни без администратора.
    ///
    /// @param userId идентификатор владельца
    /// @param bot    бот для отправки
    private void showUncovered(long userId, Bot bot) {
        if (requireOwner(userId, bot)) {
            List<ShiftGap> gaps = schedule.uncovered(userId);
            List<List<Button>> rows = List.of(
                    messaging.row(messaging.button(ASSIGN_TEXT, ASSIGN_CALLBACK)),
                    messaging.row(messaging.button(ShiftMessaging.BACK_TEXT, ShiftMessaging.MENU_CALLBACK)));
            messaging.send(bot, userId, messaging.uncoveredText(gaps), rows);
        }
    }

    /// Начинает назначение другого администратора на конкретный день.
    ///
    /// @param userId идентификатор владельца
    /// @param baseId идентификатор базы
    /// @param date   день смены
    /// @param bot    бот для отправки
    private void reassign(long userId, long baseId, @NotNull LocalDate date, Bot bot) {
        if (!requireOwner(userId, bot)) {
            return;
        }
        Base base = baseRepository.findById(baseId).orElse(null);
        if (base == null || base.ownerId() != userId) {
            messaging.send(bot, userId, ShiftMessaging.UNAVAILABLE);
        } else if (shiftRepository.findActiveByBaseAndDate(baseId, date).isPresent()) {
            messaging.send(bot, userId, ALREADY_ASSIGNED, menuKeyboard());
        } else if (users.findAdministrators().isEmpty()) {
            messaging.send(bot, userId, NO_ADMINS);
        } else {
            sessions.put(userId, new ShiftAssignmentSession(List.of(new ShiftSlot(base, date))));
            showCurrent(userId, bot);
        }
    }

    /// Обрабатывает ответ администратора на предложение смены.
    ///
    /// @param userId   идентификатор администратора
    /// @param shiftId  идентификатор смены
    /// @param accepted true, если смена принята
    /// @param bot      бот для отправки
    private void respond(long userId, long shiftId, boolean accepted, Bot bot) {
        Shift shift = shiftRepository.findById(shiftId).orElse(null);
        if (shift == null || shift.adminId() != userId) {
            messaging.send(bot, userId, OFFER_NOT_FOUND);
        } else {
            respondToOffer(userId, shift, accepted, bot);
        }
    }

    /// Меняет состояние предложения и уведомляет участников.
    ///
    /// @param userId   идентификатор администратора
    /// @param shift    найденное предложение
    /// @param accepted true, если смена принята
    /// @param bot      бот для отправки
    private void respondToOffer(long userId, @NotNull Shift shift, boolean accepted, Bot bot) {
        boolean changed = accepted
                ? shiftRepository.accept(shift.id()) : shiftRepository.reject(shift.id());
        if (!changed) {
            messaging.send(bot, userId, OFFER_STALE);
        } else if (accepted) {
            acceptResponse(userId, shift, baseRepository.findById(shift.baseId()).orElse(null), bot);
        } else {
            rejectResponse(shift, baseRepository.findById(shift.baseId()).orElse(null), bot);
        }
    }

    /// Уведомляет администратора и владельца о принятой смене.
    ///
    /// @param adminId идентификатор администратора
    /// @param shift   принятая смена
    /// @param base    база смены или null
    /// @param bot     бот для отправки
    private void acceptResponse(long adminId, @NotNull Shift shift, Base base, Bot bot) {
        messaging.send(bot, adminId, ACCEPTED);
        if (base != null) {
            messaging.send(bot, base.ownerId(), SHIFT_PREFIX + messaging.shiftName(base, shift.date())
                    + ACCEPTED_SHIFT + adminName(adminId) + ".");
        }
        showNextOffer(adminId, bot);
    }

    /// Уведомляет администратора и владельца об отклонённой смене.
    ///
    /// @param shift отклонённая смена
    /// @param base  база смены или null
    /// @param bot   бот для отправки
    private void rejectResponse(@NotNull Shift shift, Base base, Bot bot) {
        messaging.send(bot, shift.adminId(), DECLINED);
        if (base == null) {
            return;
        }
        messaging.send(bot, base.ownerId(), SHIFT_PREFIX + messaging.shiftName(base, shift.date())
                + DECLINED_SHIFT + adminName(shift.adminId()) + ".", reassignKeyboard(base, shift.date()));
        notifyUncovered(base.ownerId(), bot);
    }

    /// Показывает администратору следующее ожидающее предложение.
    ///
    /// @param adminId идентификатор администратора
    /// @param bot     бот для отправки
    private void showNextOffer(long adminId, Bot bot) {
        List<Shift> offered = shiftRepository.findOfferedByAdmin(adminId);
        if (offered.isEmpty()) {
            return;
        }
        Shift next = offered.getFirst();
        Base base = baseRepository.findById(next.baseId()).orElse(null);
        if (base != null) {
            sendNextOffer(adminId, base, next.date(), next.id(), bot);
        }
    }

    /// Уведомляет владельца об автоматически отклонённой смене.
    ///
    /// @param shift отклонённая смена
    /// @param base  база смены
    /// @param bot   бот для отправки
    private void notifyExpired(@NotNull Shift shift, @NotNull Base base, Bot bot) {
        messaging.send(bot, base.ownerId(), NO_ANSWER + adminName(shift.adminId()) + AUTO_REJECTED
                + messaging.shiftName(base, shift.date()) + AUTO_REJECTED_END,
                reassignKeyboard(base, shift.date()));
    }

    /// Отправляет всем администраторам список дней без администратора.
    ///
    /// @param ownerId идентификатор владельца
    /// @param bot     бот для отправки
    private void notifyUncovered(long ownerId, Bot bot) {
        List<ShiftGap> gaps = schedule.uncovered(ownerId);
        if (gaps.isEmpty()) {
            return;
        }
        String text = messaging.uncoveredText(gaps);
        for (User admin : users.findAdministrators()) {
            messaging.send(bot, admin.id(), text);
        }
    }

    /// Возвращает текущий день прохода владельца.
    ///
    /// @param userId идентификатор владельца
    /// @return день назначения или null
    private ShiftSlot currentSlot(long userId) {
        ShiftAssignmentSession session = sessions.get(userId);
        return session == null ? null : session.current();
    }

    /// Возвращает имя администратора для сообщений.
    ///
    /// @param adminId идентификатор администратора
    /// @return имя пользователя или идентификатор
    private String adminName(long adminId) {
        return users.findById(adminId).map(messaging::adminName).orElse(String.valueOf(adminId));
    }

    /// Создаёт кнопку назначения другого администратора.
    ///
    /// @param base база смены
    /// @param date день смены
    /// @return клавиатура с одной кнопкой
    private List<List<Button>> reassignKeyboard(@NotNull Base base, @NotNull LocalDate date) {
        return messaging.choices(messaging.button(REASSIGN_TEXT,
                REASSIGN_CALLBACK + base.id() + ":" + date));
    }

    /// Возвращает клавиатуру возврата в меню смен.
    ///
    /// @return клавиатура с одной кнопкой
    private List<List<Button>> menuKeyboard() {
        return messaging.choices(messaging.button(ShiftMessaging.BACK_TEXT, ShiftMessaging.MENU_CALLBACK));
    }

    /// Проверяет права владельца и сообщает об отказе.
    ///
    /// @param userId идентификатор пользователя
    /// @param bot    бот для отправки
    /// @return true, если действие разрешено
    private boolean requireOwner(long userId, Bot bot) {
        if (!users.roleOf(userId).isOwner()) {
            messaging.send(bot, userId, ShiftMessaging.UNAVAILABLE);
            return false;
        }
        return true;
    }
}
