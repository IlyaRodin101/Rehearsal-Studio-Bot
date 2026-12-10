package ru.urfu.echobot.service.shift;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.urfu.echobot.bot.Bot;

/// Запускает периодические задачи смен в фоновом демон-потоке.
public final class ShiftScheduler implements AutoCloseable {
    /// Интервал между запусками в секундах.
    private static final long PERIOD_SECONDS = 60;
    /// Задержка первого запуска: задачи выполняются сразу после старта.
    private static final long INITIAL_DELAY_SECONDS = 0;
    /// Имя фонового потока.
    private static final String THREAD_NAME = "shift-scheduler";

    /// Журнал планировщика.
    private final Logger logger = LoggerFactory.getLogger(ShiftScheduler.class);
    /// Пул периодических задач.
    private final ScheduledExecutorService executor;

    /// Создаёт планировщик с одним демон-потоком.
    public ShiftScheduler() {
        executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, THREAD_NAME);
            thread.setDaemon(true);
            return thread;
        });
    }

    /// Запускает задачу сразу и затем каждую минуту.
    ///
    /// @param bot  бот для отправки
    /// @param task задача одного тика
    public void start(Bot bot, Consumer<Bot> task) {
        executor.scheduleWithFixedDelay(() -> runSafely(bot, task), INITIAL_DELAY_SECONDS,
                PERIOD_SECONDS, TimeUnit.SECONDS);
    }

    /// Выполняет один тик, не останавливая следующие при ошибке.
    ///
    /// @param bot  бот для отправки
    /// @param task задача одного тика
    private void runSafely(Bot bot, Consumer<Bot> task) {
        try {
            task.accept(bot);
        } catch (RuntimeException exception) {
            logger.error("Ошибка фоновых задач смен", exception);
        }
    }

    /// Останавливает планировщик.
    @Override
    public void close() {
        executor.shutdownNow();
    }
}
