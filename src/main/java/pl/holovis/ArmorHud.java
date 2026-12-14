package pl.holovis;

import pl.holovis.gui.Ui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;

/**
 * Armor Status: cztery kafelki (hełm, napierśnik, spodnie, buty) z własnymi ikonkami w kolorze materiału,
 * procentem i paskiem wytrzymałości. Bez ikon z Minecrafta.
 */
public final class ArmorHud {
    private ArmorHud() {}

    private static final int TW = 34, TH = 44, GAP = 4;

    /** Puste sloty: oryginalne obrysy z ekwipunku Minecrafta (przyciemnione). */
    private static final net.minecraft.util.Identifier[] EMPTY = {
            net.minecraft.util.Identifier.ofVanilla("container/slot/helmet"),
            net.minecraft.util.Identifier.ofVanilla("container/slot/chestplate"),
            net.minecraft.util.Identifier.ofVanilla("container/slot/leggings"),
            net.minecraft.util.Identifier.ofVanilla("container/slot/boots"),
            net.minecraft.util.Identifier.ofVanilla("container/slot/sword")};
    private static final net.minecraft.item.Item[] PREVIEW = {
            net.minecraft.item.Items.DIAMOND_HELMET, net.minecraft.item.Items.NETHERITE_CHESTPLATE,
            net.minecraft.item.Items.IRON_LEGGINGS, net.minecraft.item.Items.GOLDEN_BOOTS, net.minecraft.item.Items.DIAMOND_SWORD};

    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private static int material(ItemStack st) {
        if (st == null || st.isEmpty()) return 0x5E6678;
        String p = Registries.ITEM.getId(st.getItem()).getPath();
        if (p.startsWith("netherite")) return 0x8A7486;
        if (p.startsWith("diamond")) return 0x4FE3E0;
        if (p.startsWith("iron")) return 0xDCE1E8;
        if (p.startsWith("golden")) return 0xF5C542;
        if (p.startsWith("chainmail")) return 0xA4ABB6;
        if (p.startsWith("leather")) return 0xB07A48;
        if (p.startsWith("turtle")) return 0x5CC86A;
        if (p.startsWith("stone")) return 0x9AA0A8;
        if (p.startsWith("wooden")) return 0xA87B4F;
        return HoloConfig.get().guiColor.rgb();
    }

    private static int count() { return HoloConfig.get().armorHands ? 5 : 4; }

    public static boolean visible() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return false;
        for (EquipmentSlot s : SLOTS) if (!mc.player.getEquippedStack(s).isEmpty()) return true;
        return false;
    }

    public static int[] size() {
        int n = count();
        return new int[]{n * TW + (n - 1) * GAP, TH};
    }

    /** Kolor wg wytrzymałości: zielony -> żółty -> czerwony. */
    private static int dur(float f) {
        return f > 0.5f ? Gfx.mix(0xFFD23C, 0x4CE07A, (f - 0.5f) * 2f) : Gfx.mix(0xFF3C4E, 0xFFD23C, f * 2f);
    }

    public static void draw(DrawContext ctx, int x, int y, boolean preview) {
        MinecraftClient mc = MinecraftClient.getInstance();
        int n = count();
        long now = System.currentTimeMillis();
        for (int i = 0; i < n; i++) {
            ItemStack st = ItemStack.EMPTY;
            if (mc.player != null) st = i < 4 ? mc.player.getEquippedStack(SLOTS[i]) : mc.player.getMainHandStack();
            if (preview && st.isEmpty()) {
                st = new ItemStack(PREVIEW[i]);
                st.setDamage((int) (st.getMaxDamage() * new float[]{0f, 0.38f, 0.73f, 0.91f, 0.2f}[i]));
            }
            boolean has = !st.isEmpty();
            int max = has ? st.getMaxDamage() : 0;
            float f = max > 0 ? 1f - st.getDamage() / (float) max : 1f;
            int mat = material(st);
            int dc = dur(f);
            int tx = x + i * (TW + GAP);

            // kafelek: ciemne szkło, delikatny obrys, poświata w kolorze materiału
            Ui.rrect(ctx, tx, y, TW, TH, 8, 0xD00B0B11);
            if (has) Ui.rrectV(ctx, tx, y, TW, 24, 8, Gfx.argb(mat, 0.20f), Gfx.argb(mat, 0f));
            Ui.outline(ctx, tx, y, TW, TH, 8, has ? Gfx.argb(mat, 0.25f) : 0x18FFFFFF);

            int ix = tx + (TW - 16) / 2, iy = y + 5;
            if (has) {
                ctx.drawItem(st, ix, iy);
                boolean low = max > 0 && f < 0.15f && (now / 350) % 2 == 0;
                String pct = max > 0 ? Math.round(f * 100) + "%" : "∞";
                Ui.text(ctx, pct, tx + (TW - Ui.width(pct)) / 2f, y + 24, low ? 0xFFFF5A5A : 0xFFF2F0F8);
                if (max > 0) {
                    float bx = tx + 6, bw = TW - 12, by = y + TH - 7;
                    Ui.rrect(ctx, bx, by, bw, 2.5f, 1.25f, 0x26FFFFFF);
                    Ui.rrect(ctx, bx, by, Math.max(2.5f, bw * f), 2.5f, 1.25f, 0xFF000000 | dc);
                }
            } else {
                ctx.drawGuiTexture(net.minecraft.client.render.RenderLayer::getGuiTextured, EMPTY[i], ix, iy, 16, 16, 0x55FFFFFF);
                Ui.text(ctx, "brak", tx + (TW - Ui.width("brak")) / 2f, y + 24, 0x806E6A85);
            }
        }
    }
}
