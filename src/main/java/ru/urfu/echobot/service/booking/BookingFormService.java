package ru.urfu.echobot.service.booking;

import ru.urfu.echobot.service.Button;
import ru.urfu.echobot.service.Message;
import ru.urfu.echobot.service.GenericStateMachine;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import ru.urfu.echobot.bot.Bot;
import ru.urfu.echobot.model.Base;
import ru.urfu.echobot.model.Booking;
import ru.urfu.echobot.model.Room;
import ru.urfu.echobot.repository.BaseRepository;
import ru.urfu.echobot.repository.BookingRepository;
import ru.urfu.echobot.repository.RoomRepository;
import ru.urfu.echobot.repository.UserRepository;
import ru.urfu.echobot.service.shift.NoopShiftBookingNotifier;
import ru.urfu.echobot.service.shift.ShiftBookingNotifier;

/// Обрабатывает ввод контактных данных и создаёт бронирование.
public final class BookingFormService {
    /// Текст запроса имени клиента.
    private static final String ENTER_NAME = "Введите имя для связи.";
    /// Текст запроса номера телефона.
    private static final String ENTER_PHONE = "Введите номер телефона для связи.";

    /// Хранилище баз.
    private final BaseRepository baseRepository;
    /// Хранилище залов.
    private final RoomRepository roomRepository;
    /// Хранилище бронирований.
    private final BookingRepository bookingRepository;
    /// Правила проверки бронирования.
    private final BookingRules rules;
    /// Автомат состояний диалога.
    private final GenericStateMachine<BookingState, BookingEvent> stateMachine;
    /// Сервис комментария и подтверждения.
    private final BookingConfirmationService confirmation;
    /// Пользователи и их роли.
    private final UserRepository users;
    /// Нормализатор российских номеров телефонов.
    private final PhoneNormalizer phoneNormalizer = new PhoneNormalizer();
    /// Фабрика клавиатур.
    private final BookingKeyboardFactory keyboards = new BookingKeyboardFactory();
    /// Уведомления администраторам смен.
    private ShiftBookingNotifier shiftNotifier = new NoopShiftBookingNotifier();

    /// Создаёт обработчик формы бронирования.
    ///
    /// @param baseRepository    хранилище баз
    /// @param roomRepository    хранилище залов
    /// @param bookingRepository хранилище броней
    /// @param rules             правила бронирования
    /// @param stateMachine      автомат состояний диалога
    /// @param confirmation      сервис комментария и подтверждения
    /// @param users             пользователи и их роли
    public BookingFormService(BaseRepository baseRepository, RoomRepository roomRepository,
                              BookingRepository bookingRepository, BookingRules rules,
                              GenericStateMachine<BookingState, BookingEvent> stateMachine,
                              BookingConfirmationService confirmation, UserRepository users) {
        this.baseRepository = baseRepository;
        this.roomRepository = roomRepository;
        this.bookingRepository = bookingRepository;
        this.rules = rules;
        this.stateMachine = stateMachine;
        this.confirmation = confirmation;
        this.users = users;
    }

    /// Просит клиента ввести имя.
    ///
    /// @param chatId идентификатор чата
    /// @param bot    бот для отправки сообщения
    public void promptName(long chatId, Bot bot) {
        send(bot, chatId, ENTER_NAME, keyboards.backKeyboard());
    }

    /// Проверяет имя и переводит форму к вводу телефона.
    ///
    /// @param chatId идентификатор чата
    /// @param flow   состояние диалога
    /// @param text   введённый текст
    /// @param bot    бот для отправки сообщения
    public void handleNameText(long chatId, BookingStep flow, String text, Bot bot) {
        if (text.isEmpty()) {
            promptName(chatId, bot);
        } else {
            flow.name = text;
            if (stateMachine.transition(flow, BookingEvent.ENTER_NAME)) {
                promptPhone(chatId, bot);
            }
        }
    }

    /// Просит клиента ввести номер телефона.
    ///
    /// @param chatId идентификатор чата
    /// @param bot    бот для отправки сообщения
    public void promptPhone(long chatId, Bot bot) {
        send(bot, chatId, ENTER_PHONE, keyboards.backKeyboard());
    }

    /// Проверяет телефон и переводит форму к вводу комментария.
    ///
    /// @param chatId идентификатор чата
    /// @param flow   состояние диалога
    /// @param text   введённый номер
    /// @param bot    бот для отправки сообщения
    public void handlePhoneText(long chatId, BookingStep flow, String text, Bot bot) {
        Optional<String> normalizedPhone = phoneNormalizer.normalize(text);
        if (normalizedPhone.isEmpty()) {
            send(bot, chatId, "Не удалось распознать номер. Введите российский номер, например\n"
                    + "+7 999 123-45-67 или 8 999 123-45-67.", keyboards.backKeyboard());
        } else {
            flow.phone = normalizedPhone.get();
            if (stateMachine.transition(flow, BookingEvent.VALID_PHONE)) {
                confirmation.promptComment(chatId, flow, bot);
            }
        }
    }

    /// Создаёт бронь, если время всё ещё свободно и соответствует правилам базы.
    ///
    /// @param userId идентификатор пользователя
    /// @param flow   заполненное состояние диалога
    /// @param bot    бот для уведомления администратора смены
    /// @return true, если бронь сохранена
    public boolean confirmBooking(long userId, BookingStep flow, Bot bot) {
        LocalDateTime start = flow.bookingDate.atTime(flow.startHour, 0);
        Base base = baseRepository.findById(flow.baseId).orElse(null);
        Room room = roomRepository.findById(flow.roomId).orElse(null);
        if (base == null || room == null || !room.active() || room.baseId() != base.id()
                || !rules.canBook(base, start, flow.hours, users.roleOf(userId).isStaff())) {
            return false;
        }
        Booking booking = new Booking(flow.roomId, userId, start, flow.hours,
                flow.name, flow.phone, flow.comment == null ? "" : flow.comment);
        if (!bookingRepository.addIfFree(booking)) {
            return false;
        }
        shiftNotifier.bookingCreated(base, room, booking, bot);
        return true;
    }

    /// Подключает уведомления администраторам смен.
    ///
    /// @param notifier уведомитель администраторов
    public void setShiftNotifier(ShiftBookingNotifier notifier) {
        this.shiftNotifier = notifier;
    }

    /// Удаляет все введённые клиентом сведения.
    ///
    /// @param flow состояние диалога
    public void clearCustomerDetails(BookingStep flow) {
        flow.name = null;
        flow.phone = null;
        flow.comment = null;
    }

    /// Очищает только номер телефона при возврате к вводу имени.
    ///
    /// @param flow состояние диалога
    public void clearPhone(BookingStep flow) {
        flow.phone = null;
    }

    /// Отправляет текстовое сообщение с клавиатурой.
    ///
    /// @param bot      бот для отправки
    /// @param chatId   идентификатор чата
    /// @param text     текст сообщения
    /// @param keyboard строки кнопок
    private void send(Bot bot, long chatId, String text, List<List<Button>> keyboard) {
        bot.sendMessage(new Message(text, null, keyboard), chatId);
    }
}
