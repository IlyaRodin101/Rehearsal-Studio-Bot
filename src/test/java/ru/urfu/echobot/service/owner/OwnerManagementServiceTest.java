package ru.urfu.echobot.service.owner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.DayOfWeek;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.urfu.echobot.bot.DummyBot;
import ru.urfu.echobot.model.Base;
import ru.urfu.echobot.model.OpeningHours;
import ru.urfu.echobot.model.Room;
import ru.urfu.echobot.model.UserRole;
import ru.urfu.echobot.repository.SqliteBaseRepository;
import ru.urfu.echobot.repository.SqliteDatabase;
import ru.urfu.echobot.repository.SqliteRoomRepository;
import ru.urfu.echobot.repository.SqliteUserRepository;
import ru.urfu.echobot.service.Button;

/// Tests owner access controls and configuration flows.
final class OwnerManagementServiceTest {
    private static final long OWNER = 101;
    private static final long OTHER_OWNER = 102;

    @TempDir
    private Path temporaryDirectory;
    private SqliteBaseRepository bases;
    private SqliteRoomRepository rooms;
    private SqliteDatabase database;
    private SqliteUserRepository users;
    private OwnerManagementService service;
    private DummyBot bot;

    @BeforeEach
    void setUp() {
        Map<DayOfWeek, OpeningHours> schedule = new EnumMap<>(DayOfWeek.class);
        schedule.put(DayOfWeek.MONDAY, new OpeningHours(9, 24));
        database = new SqliteDatabase(temporaryDirectory.resolve("bookings.db").toString());
        bases = new SqliteBaseRepository(database);
        rooms = new SqliteRoomRepository(database);
        users = new SqliteUserRepository(database);
        users.syncOwners(Set.of(OWNER, OTHER_OWNER));
        Base base = bases.save(new Base(0, OWNER, "Центр", "Ленина, 1",
                "Europe/Moscow", 2, "Оборудование", schedule));
        rooms.save(new Room(0, base.id(), "Зал 1", false));
        service = new OwnerManagementService(bases, rooms, users);
        bot = new DummyBot();
    }

    @Test
    void ownerCanCreateBaseWithScheduleAndRooms() {
        press(OWNER, "owner:add");
        type(OWNER, "Север");
        type(OWNER, "Ленина, 15");
        press(OWNER, "owner:timezone:default");
        for (int day = 0; day < 6; day++) {
            press(OWNER, "owner:setopen:9");
            press(OWNER, "owner:setclose:24");
        }
        press(OWNER, "owner:off");
        type(OWNER, "Студия");
        press(OWNER, "owner:newrequired:yes");
        press(OWNER, "owner:newroom:done");
        press(OWNER, "owner:lead:2");
        type(OWNER, "Барабаны");

        Base created = bases.findByOwnerId(OWNER).stream()
                .filter(base -> "Север".equals(base.name())).findFirst().orElseThrow();
        assertEquals(2, created.bookingLeadHours());
        assertEquals("Europe/Moscow", created.timezone());
        assertEquals(6, created.openingHours().size());
        assertFalse(created.openingHours().containsKey(DayOfWeek.SUNDAY));
        assertEquals(1, rooms.findByBaseId(created.id()).size());
        assertTrue(rooms.findByBaseId(created.id()).getFirst().commentRequired());
        assertEquals("База «Север» создана.", bot.lastMessage().text());
    }

    @Test
    void ownerCanChangeDefaultTimezoneAndInvalidInputShowsExample() {
        press(OWNER, "owner:add");
        type(OWNER, "Север");
        type(OWNER, "Ленина, 15");
        press(OWNER, "owner:timezone:change");

        type(OWNER, "invalid-timezone");
        assertEquals("Неверный формат часового пояса. Пример: Europe/Moscow.",
                bot.lastMessage().text());

        type(OWNER, "Europe/Berlin");
        assertEquals("Пн. Час открытия:", bot.lastMessage().text());
    }

    @Test
    void ownerCanEditBaseAndAddToggleAndDeleteRooms() {
        press(OWNER, "owner:base:1");
        press(OWNER, "owner:edit:name");
        type(OWNER, "Центр обновлён");
        assertEquals("Центр обновлён", bases.findById(1).orElseThrow().name());

        press(OWNER, "owner:rooms");
        press(OWNER, "owner:addroom");
        type(OWNER, "Студия");
        press(OWNER, "owner:newrequired:yes");
        Room room = rooms.findByBaseId(1).stream()
                .filter(item -> "Студия".equals(item.name())).findFirst().orElseThrow();
        assertTrue(room.commentRequired());

        press(OWNER, "owner:room:" + room.id());
        press(OWNER, "owner:toggle:" + room.id());
        assertFalse(rooms.findById(room.id()).orElseThrow().commentRequired());
        press(OWNER, "owner:delete:" + room.id());
        assertTrue(rooms.findById(room.id()).orElseThrow().active());
        press(OWNER, "owner:deleteyes:" + room.id());
        assertFalse(rooms.findById(room.id()).orElseThrow().active());
        assertEquals(1, rooms.findByBaseId(1).size());
    }

    @Test
    void ownerCannotModifyAnotherOwnersBase() {
        service.handleCallback(OTHER_OWNER, "owner:base:1".split(":"), bot);

        assertEquals("Действие недоступно.", bot.lastMessage().text());
        assertEquals("Центр", bases.findById(1).orElseThrow().name());
    }

    @Test
    void ownerCanDeleteOwnBaseAfterConfirmation() {
        press(OWNER, "owner:base:1");
        assertTrue(bot.lastMessage().keyboard().stream()
                .flatMap(List::stream)
                .anyMatch(button -> "Удалить базу".equals(button.text())));

        press(OWNER, "owner:deletebase:1");
        assertTrue(bot.lastMessage().text().contains("вместе со всеми залами и записями"));
        press(OWNER, "owner:deletebaseyes:1");

        assertTrue(bases.findById(1).isEmpty());
        assertEquals("База «Центр» удалена.", bot.lastMessage().text());
    }

    @Test
    void ownerCanChangeCancellationRulesOfOwnBase() {
        press(OWNER, "owner:base:1");
        assertTrue(bot.lastMessage().keyboard().stream()
                .flatMap(List::stream)
                .anyMatch(button -> "Правила отмены".equals(button.text())));

        press(OWNER, "owner:cancelrules");
        assertTrue(lastText().contains("бесплатная отмена не позднее чем за 48 часов, неустойка 100%"));
        press(OWNER, "owner:cancelhoursset:24");
        assertEquals(24, bases.findById(1).orElseThrow().freeCancellationHours());

        press(OWNER, "owner:cancelpenalty");
        press(OWNER, "owner:cancelpenaltyset:50");
        assertEquals(50, bases.findById(1).orElseThrow().penaltyPercent());
        assertTrue(lastText().contains("не позднее чем за 24 часов, неустойка 50%"));
    }

    /// Владелец добавляет администратора по имени пользователя и удаляет его из списка.
    @Test
    void ownerCanAddAndRemoveAdministratorByUsername() {
        users.remember(200, "@Ivan_Admin");
        OwnerManagementService adminService = new OwnerManagementService(bases, rooms, users);

        adminService.handleCallback(OWNER, "owner:admins".split(":"), bot);
        assertEquals("Администраторов пока нет.", lastText());

        adminService.handleCallback(OWNER, "owner:adminadd".split(":"), bot);
        assertTrue(lastText().startsWith("Введите имя пользователя"));
        adminService.handleText(OWNER, "@ivan_admin", bot);
        assertEquals(UserRole.ADMIN, users.roleOf(200));
        assertTrue(lastText().contains("Администратор @ivan_admin добавлен."));
        assertTrue(lastText().contains("Администраторы: @ivan_admin."));

        adminService.handleCallback(OWNER, "owner:adminremove".split(":"), bot);
        String callback = bot.lastMessage().keyboard().stream().flatMap(List::stream)
                .filter(button -> "@ivan_admin".equals(button.text()))
                .map(Button::data)
                .findFirst()
                .orElseThrow();
        adminService.handleCallback(OWNER, callback.split(":"), bot);
        assertEquals(UserRole.USER, users.roleOf(200));
        assertTrue(lastText().contains("Администратор @ivan_admin удалён."));
    }

    /// Имя пользователя, который не писал боту, нельзя добавить в администраторы.
    @Test
    void ownerCannotAddUnknownAdministrator() {
        OwnerManagementService adminService = new OwnerManagementService(bases, rooms, ownerOnlyUsers());

        adminService.handleCallback(OWNER, "owner:adminadd".split(":"), bot);
        adminService.handleText(OWNER, "@unknown_user", bot);

        assertTrue(lastText().startsWith("Не удалось найти @unknown_user"));
        assertTrue(lastText().contains("написать боту /start"));
    }

    /// Не владелец не может открыть список администраторов.
    @Test
    void nonOwnerCannotManageAdministrators() {
        OwnerManagementService adminService = new OwnerManagementService(bases, rooms, ownerOnlyUsers());

        adminService.handleCallback(OTHER_OWNER, "owner:admins".split(":"), bot);

        assertEquals("Действие недоступно.", lastText());
    }

    /// Администратор не может удалить ни другого администратора, ни владельца.
    @Test
    void administratorCannotRemoveAdministratorsOrOwner() {
        SqliteUserRepository repo = ownerOnlyUsers();
        repo.remember(300, "ivan_admin");
        repo.assignRole(300, UserRole.ADMIN);
        repo.remember(200, "anna_admin");
        repo.assignRole(200, UserRole.ADMIN);
        OwnerManagementService adminService = new OwnerManagementService(bases, rooms, repo);

        adminService.handleCallback(300, "owner:adminremove:200".split(":"), bot);
        assertEquals("Действие недоступно.", lastText());

        adminService.handleCallback(300, ("owner:adminremove:" + OWNER).split(":"), bot);
        assertEquals("Действие недоступно.", lastText());

        assertEquals(UserRole.ADMIN, repo.roleOf(200));
        assertEquals(UserRole.OWNER, repo.roleOf(OWNER));
    }

    /// Возвращает хранилище пользователей, где владельцем назначен только основной владелец.
    ///
    /// @return хранилище с одним владельцем
    private SqliteUserRepository ownerOnlyUsers() {
        SqliteUserRepository ownerOnly = new SqliteUserRepository(database);
        ownerOnly.syncOwners(Set.of(OWNER));
        return ownerOnly;
    }

    @Test
    void ownerCannotDeleteAnotherOwnersBase() {
        press(OWNER, "owner:base:1");

        service.handleCallback(OTHER_OWNER, "owner:deletebase:1".split(":"), bot);

        assertEquals("Действие недоступно.", bot.lastMessage().text());
        assertTrue(bases.findById(1).isPresent());
    }

    private String lastText() {
        return bot.lastMessage().text();
    }

    private void press(long userId, String data) {
        service.handleCallback(userId, data.split(":"), bot);
    }

    private void type(long userId, String value) {
        service.handleText(userId, value, bot);
    }
}
