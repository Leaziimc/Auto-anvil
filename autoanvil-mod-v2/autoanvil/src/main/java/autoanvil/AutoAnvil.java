package autoanvil;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.AnvilScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

public class AutoAnvil implements ClientModInitializer {
    // ===== Einstellungen =====
    private static final int DELAY = 10;       // Ticks zwischen Aktionen (20 = 1 s)

    private record Wanted(RegistryKey<Enchantment> key, int level) {}

    private static final List<Wanted> BOOKS = List.of(
            new Wanted(Enchantments.PROTECTION, 4),
            new Wanted(Enchantments.UNBREAKING, 3),
            new Wanted(Enchantments.MENDING, 1));
    // =========================

    private enum State { OFF, OPEN, PICK, ADD_BOOK, TAKE, MOVE }

    private State state = State.OFF;
    private BlockHitResult anvil;
    private int wait, armorSlot, bookIndex;
    private final List<Integer> books = new ArrayList<>();

    @Override
    public void onInitializeClient() {
        KeyBinding key = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "AutoAnvil Start", GLFW.GLFW_KEY_J, "AutoAnvil"));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (key.wasPressed()) start(client);
            if (state == State.OFF) return;
            if (client.player == null) { state = State.OFF; return; }
            if (wait-- > 0) return;
            wait = DELAY;
            tick(client);
        });
    }

    private void start(MinecraftClient client) {
        if (client.crosshairTarget instanceof BlockHitResult hit && client.world != null
                && client.world.getBlockState(hit.getBlockPos()).getBlock().getTranslationKey().contains("anvil")) {
            anvil = hit;
            state = State.OPEN;
            wait = 0;
        } else {
            stop(client, "Schau beim Start auf einen Amboss.");
        }
    }

    private void stop(MinecraftClient client, String reason) {
        state = State.OFF;
        if (client.player == null) return;
        if (client.player.currentScreenHandler instanceof AnvilScreenHandler) client.player.closeHandledScreen();
        client.player.sendMessage(Text.literal("[AutoAnvil] " + reason), false);
    }

    private void tick(MinecraftClient client) {
        var player = client.player;
        switch (state) {
            case OPEN -> {
                client.interactionManager.interactBlock(player, Hand.MAIN_HAND, anvil);
                state = State.PICK;
            }
            default -> anvilTick(client);
        }
    }

    private void anvilTick(MinecraftClient client) {
        // Esc schließt den Amboss und stoppt damit die Mod
        if (!(client.player.currentScreenHandler instanceof AnvilScreenHandler anvilHandler)) {
            stop(client, "Amboss nicht offen. Gestoppt.");
            return;
        }
        switch (state) {
            case PICK -> {
                if (!findItems(anvilHandler)) { stop(client, "Fertig: keine Rüstung oder nicht genug Bücher mehr."); return; }
                move(client, armorSlot, 0);
                bookIndex = 0;
                state = State.ADD_BOOK;
            }
            case ADD_BOOK -> {
                move(client, books.get(bookIndex), 1);
                state = State.TAKE;
            }
            case TAKE -> {
                boolean xpOk = client.player.isCreative() || client.player.experienceLevel >= anvilHandler.getLevelCost();
                if (anvilHandler.getSlot(2).getStack().isEmpty() || !xpOk) { stop(client, "Zu wenig XP oder zu teuer."); return; }
                move(client, 2, armorSlot);
                bookIndex++;
                state = State.MOVE;
            }
            case MOVE -> {
                if (bookIndex < books.size()) {
                    move(client, armorSlot, 0);
                    state = State.ADD_BOOK;
                    return;
                }
                state = State.PICK; // nächstes Rüstungsteil
            }
            default -> {}
        }
    }

    private boolean findItems(AnvilScreenHandler handler) {
        armorSlot = -1;
        books.clear();
        for (int i = 3; i < 39; i++) {
            ItemStack s = handler.getSlot(i).getStack();
            if (s.isIn(ItemTags.ARMOR_ENCHANTABLE) && !s.hasEnchantments()) { armorSlot = i; break; }
        }
        for (Wanted w : BOOKS) {
            for (int i = 3; i < 39; i++) {
                if (!books.contains(i) && matches(handler.getSlot(i).getStack(), w)) { books.add(i); break; }
            }
        }
        return armorSlot >= 0 && books.size() == BOOKS.size();
    }

    private boolean matches(ItemStack stack, Wanted w) {
        if (!stack.isOf(Items.ENCHANTED_BOOK)) return false;
        ItemEnchantmentsComponent c = stack.getOrDefault(DataComponentTypes.STORED_ENCHANTMENTS, ItemEnchantmentsComponent.DEFAULT);
        for (RegistryEntry<Enchantment> e : c.getEnchantments()) {
            if (e.matchesKey(w.key()) && c.getLevel(e) >= w.level()) return true;
        }
        return false;
    }

    private void move(MinecraftClient client, int from, int to) {
        click(client, from, 0, SlotActionType.PICKUP);
        click(client, to, 0, SlotActionType.PICKUP);
    }

    private void click(MinecraftClient client, int slot, int button, SlotActionType type) {
        client.interactionManager.clickSlot(client.player.currentScreenHandler.syncId, slot, button, type, client.player);
    }
}
