package attrium.ru.api.module.impl.combat;

import attrium.ru.api.events.annotation.SubscribeEvent;
import attrium.ru.api.events.impl.PacketEvent;
import attrium.ru.api.events.impl.TickEvent;
import attrium.ru.api.module.Module;
import attrium.ru.api.module.ModuleCategory;
import attrium.ru.api.settings.impl.BooleanSetting;
import attrium.ru.api.settings.impl.ModeSetting;
import attrium.ru.api.settings.impl.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.lang.reflect.Field;
import java.util.concurrent.ThreadLocalRandom;

public class AutoTotem extends Module {

    private static final int STATE_IDLE = 0;
    private static final int STATE_REACTION_WAIT = 1;
    private static final int STATE_OPEN_INVENTORY = 2;
    private static final int STATE_ACTION_WAIT = 3;
    private static final int STATE_CLICK_SECOND_STEP = 4;
    private static final int STATE_CLOSE_WAIT = 5;

    private static final int OFFHAND_SLOT = 45;
    private static final int OFFHAND_SWAP_BUTTON = 40;
    private static final byte TOTEM_POP_EVENT_ID = 35;

    private static final Field HOVERED_SLOT_FIELD = resolveHoveredSlotField();

    private final ModeSetting mode = register(new ModeSetting(
            "Mode",
            "Legit (opens real inventory), Hover (manual inventory assist), or Silent (packet swap)",
            "Legit", "Legit", "Hover", "Silent"
    ));
    private final ModeSetting swapMethod = register(new ModeSetting(
            "Swap Method",
            "Offhand Key (F) 1-click SWAP (button 40) or 2-step Click & Move PICKUP",
            "Offhand Key (F)", "Offhand Key (F)", "Click & Move"
    ));
    private final NumberSetting minReactionDelayMs = register(new NumberSetting(
            "Min Reaction Delay (ms)",
            "Minimum milliseconds before reacting to a totem pop or low-health trigger",
            50.0D, 0.0D, 300.0D, 5.0D
    ));
    private final NumberSetting maxReactionDelayMs = register(new NumberSetting(
            "Max Reaction Delay (ms)",
            "Maximum milliseconds before reacting to a totem pop or low-health trigger",
            150.0D, 0.0D, 300.0D, 5.0D
    ));
    private final NumberSetting minActionDelayMs = register(new NumberSetting(
            "Min Action Delay (ms)",
            "Minimum milliseconds between opening inventory, clicking totem, and closing",
            50.0D, 0.0D, 250.0D, 5.0D
    ));
    private final NumberSetting maxActionDelayMs = register(new NumberSetting(
            "Max Action Delay (ms)",
            "Maximum milliseconds between opening inventory, clicking totem, and closing",
            100.0D, 0.0D, 250.0D, 5.0D
    ));
    private final NumberSetting healthThreshold = register(new NumberSetting(
            "Health Threshold",
            "Equip totem if health + absorption drops at or below this value",
            12.0D, 1.0D, 20.0D, 0.5D
    ));
    private final BooleanSetting autoClose = register(new BooleanSetting(
            "Auto Close",
            "Automatically close the inventory screen after equipping a totem in Legit/Hover modes",
            true
    ));

    private int state = STATE_IDLE;
    private long actionReadyAtMs = 0L;
    private int targetContainerSlot = -1;
    private boolean openedScreenOurselves = false;
    private boolean popTriggered = false;
    private long hoverReadyAtMs = -1L;

    public AutoTotem() {
        super("AutoTotem", "Multi-mode AutoTotem (Legit, Hover, Silent) with ms timing", ModuleCategory.COMBAT);
        attriumTotemInstance = this;
    }

    @Override
    protected void onEnable() {
        resetState();
    }

    @Override
    protected void onDisable() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.player != null && mc.gameMode != null) {
            returnCarriedStackSafely(mc);
            if (openedScreenOurselves && mc.screen instanceof InventoryScreen) {
                mc.player.closeContainer();
            }
        }
        resetState();
    }

    private void resetState() {
        this.state = STATE_IDLE;
        this.actionReadyAtMs = 0L;
        this.targetContainerSlot = -1;
        this.openedScreenOurselves = false;
        this.popTriggered = false;
        this.hoverReadyAtMs = -1L;
    }

    @SubscribeEvent
    public void onPacket(PacketEvent event) {
        if (!this.isEnabled() || event == null || event.isSend()) {
            return;
        }
        Packet<?> packet = event.getPacket();
        if (packet instanceof ClientboundEntityEventPacket entityEvent) {
            if (entityEvent.getEventId() != TOTEM_POP_EVENT_ID) {
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.player == null || mc.level == null) {
                return;
            }
            if (entityEvent.getEntity(mc.level) == mc.player) {
                this.popTriggered = true;
            }
        }
    }

    @SubscribeEvent
    public void onTick(TickEvent.Pre event) {
        if (MaceTarget.ActionManager.getInstance().isHigherPriorityBusy(MaceTarget.ActionManager.PRIO_TOTEM)) {
            return;
        }
        if (!this.isEnabled()) {
            return;
        }
        Minecraft mc = event != null ? event.getClient() : Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null || mc.gameMode == null) {
            resetState();
            return;
        }

        long nowMs = System.currentTimeMillis();
        if (hasTotemInOffhand(mc)) {
            this.popTriggered = false;
            if (state == STATE_CLOSE_WAIT) {
                tickCloseWait(mc, nowMs);
            } else if (state != STATE_IDLE) {
                returnCarriedStackSafely(mc);
                resetState();
            }
            return;
        }

        String activeMode = mode.getValue();
        if ("Hover".equalsIgnoreCase(activeMode)) {
            tickHoverMode(mc, nowMs);
        } else if ("Silent".equalsIgnoreCase(activeMode)) {
            tickSilentMode(mc, nowMs);
        } else {
            tickLegitMode(mc, nowMs);
        }
    }

    private void tickLegitMode(Minecraft mc, long nowMs) {
        switch (state) {
            case STATE_IDLE -> {
                if (!shouldTriggerRefill(mc)) {
                    return;
                }
                int slot = findTotemContainerSlot(mc);
                if (slot == -1) {
                    popTriggered = false;
                    return;
                }
                targetContainerSlot = slot;
                actionReadyAtMs = nowMs + randomRangeMs(minReactionDelayMs.getValue(), maxReactionDelayMs.getValue());
                state = STATE_REACTION_WAIT;
            }
            case STATE_REACTION_WAIT -> {
                if (nowMs < actionReadyAtMs) {
                    return;
                }
                if (mc.screen != null && !(mc.screen instanceof InventoryScreen)) {
                    return;
                }
                state = STATE_OPEN_INVENTORY;
            }
            case STATE_OPEN_INVENTORY -> {
                if (!(mc.screen instanceof InventoryScreen)) {
                    mc.setScreen(new InventoryScreen(mc.player));
                    openedScreenOurselves = true;
                }
                actionReadyAtMs = nowMs + Math.max(45L, randomRangeMs(minActionDelayMs.getValue(), maxActionDelayMs.getValue()));
                state = STATE_ACTION_WAIT;
            }
            case STATE_ACTION_WAIT -> {
                if (!(mc.screen instanceof InventoryScreen)) {
                    returnCarriedStackSafely(mc);
                    resetState();
                    return;
                }
                if (nowMs < actionReadyAtMs) {
                    return;
                }
                targetContainerSlot = findTotemContainerSlot(mc);
                if (targetContainerSlot == -1) {
                    finishAndQueueClose(mc, nowMs);
                    return;
                }
                int syncId = mc.player.inventoryMenu.containerId;
                if (isOffhandKeySwap()) {
                    attriumMarkTotemClick(mc.gameMode).handleInventoryMouseClick(
                            syncId, targetContainerSlot, OFFHAND_SWAP_BUTTON, ClickType.SWAP, mc.player
                    );
                    finishAndQueueClose(mc, nowMs);
                } else {
                    attriumMarkTotemClick(mc.gameMode).handleInventoryMouseClick(
                            syncId, targetContainerSlot, 0, ClickType.PICKUP, mc.player
                    );
                    actionReadyAtMs = nowMs + Math.max(50L, randomRangeMs(minActionDelayMs.getValue(), maxActionDelayMs.getValue()));
                    state = STATE_CLICK_SECOND_STEP;
                }
            }
            case STATE_CLICK_SECOND_STEP -> {
                if (!(mc.screen instanceof InventoryScreen)) {
                    returnCarriedStackSafely(mc);
                    resetState();
                    return;
                }
                if (nowMs < actionReadyAtMs) {
                    return;
                }
                int syncId = mc.player.inventoryMenu.containerId;
                attriumMarkTotemClick(mc.gameMode).handleInventoryMouseClick(
                        syncId, OFFHAND_SLOT, 0, ClickType.PICKUP, mc.player
                );
                returnCarriedStackSafely(mc);
                finishAndQueueClose(mc, nowMs);
            }
            case STATE_CLOSE_WAIT -> tickCloseWait(mc, nowMs);
            default -> resetState();
        }
    }

    private void tickHoverMode(Minecraft mc, long nowMs) {
        if (!(mc.screen instanceof InventoryScreen invScreen)) {
            hoverReadyAtMs = -1L;
            if (state != STATE_IDLE) {
                returnCarriedStackSafely(mc);
                resetState();
            }
            return;
        }

        if (state == STATE_CLICK_SECOND_STEP) {
            if (nowMs < actionReadyAtMs) {
                return;
            }
            int syncId = mc.player.inventoryMenu.containerId;
            attriumMarkTotemClick(mc.gameMode).handleInventoryMouseClick(syncId, OFFHAND_SLOT, 0, ClickType.PICKUP, mc.player);
            returnCarriedStackSafely(mc);
            finishAndQueueClose(mc, nowMs);
            return;
        }

        if (state == STATE_CLOSE_WAIT) {
            tickCloseWait(mc, nowMs);
            return;
        }

        int slotToSwap = getHoveredTotemContainerSlot(invScreen);
        if (slotToSwap == -1) {
            if (hoverReadyAtMs < 0L) {
                hoverReadyAtMs = nowMs + randomRangeMs(minActionDelayMs.getValue(), maxActionDelayMs.getValue());
                return;
            }
            if (nowMs < hoverReadyAtMs) {
                return;
            }
            slotToSwap = findTotemContainerSlot(mc);
            if (slotToSwap == -1) {
                return;
            }
        }

        int syncId = mc.player.inventoryMenu.containerId;
        if (isOffhandKeySwap()) {
            attriumMarkTotemClick(mc.gameMode).handleInventoryMouseClick(
                    syncId, slotToSwap, OFFHAND_SWAP_BUTTON, ClickType.SWAP, mc.player
            );
            hoverReadyAtMs = -1L;
            finishAndQueueClose(mc, nowMs);
        } else {
            attriumMarkTotemClick(mc.gameMode).handleInventoryMouseClick(
                    syncId, slotToSwap, 0, ClickType.PICKUP, mc.player
            );
            hoverReadyAtMs = -1L;
            actionReadyAtMs = nowMs + Math.max(50L, randomRangeMs(minActionDelayMs.getValue(), maxActionDelayMs.getValue()));
            state = STATE_CLICK_SECOND_STEP;
        }
    }

    private void tickSilentMode(Minecraft mc, long nowMs) {
        if (mc.screen != null) {
            return;
        }

        switch (state) {
            case STATE_IDLE -> {
                if (!shouldTriggerRefill(mc)) {
                    return;
                }
                int slot = findTotemContainerSlot(mc);
                if (slot == -1) {
                    popTriggered = false;
                    return;
                }
                targetContainerSlot = slot;
                actionReadyAtMs = nowMs + randomRangeMs(minReactionDelayMs.getValue(), maxReactionDelayMs.getValue());
                state = STATE_REACTION_WAIT;
            }
            case STATE_REACTION_WAIT -> {
                if (nowMs < actionReadyAtMs) {
                    return;
                }
                targetContainerSlot = findTotemContainerSlot(mc);
                if (targetContainerSlot == -1) {
                    resetState();
                    return;
                }
                int syncId = mc.player.inventoryMenu.containerId;
                if (isOffhandKeySwap()) {
                    attriumMarkTotemClick(mc.gameMode).handleInventoryMouseClick(
                            syncId, targetContainerSlot, OFFHAND_SWAP_BUTTON, ClickType.SWAP, mc.player
                    );
                    sendSilentClosePacket(mc, syncId);
                    resetState();
                } else {
                    attriumMarkTotemClick(mc.gameMode).handleInventoryMouseClick(
                            syncId, targetContainerSlot, 0, ClickType.PICKUP, mc.player
                    );
                    actionReadyAtMs = nowMs + Math.max(50L, randomRangeMs(minActionDelayMs.getValue(), maxActionDelayMs.getValue()));
                    state = STATE_CLICK_SECOND_STEP;
                }
            }
            case STATE_CLICK_SECOND_STEP -> {
                if (nowMs < actionReadyAtMs) {
                    return;
                }
                int syncId = mc.player.inventoryMenu.containerId;
                attriumMarkTotemClick(mc.gameMode).handleInventoryMouseClick(
                        syncId, OFFHAND_SLOT, 0, ClickType.PICKUP, mc.player
                );
                returnCarriedStackSafely(mc);
                sendSilentClosePacket(mc, syncId);
                resetState();
            }
            default -> resetState();
        }
    }

    private void finishAndQueueClose(Minecraft mc, long nowMs) {
        popTriggered = false;
        if (Boolean.TRUE.equals(autoClose.getValue()) && mc.screen instanceof InventoryScreen) {
            actionReadyAtMs = nowMs + Math.max(45L, randomRangeMs(minActionDelayMs.getValue(), maxActionDelayMs.getValue()));
            state = STATE_CLOSE_WAIT;
        } else {
            returnCarriedStackSafely(mc);
            resetState();
        }
    }

    private void tickCloseWait(Minecraft mc, long nowMs) {
        if (nowMs < actionReadyAtMs) {
            return;
        }
        returnCarriedStackSafely(mc);
        if (Boolean.TRUE.equals(autoClose.getValue()) && mc.screen instanceof InventoryScreen) {
            mc.player.closeContainer();
        }
        resetState();
    }

    private void sendSilentClosePacket(Minecraft mc, int syncId) {
        if (mc.player.connection != null) {
            mc.player.connection.send(new ServerboundContainerClosePacket(syncId));
        }
    }

    private boolean shouldTriggerRefill(Minecraft mc) {
        if (popTriggered) {
            return true;
        }
        float totalHp = mc.player.getHealth() + mc.player.getAbsorptionAmount();
        return totalHp <= healthThreshold.getValue().floatValue();
    }

    private boolean hasTotemInOffhand(Minecraft mc) {
        return mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
    }

    private boolean isOffhandKeySwap() {
        return "Offhand Key (F)".equalsIgnoreCase(swapMethod.getValue());
    }

    private int findTotemContainerSlot(Minecraft mc) {
        for (int invSlot = 9; invSlot < 36; invSlot++) {
            ItemStack stack = mc.player.getInventory().getItem(invSlot);
            if (!stack.isEmpty() && stack.is(Items.TOTEM_OF_UNDYING)) {
                return invSlot;
            }
        }
        for (int invSlot = 0; invSlot < 9; invSlot++) {
            ItemStack stack = mc.player.getInventory().getItem(invSlot);
            if (!stack.isEmpty() && stack.is(Items.TOTEM_OF_UNDYING)) {
                return invSlot + 36;
            }
        }
        return -1;
    }

    private void returnCarriedStackSafely(Minecraft mc) {
        if (mc.player == null || mc.gameMode == null || mc.player.containerMenu == null) {
            return;
        }
        if (mc.player.containerMenu.getCarried().isEmpty()) {
            return;
        }
        int emptyContainerSlot = findEmptyContainerSlot(mc);
        if (emptyContainerSlot != -1) {
            attriumMarkTotemClick(mc.gameMode).handleInventoryMouseClick(
                    mc.player.inventoryMenu.containerId,
                    emptyContainerSlot,
                    0,
                    ClickType.PICKUP,
                    mc.player
            );
        }
    }

    private int findEmptyContainerSlot(Minecraft mc) {
        for (int invSlot = 9; invSlot < 36; invSlot++) {
            if (mc.player.getInventory().getItem(invSlot).isEmpty()) {
                return invSlot;
            }
        }
        for (int invSlot = 0; invSlot < 9; invSlot++) {
            if (mc.player.getInventory().getItem(invSlot).isEmpty()) {
                return invSlot + 36;
            }
        }
        return -1;
    }

    private int getHoveredTotemContainerSlot(InventoryScreen screen) {
        if (HOVERED_SLOT_FIELD == null || screen == null) {
            return -1;
        }
        try {
            Object val = HOVERED_SLOT_FIELD.get(screen);
            if (val instanceof Slot slot && slot.hasItem() && slot.getItem().is(Items.TOTEM_OF_UNDYING)) {
                int idx = slot.index;
                if (idx >= 9 && idx <= 44) {
                    return idx;
                }
            }
        } catch (IllegalAccessException ignored) {
        }
        return -1;
    }

    private static Field resolveHoveredSlotField() {
        for (Field f : AbstractContainerScreen.class.getDeclaredFields()) {
            if (Slot.class.isAssignableFrom(f.getType())) {
                f.setAccessible(true);
                return f;
            }
        }
        return null;
    }

    private long randomRangeMs(double minVal, double maxVal) {
        long lo = Math.max(0L, Math.round(Math.min(minVal, maxVal)));
        long hi = Math.max(0L, Math.round(Math.max(minVal, maxVal)));
        if (lo == hi) {
            return lo;
        }
        return ThreadLocalRandom.current().nextLong(lo, hi + 1L);
    }

    private static volatile AutoTotem attriumTotemInstance;
    private static volatile long attriumLastTotemBusyMs = 0L;

    private static MultiPlayerGameMode attriumMarkTotemClick(MultiPlayerGameMode gm) {
        attriumLastTotemBusyMs = System.currentTimeMillis();
        return gm;
    }

    public static boolean isTotemBusy() {
        AutoTotem inst = attriumTotemInstance;
        if (inst == null || !inst.isEnabled()) {
            return false;
        }
        return (System.currentTimeMillis() - attriumLastTotemBusyMs) <= 150L;
    }
}
