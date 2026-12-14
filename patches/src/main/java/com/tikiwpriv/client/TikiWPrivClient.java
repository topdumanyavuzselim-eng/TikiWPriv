package com.tikiwpriv.client;

import com.tikiwpriv.client.mixin.HandledScreenAccessor;
import com.tikiwpriv.client.mixin.ScreenAccessor;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ShulkerBoxScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import java.util.ArrayDeque;
import java.util.Queue;

/** Client entrypoint. All actions are sent through vanilla slot-click packets. */
public final class TikiWPrivClient implements ClientModInitializer {
    private static final Queue<QueuedClick> CLICK_QUEUE = new ArrayDeque<>();
    private static KeyBinding settingsKey;

    @Override
    public void onInitializeClient() {
        TikiWPrivConfig.load();
        settingsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.tikiwpriv.open_settings", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_O,
                "category.tikiwpriv"));
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (!(screen instanceof HandledScreen<?> handled) || client.player == null || !isSupported(handled)) return;
            TikiWPrivConfig.Data cfg = TikiWPrivConfig.get();
            int width = cfg.buttonWidth, height = cfg.buttonHeight;
            int visibleCount = (cfg.takeAllEnabled ? 1 : 0) + (cfg.dropAllEnabled ? 1 : 0) + (cfg.dropTrashEnabled ? 1 : 0);
            if (visibleCount == 0) return;
            int x = Math.max(2, Math.min(scaledWidth - width - 2, scaledWidth / 2 + 92 + cfg.offsetX));
            int y = Math.max(2, Math.min(scaledHeight - (visibleCount * height + (visibleCount - 1) * cfg.gap) - 2, scaledHeight / 2 + cfg.offsetY));
            int index = 0;
            if (cfg.takeAllEnabled) {
                int by = y + index++ * (height + cfg.gap);
                ((ScreenAccessor) screen).tikiwpriv$addDrawableChild(net.minecraft.client.gui.widget.ButtonWidget.builder(Text.literal(cfg.takeAllLabel), b -> enqueue(handled, Action.TAKE)).dimensions(x, by, width, height).build());
            }
            if (cfg.dropAllEnabled) {
                int by = y + index++ * (height + cfg.gap);
                ((ScreenAccessor) screen).tikiwpriv$addDrawableChild(net.minecraft.client.gui.widget.ButtonWidget.builder(Text.literal(cfg.dropAllLabel), b -> enqueue(handled, Action.DROP)).dimensions(x, by, width, height).build());
            }
            if (cfg.dropTrashEnabled) {
                int by = y + index * (height + cfg.gap);
                ((ScreenAccessor) screen).tikiwpriv$addDrawableChild(net.minecraft.client.gui.widget.ButtonWidget.builder(Text.literal(cfg.dropTrashLabel), b -> enqueue(handled, Action.TRASH)).dimensions(x, by, width, height).build());
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (settingsKey.wasPressed()) client.setScreen(new TikiWPrivSettingsScreen(client.currentScreen));
            processOneClick(client);
        });
    }

    private static boolean isSupported(HandledScreen<?> screen) {
        ScreenHandler handler = ((HandledScreenAccessor) screen).tikiwpriv$getHandler();
        return handler instanceof GenericContainerScreenHandler || handler instanceof ShulkerBoxScreenHandler;
    }
    private static void enqueue(HandledScreen<?> screen, Action action) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.interactionManager == null) return;
        ScreenHandler handler = ((HandledScreenAccessor) screen).tikiwpriv$getHandler();
        int storageSlots = getStorageSlotCount(handler), queued = 0;
        CLICK_QUEUE.clear();
        for (int slotId = 0; slotId < storageSlots; slotId++) {
            ItemStack stack = handler.getSlot(slotId).getStack();
            if (stack.isEmpty()) continue;
            if (action != Action.TAKE && TikiWPrivConfig.isProtected(stack)) continue;
            if (action == Action.TRASH && !TikiWPrivConfig.isTrash(stack)) continue;
            CLICK_QUEUE.add(new QueuedClick(handler.syncId, slotId, action)); queued++;
        }
        client.player.sendMessage(Text.literal("[TikiWPriv] Queued " + queued + " storage slot action(s)."), true);
    }
    private static void processOneClick(MinecraftClient client) {
        if (CLICK_QUEUE.isEmpty() || client.player == null || client.interactionManager == null) return;
        if (!(client.currentScreen instanceof HandledScreen<?> handled)) { CLICK_QUEUE.clear(); return; }
        QueuedClick click = CLICK_QUEUE.poll();
        ScreenHandler handler = client.player.currentScreenHandler;
        if (handler == null || handler.syncId != click.syncId || ((HandledScreenAccessor) handled).tikiwpriv$getHandler() != handler || click.slotId < 0 || click.slotId >= getStorageSlotCount(handler)) { CLICK_QUEUE.clear(); return; }
        ItemStack current = handler.getSlot(click.slotId).getStack();
        if (current.isEmpty()) return;
        if (click.action != Action.TAKE && TikiWPrivConfig.isProtected(current)) return;
        if (click.action == Action.TRASH && !TikiWPrivConfig.isTrash(current)) return;
        int button = click.action == Action.TAKE ? 0 : 1;
        SlotActionType type = click.action == Action.TAKE ? SlotActionType.QUICK_MOVE : SlotActionType.THROW;
        client.interactionManager.clickSlot(handler.syncId, click.slotId, button, type, client.player);
    }
    private static int getStorageSlotCount(ScreenHandler handler) { return Math.max(0, handler.slots.size() - 36); }
    private enum Action { TAKE, DROP, TRASH }
    private record QueuedClick(int syncId, int slotId, Action action) {}
}
