package ru.urfu.echobot.service.shift;

import java.time.LocalDate;
import org.jetbrains.annotations.NotNull;
import ru.urfu.echobot.model.Base;

/// День базы, на который не назначен ни один администратор.
///
/// @param base база без администратора
/// @param date день без администратора
public record ShiftGap(@NotNull Base base, @NotNull LocalDate date) {
}
