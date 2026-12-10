package ru.urfu.echobot.service.shift;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import ru.urfu.echobot.bot.Bot;
import ru.urfu.echobot.model.Base;
import ru.urfu.echobot.model.User;
import ru.urfu.echobot.service.Button;
import ru.urfu.echobot.service.Message;
import ru.urfu.echobot.service.booking.BookingKeyboardFactory;
import ru.urfu.echobot.service.booking.RussianDateFormatter;

/// Собирает и отправляет сообщения о сменах администраторов.
public final class ShiftMessaging {
    /// Подпись кнопки возврата.
    public static final String BACK_TEXT = "Назад";
    /// Callback меню смен.
    public static final String MENU_CALLBACK = "shift:menu";
    /// Callback отложенного напоминания о дне без администратора.
    public static final String LATER_CALLBACK = "shift:later";
    /// Подпись кнопки отложенного напоминания.
    public static final String LATER_TEXT = "Позже";
    /// Сообщение о недоступном действии.
    public static final String UNAVAILABLE = "Действие недоступно.";
    /// Открывающая кавычка названия базы.
    private static final String BASE_OPEN = "База «";
    /// Открывающая кавычка названия базы в середине предложения.
    private static final String LOWERCASE_BASE_OPEN = "база «";
    /// Разделитель названия базы и дня.
    private static final String TITLE_SEPARATOR = "», ";

    /// Фабрика клавиатур.
    private final BookingKeyboardFactory keyboards = new BookingKeyboardFactory();
    /// Форматер дат и дней недели.
    private final RussianDateFormatter formatter = new RussianDateFormatter();

    /// Отправляет сообщение с клавиатурой.
    ///
    /// @param bot      бот для отправки
    /// @param chatId   идентификатор чата
    /// @param text     текст сообщения
    /// @param keyboard строки кнопок
    public void send(Bot bot, long chatId, String text, List<List<Button>> keyboard) {
        bot.sendMessage(new Message(text, null, keyboard), chatId);
    }

    /// Отправляет сообщение без клавиатуры.
    ///
    /// @param bot    бот для отправки
    /// @param chatId идентификатор чата
    /// @param text   текст сообщения
    public void send(Bot bot, long chatId, String text) {
        send(bot, chatId, text, List.of());
    }

    /// Создаёт кнопку.
    ///
    /// @param text     подпись кнопки
    /// @param callback callback-данные
    /// @return кнопка
    public Button button(String text, String callback) {
        return keyboards.button(text, callback);
    }

    /// Создаёт строку кнопок.
    ///
    /// @param buttons кнопки строки
    /// @return строка клавиатуры
    public List<Button> row(Button... buttons) {
        return keyboards.row(buttons);
    }

    /// Создаёт клавиатуру с одной кнопкой в строке.
    ///
    /// @param buttons кнопки клавиатуры
    /// @return строки клавиатуры
    public List<List<Button>> choices(Button... buttons) {
        return keyboards.choices(buttons);
    }

    /// Добавляет кнопку в строку клавиатуры.
    ///
    /// @param rows   строки клавиатуры
    /// @param button кнопка
    /// @param size   максимальное число кнопок в строке
    public void addButton(List<List<Button>> rows, Button button, int size) {
        keyboards.addButton(rows, button, size);
    }

    /// Форматирует день смены, например «Пн, 19 окт.».
    ///
    /// @param date день смены
    /// @return сокращённый день недели и дата
    public String dayAndDate(@NotNull LocalDate date) {
        String shortDate = formatter.shortDate(date);
        String withoutDot = shortDate.endsWith(".")
                ? shortDate.substring(0, shortDate.length() - 1) : shortDate;
        return formatter.dayName(date.getDayOfWeek()) + ", " + withoutDot;
    }

    /// Форматирует название смены, например «Центр», Пн, 19 окт.
    ///
    /// @param base база смены
    /// @param date день смены
    /// @return название базы и день
    public String shiftTitle(@NotNull Base base, @NotNull LocalDate date) {
        return BASE_OPEN + base.name() + TITLE_SEPARATOR + dayAndDate(date);
    }

    /// Форматирует короткое название смены без слова «База».
    ///
    /// @param base база смены
    /// @param date день смены
    /// @return название базы в кавычках и день
    public String shiftName(@NotNull Base base, @NotNull LocalDate date) {
        return "«" + base.name() + TITLE_SEPARATOR + dayAndDate(date);
    }

    /// Формирует текст предложения смены.
    ///
    /// @param base база смены
    /// @param date день смены
    /// @return текст предложения
    public String offerText(@NotNull Base base, @NotNull LocalDate date) {
        return "Вам предложена смена: " + LOWERCASE_BASE_OPEN + base.name() + TITLE_SEPARATOR
                + dayAndDate(date);
    }

    /// Формирует текст следующего предложения смены.
    ///
    /// @param base база смены
    /// @param date день смены
    /// @return текст следующего предложения
    public String nextOfferText(@NotNull Base base, @NotNull LocalDate date) {
        return "Следующая: " + LOWERCASE_BASE_OPEN + base.name() + TITLE_SEPARATOR + dayAndDate(date);
    }

    /// Формирует приглашение назначить администратора.
    ///
    /// @param base база смены
    /// @param date день смены
    /// @return текст приглашения
    public String assignmentPrompt(@NotNull Base base, @NotNull LocalDate date) {
        return BASE_OPEN + base.name() + "». Назначьте администратора на " + dayAndDate(date) + ":";
    }

    /// Возвращает имя администратора для сообщений.
    ///
    /// @param admin администратор
    /// @return имя пользователя или идентификатор
    public String adminName(@NotNull User admin) {
        return admin.displayName();
    }

    /// Формирует список дней без администратора по базам.
    ///
    /// @param gaps дни без администратора
    /// @return текст списка или сообщение об отсутствии таких дней
    public String uncoveredText(@NotNull List<ShiftGap> gaps) {
        if (gaps.isEmpty()) {
            return "Дней без администратора нет.";
        }
        Map<Base, List<String>> datesByBase = new LinkedHashMap<>();
        for (ShiftGap gap : gaps) {
            datesByBase.computeIfAbsent(gap.base(), ignored -> new ArrayList<>()).add(dayAndDate(gap.date()));
        }
        StringBuilder text = new StringBuilder("Остались дни без администратора:");
        for (Map.Entry<Base, List<String>> entry : datesByBase.entrySet()) {
            text.append("\n").append(BASE_OPEN).append(entry.getKey().name()).append("»: ")
                    .append(String.join("; ", entry.getValue()));
        }
        return text.toString();
    }
}
