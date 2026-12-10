package ru.urfu.echobot.service.shift;

import java.time.LocalDate;
import org.jetbrains.annotations.NotNull;
import ru.urfu.echobot.model.Base;

/// День одной базы, на который назначается администратор.
///
/// @param base база смены
/// @param date день смены
public record ShiftSlot(@NotNull Base base, @NotNull LocalDate date) {
}
