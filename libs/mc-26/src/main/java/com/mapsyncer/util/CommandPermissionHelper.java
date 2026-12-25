package com.mapsyncer.util;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;

import java.util.function.Predicate;

/** G4 — {@code Commands.hasPermission(PermissionCheck)} API (26.x). */
public final class CommandPermissionHelper {

    /**
     * Same check as {@code Commands.LEVEL_GAMEMASTERS} in 26.1 to 26.3.
     * 26.4 removed that constant, so it is built here to compile on every 26.x version.
     */
    private static final PermissionCheck GAMEMASTERS = new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER);

    private CommandPermissionHelper() {}

    public static Predicate<CommandSourceStack> admin() {
        return Commands.hasPermission(GAMEMASTERS);
    }
}
