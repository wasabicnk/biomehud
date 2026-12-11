package com.example.biomehud;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.LightLayer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Biome HUD: client-side weather + biome indicator with an animated chibi character. */
public class BiomeHud implements ClientModInitializer {
    public static final String ID = "biomehud";
    static final int PW = 128, PH = 64, GROUND = 44, BAR = 20;
    static boolean openConfig = false;

    @Override
    public void onInitializeClient() {
        Cfg.load();

        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath(ID, "biome_hud"),
                (g, dt) -> Renderer.render(g, false));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            State.tick(client);
            if (openConfig) {
                openConfig = false;
                client.gui.setScreen(new ConfigScreen());
            }
        });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            LiteralArgumentBuilder<FabricClientCommandSource> root = LiteralArgumentBuilder.literal("biomehud");
            root.executes(c -> { openConfig = true; return 1; });
            root.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("toggle").executes(c -> {
                Cfg.I.enabled = !Cfg.I.enabled;
                Cfg.save();
                c.getSource().sendFeedback(Component.literal("Biome HUD: " + (Cfg.I.enabled ? "ON" : "OFF")));
                return 1;
            }));
            dispatcher.register(root);
        });
    }

    // ------------------------------------------------------------------ config
    static class Cfg {
        static Cfg I = new Cfg();
        private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
        boolean enabled = true;
        int anchor = 0;          // 0..8 = 3x3 grid (row-major from top-left)
        int offsetX = 4, offsetY = 4;
        int scale = 1;           // 1..3 (size of one art pixel in GUI pixels)
        boolean effects = true;  // rain/snow/particles
        boolean transitions = true;
        boolean idle = true;
        boolean showText = true;

        static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("biomehud.json"); }
        static void load() {
            try {
                Path f = file();
                if (Files.exists(f)) {
                    Cfg c = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), Cfg.class);
                    if (c != null) I = c;
                }
            } catch (Exception e) { e.printStackTrace(); }
            I.scale = Math.max(1, Math.min(3, I.scale));
            I.anchor = Math.max(0, Math.min(8, I.anchor));
        }
        static void save() {
            try { Files.writeString(file(), GSON.toJson(I), StandardCharsets.UTF_8); }
            catch (Exception e) { e.printStackTrace(); }
        }
    }

    // ------------------------------------------------------------------ state
    enum Weather {
        CLEAR("Clear"), RAIN("Rain"), STORM("Thunderstorm"), SNOW("Snow"),
        DRY("Dry"), UNDER("Underground"), NONE("No weather");
        final String label;
        Weather(String l) { label = l; }
    }

    static class State {
        static boolean ready;
        static String curKey, pendKey;
        static int pendTicks;
        static String curBg = "plains", prevBg = "plains", curName = "", prevName = "";
        static String line2 = "";
        static Weather weather = Weather.CLEAR;
        static long transStart = -1;
        static final long TRANS_MS = 1500;

        static void tick(Minecraft mc) {
            var level = mc.level;
            var player = mc.player;
            if (level == null || player == null) { ready = false; curKey = null; pendKey = null; return; }
            var pos = player.blockPosition();

            String dim = idPath(lastId(level.dimension().toString()));
            boolean nether = dim.contains("nether"), end = dim.contains("end");
            String biomeId = lastId(level.getBiome(pos).unwrapKey().map(k -> k.toString()).orElse("minecraft:plains"));
            String path = idPath(biomeId), ns = idNs(biomeId);

            boolean under = false, deep = false;
            if (!nether && !end) {
                under = level.getBrightness(LightLayer.SKY, pos) == 0 && pos.getY() < 55;
                deep = pos.getY() < 0;
            }

            Weather w;
            if (nether || end) w = Weather.NONE;
            else if (under) w = Weather.UNDER;
            else if (!level.isRaining()) w = Weather.CLEAR;
            else if (isDry(path)) w = Weather.DRY;
            else if (isSnowy(path)) w = Weather.SNOW;
            else w = level.isThundering() ? Weather.STORM : Weather.RAIN;
            weather = w;
            line2 = w == Weather.UNDER ? "Underground  Y " + pos.getY() : w.label;

            String bg = resolveBg(nether, end, under, deep, path);
            String name = displayName(ns, path);
            String key = dim + "|" + biomeId + "|" + (under ? (deep ? "D" : "U") : "S");

            if (!ready || curKey == null) {
                ready = true; curKey = key; pendKey = null;
                curBg = prevBg = bg; curName = prevName = name; transStart = -1;
                return;
            }
            if (key.equals(curKey)) { pendKey = null; return; }
            if (!key.equals(pendKey)) { pendKey = key; pendTicks = 0; return; }
            if (++pendTicks < 10) return;   // must stay ~0.5s in the new zone

            prevBg = curBg; prevName = curName;
            curBg = bg; curName = name; curKey = key; pendKey = null;
            transStart = Cfg.I.transitions ? System.currentTimeMillis() : -1;
        }

        static float progress() {
            if (transStart < 0) return 1f;
            float p = (System.currentTimeMillis() - transStart) / (float) TRANS_MS;
            if (p >= 1f) { transStart = -1; return 1f; }
            return Math.max(0f, p);
        }
    }

    // ------------------------------------------------------------------ biome helpers
    private static final Pattern ID_PAT = Pattern.compile("[a-z0-9_.\\-]+:[a-z0-9_./\\-]+");

    static String lastId(String s) {
        Matcher m = ID_PAT.matcher(s.toLowerCase());
        String last = null;
        while (m.find()) last = m.group();
        return last != null ? last : "minecraft:" + s.toLowerCase();
    }
    static String idPath(String id) { int i = id.indexOf(':'); return i >= 0 ? id.substring(i + 1) : id; }
    static String idNs(String id) { int i = id.indexOf(':'); return i >= 0 ? id.substring(0, i) : "minecraft"; }

    static boolean isDry(String p) { return p.contains("desert") || p.contains("badlands") || p.contains("savanna"); }
    static boolean isSnowy(String p) {
        return p.contains("snow") || p.contains("frozen") || p.contains("ice_spikes") || p.contains("grove")
                || p.contains("jagged") || p.equals("frozen_peaks");
    }

    static String resolveBg(boolean nether, boolean end, boolean under, boolean deep, String p) {
        if (nether) {
            if (p.contains("soul_sand")) return "soul_sand";
            if (p.contains("crimson")) return "crimson";
            if (p.contains("warped")) return "warped";
            if (p.contains("basalt")) return "basalt";
            return "nether_wastes";
        }
        if (end) return "end";
        if (p.contains("lush_caves")) return "lush_caves";
        if (p.contains("dripstone")) return "dripstone";
        if (p.contains("deep_dark")) return "deep_dark";
        if (under) return deep ? "deepslate" : "cave";
        if (p.contains("mushroom")) return "mushroom";
        if (p.contains("pale_garden")) return "pale";
        if (p.contains("cherry")) return "cherry";
        if (p.contains("swamp") || p.contains("mangrove")) return "swamp";
        if (p.contains("jungle") || p.contains("bamboo")) return "jungle";
        if (p.contains("desert")) return "desert";
        if (p.contains("badlands")) return "badlands";
        if (p.contains("savanna")) return "savanna";
        if (p.contains("dark_forest")) return "dark_forest";
        if (p.contains("birch")) return "birch";
        if (p.contains("frozen_river") || p.contains("frozen_ocean") || p.contains("snowy_beach")) return "snowy";
        if (p.contains("river")) return "river";
        if (p.contains("beach") || p.contains("stony_shore")) return "beach";
        if (p.contains("ocean")) return "ocean";
        if (p.contains("frozen_peaks") || p.contains("jagged_peaks")) return "peaks";
        if (p.contains("snow") || p.contains("ice_spikes") || p.contains("grove")) return "snowy";
        if (p.contains("taiga")) return "taiga";
        if (p.contains("windswept") || p.contains("stony") || p.contains("peaks")) return "mountain";
        if (p.contains("forest")) return "forest";
        return "plains";
    }

    static String displayName(String ns, String path) {
        String key = "biome." + ns + "." + path.replace('/', '.');
        String s = Component.translatable(key).getString();
        if (!s.equals(key)) return s;
        StringBuilder sb = new StringBuilder();
        for (String w : path.replace('/', ' ').replace('_', ' ').split(" ")) {
            if (w.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ renderer
    static class Renderer {
        static final Identifier SKIN = Identifier.fromNamespaceAndPath(ID, "textures/gui/skin.png");
        static final Map<String, Identifier> TEX = new HashMap<>();

        static Identifier bgTex(String name) {
            return TEX.computeIfAbsent(name, n -> Identifier.fromNamespaceAndPath(ID, "textures/gui/bg/" + n + ".png"));
        }

        static int hash(int n) {
            n = (n ^ 61) ^ (n >>> 16); n *= 9; n ^= n >>> 4; n *= 0x27d4eb2d; n ^= n >>> 15;
            return n & 0x7fffffff;
        }

        static int[] position(int pw, int ph) {
            Minecraft mc = Minecraft.getInstance();
            int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();
            Cfg c = Cfg.I;
            int col = c.anchor % 3, row = c.anchor / 3;
            int x = col == 0 ? c.offsetX : col == 1 ? (sw - pw) / 2 + c.offsetX : sw - pw - c.offsetX;
            int y = row == 0 ? c.offsetY : row == 1 ? (sh - ph) / 2 + c.offsetY : sh - ph - c.offsetY;
            return new int[]{x, y};
        }

        static void render(GuiGraphicsExtractor g, boolean preview) {
            Cfg c = Cfg.I;
            if (!preview && (!c.enabled || !State.ready)) return;
            Minecraft mc = Minecraft.getInstance();
            int S = c.scale, pw = PW * S, ph = PH * S;
            int[] pos = position(pw, ph);
            int x = pos[0], y = pos[1];
            double t = (System.currentTimeMillis() % 100000000L) / 1000.0;
            float p = State.progress();
            boolean trans = p < 1f;

            // 1) background (pixel dissolve during biome transition)
            if (!trans) {
                bg(g, State.curBg, x, y, S);
            } else {
                for (int cy = 0; cy < 8; cy++) {
                    for (int cx = 0; cx < 16; cx++) {
                        float thr = (cx / 15f) * 0.55f + ((hash(cx * 31 + cy * 7) % 1000) / 1000f) * 0.35f;
                        String n = p >= thr ? State.curBg : State.prevBg;
                        g.blit(RenderPipelines.GUI_TEXTURED, bgTex(n), x + cx * 8 * S, y + cy * 8 * S,
                                cx * 8, cy * 8, 8 * S, 8 * S, 8, 8, PW, PH);
                    }
                }
            }

            // 2) chibi character (hops while the biome transition plays)
            int hop = trans ? (int) (Math.abs(Math.sin(p * Math.PI * 2)) * 5) : 0;
            chibi(g, x + 26 * S, y + (GROUND - hop) * S, S, t, c.idle);

            // 3) weather + ambient effects
            if (c.effects) effects(g, x, y, S, t);

            // 4) text bar
            if (c.showText) {
                int by = y + ph - BAR;
                g.fill(x, by, x + pw, y + ph, 0x99000000);
                String name = p < 0.5f ? State.prevName : State.curName;
                if (preview && name.isEmpty()) name = "Preview";
                g.text(mc.font, trim(mc, name, pw - 8), x + 4, by + 2, 0xFFFFFFFF, true);
                icon(g, x + 4, by + 11, State.weather);
                g.text(mc.font, trim(mc, State.line2, pw - 20), x + 15, by + 11, 0xFFDDDDDD, true);
            }
            g.outline(x, y, pw, ph, 0xFF111111);
        }

        static String trim(Minecraft mc, String s, int max) {
            if (mc.font.width(s) <= max) return s;
            while (s.length() > 1 && mc.font.width(s + "...") > max) s = s.substring(0, s.length() - 1);
            return s + "...";
        }

        static void bg(GuiGraphicsExtractor g, String name, int x, int y, int S) {
            g.blit(RenderPipelines.GUI_TEXTURED, bgTex(name), x, y, 0, 0, PW * S, PH * S, PW, PH, PW, PH);
        }

        static void part(GuiGraphicsExtractor g, int u, int v, int w, int h, int x, int y, int dw, int dh) {
            g.blit(RenderPipelines.GUI_TEXTURED, SKIN, x, y, u, v, dw, dh, w, h, 64, 64);
        }

        /** Chibi: big head (3 px per skin pixel), small body (1 px per skin pixel). */
        static void chibi(GuiGraphicsExtractor g, int cx, int feetY, int S, double t, boolean idle) {
            int breathe = idle && Math.sin(t * 2.4) > 0 ? 0 : 1;
            int headDelay = idle && Math.sin(t * 2.4 - 0.9) > 0 ? 0 : 1;
            int armL = idle ? (int) Math.round(Math.sin(t * 2.4 + 1.2)) : 0;
            int armR = -armL;
            int look = idle && Math.sin(t * 0.8) > 0.75 ? 1 : 0;

            int legsY = feetY - 6 * S;
            int torsoY = legsY - 12 * S + breathe * S;
            int headY = torsoY - 24 * S + headDelay * S;

            g.fill(cx - 7 * S, feetY, cx + 7 * S, feetY + S, 0x55000000);   // ground shadow

            // legs (lower half only: chibi stubby legs)
            part(g, 4, 26, 4, 6, cx - 4 * S, legsY, 4 * S, 6 * S);
            part(g, 4, 42, 4, 6, cx - 4 * S, legsY, 4 * S, 6 * S);
            part(g, 20, 58, 4, 6, cx, legsY, 4 * S, 6 * S);
            part(g, 4, 58, 4, 6, cx, legsY, 4 * S, 6 * S);
            // torso
            part(g, 20, 20, 8, 12, cx - 4 * S, torsoY, 8 * S, 12 * S);
            part(g, 20, 36, 8, 12, cx - 4 * S, torsoY, 8 * S, 12 * S);
            // arms
            part(g, 44, 20, 4, 12, cx - 8 * S, torsoY + armR * S, 4 * S, 12 * S);
            part(g, 44, 36, 4, 12, cx - 8 * S, torsoY + armR * S, 4 * S, 12 * S);
            part(g, 36, 52, 4, 12, cx + 4 * S, torsoY + armL * S, 4 * S, 12 * S);
            part(g, 52, 52, 4, 12, cx + 4 * S, torsoY + armL * S, 4 * S, 12 * S);
            // head + hat layer
            part(g, 8, 8, 8, 8, cx - 12 * S + look * S, headY, 24 * S, 24 * S);
            part(g, 40, 8, 8, 8, cx - 12 * S + look * S, headY, 24 * S, 24 * S);
        }

        // ---------------------------------------------------------------- effects
        static void effects(GuiGraphicsExtractor g, int x, int y, int S, double t) {
            Weather w = State.weather;
            long ms = System.currentTimeMillis();
            if (w == Weather.RAIN || w == Weather.STORM) {
                boolean storm = w == Weather.STORM;
                g.fill(x, y, x + PW * S, y + GROUND * S, storm ? 0x44000000 : 0x28000000);
                rain(g, x, y, S, t, storm ? 70 : 38, storm ? 0xB08FB4FF : 0x909BC4FF);
                if (storm) {
                    long ph = ms % 6500;
                    if (ph < 90) g.fill(x, y, x + PW * S, y + PH * S, 0x77FFFFFF);
                    else if (ph > 190 && ph < 260) g.fill(x, y, x + PW * S, y + PH * S, 0x44FFFFFF);
                }
            } else if (w == Weather.SNOW) {
                g.fill(x, y, x + PW * S, y + GROUND * S, 0x18FFFFFF);
                snow(g, x, y, S, t, 46);
            }
            String bg = State.curBg;
            switch (bg) {
                case "nether_wastes" -> rise(g, x, y, S, t, 18, 0xFFFFA030, 12, 28);
                case "crimson" -> rise(g, x, y, S, t, 18, 0xFFFF7A5A, 10, 24);
                case "soul_sand" -> rise(g, x, y, S, t, 18, 0xFF5FEFFF, 8, 20);
                case "warped" -> rise(g, x, y, S, t, 18, 0xFF7FFFD4, 8, 20);
                case "basalt" -> fall(g, x, y, S, t, 22, 0xAAAAAAAA);
                case "lush_caves" -> rise(g, x, y, S, t, 12, 0xFFD7FF6A, 4, 10);
                case "end" -> twinkle(g, x, y, S, ms, 26, 0xFFD8B8FF);
                case "deep_dark" -> twinkle(g, x, y, S, ms, 10, 0xFF38E8F8);
                default -> { }
            }
        }

        static void rain(GuiGraphicsExtractor g, int x, int y, int S, double t, int n, int color) {
            for (int i = 0; i < n; i++) {
                int h = hash(i * 7919 + 13);
                int px = h % PW;
                double sp = 70 + (h >> 8) % 50;
                int py = (int) (((h >> 12) % GROUND + t * sp) % GROUND);
                g.fill(x + px * S, y + py * S, x + px * S + S, y + (py + 3) * S, color);
            }
        }

        static void snow(GuiGraphicsExtractor g, int x, int y, int S, double t, int n) {
            for (int i = 0; i < n; i++) {
                int h = hash(i * 104729 + 7);
                double sp = 10 + (h >> 8) % 14;
                int py = (int) (((h >> 12) % GROUND + t * sp) % GROUND);
                int px = ((h % PW) + (int) Math.round(Math.sin(t * 1.4 + i) * 2) + PW) % PW;
                g.fill(x + px * S, y + py * S, x + px * S + S, y + py * S + S, 0xDDFFFFFF);
            }
        }

        static void rise(GuiGraphicsExtractor g, int x, int y, int S, double t, int n, int color, int spMin, int spMax) {
            for (int i = 0; i < n; i++) {
                int h = hash(i * 15485863 + 3);
                double sp = spMin + (h >> 8) % (spMax - spMin + 1);
                int py = PH - (int) (((h >> 12) % PH + t * sp) % PH);
                int px = ((h % PW) + (int) Math.round(Math.sin(t + i) * 2) + PW) % PW;
                g.fill(x + px * S, y + py * S, x + px * S + S, y + py * S + S, color);
            }
        }

        static void fall(GuiGraphicsExtractor g, int x, int y, int S, double t, int n, int color) {
            for (int i = 0; i < n; i++) {
                int h = hash(i * 32452843 + 5);
                double sp = 8 + (h >> 8) % 10;
                int py = (int) (((h >> 12) % PH + t * sp) % PH);
                int px = ((h % PW) + (int) Math.round(Math.sin(t * 0.8 + i) * 3) + PW) % PW;
                g.fill(x + px * S, y + py * S, x + px * S + S, y + py * S + S, color);
            }
        }

        static void twinkle(GuiGraphicsExtractor g, int x, int y, int S, long ms, int n, int color) {
            for (int i = 0; i < n; i++) {
                int h = hash(i * 49979687 + 11);
                if (((ms / 400 + h) % 4) == 0) continue;
                int px = h % PW, py = (h >> 10) % GROUND;
                g.fill(x + px * S, y + py * S, x + px * S + S, y + py * S + S, color);
            }
        }

        // ---------------------------------------------------------------- 8x8 weather icons
        static void icon(GuiGraphicsExtractor g, int x, int y, Weather w) {
            switch (w) {
                case CLEAR -> {
                    g.fill(x + 2, y + 2, x + 6, y + 6, 0xFFFFD84A);
                    g.fill(x + 3, y, x + 5, y + 1, 0xFFFFD84A); g.fill(x + 3, y + 7, x + 5, y + 8, 0xFFFFD84A);
                    g.fill(x, y + 3, x + 1, y + 5, 0xFFFFD84A); g.fill(x + 7, y + 3, x + 8, y + 5, 0xFFFFD84A);
                }
                case DRY -> {
                    g.fill(x + 2, y + 2, x + 6, y + 6, 0xFFFF9A3A);
                    g.fill(x + 3, y, x + 5, y + 1, 0xFFFF9A3A); g.fill(x + 3, y + 7, x + 5, y + 8, 0xFFFF9A3A);
                    g.fill(x, y + 3, x + 1, y + 5, 0xFFFF9A3A); g.fill(x + 7, y + 3, x + 8, y + 5, 0xFFFF9A3A);
                }
                case RAIN -> {
                    g.fill(x + 1, y + 1, x + 7, y + 4, 0xFFC8D0D8);
                    g.fill(x + 2, y + 5, x + 3, y + 7, 0xFF5AA0FF); g.fill(x + 4, y + 6, x + 5, y + 8, 0xFF5AA0FF);
                    g.fill(x + 6, y + 5, x + 7, y + 7, 0xFF5AA0FF);
                }
                case STORM -> {
                    g.fill(x + 1, y + 1, x + 7, y + 4, 0xFF8A929C);
                    g.fill(x + 4, y + 4, x + 6, y + 5, 0xFFFFE040); g.fill(x + 3, y + 5, x + 5, y + 6, 0xFFFFE040);
                    g.fill(x + 4, y + 6, x + 5, y + 8, 0xFFFFE040);
                }
                case SNOW -> {
                    g.fill(x + 3, y, x + 5, y + 8, 0xFFFFFFFF); g.fill(x, y + 3, x + 8, y + 5, 0xFFFFFFFF);
                    g.fill(x + 1, y + 1, x + 2, y + 2, 0xFFDDEEFF); g.fill(x + 6, y + 1, x + 7, y + 2, 0xFFDDEEFF);
                    g.fill(x + 1, y + 6, x + 2, y + 7, 0xFFDDEEFF); g.fill(x + 6, y + 6, x + 7, y + 7, 0xFFDDEEFF);
                }
                case UNDER -> {
                    g.fill(x + 1, y + 1, x + 7, y + 7, 0xFF7A7A7A);
                    g.fill(x + 2, y + 2, x + 4, y + 4, 0xFF5A5A5A); g.fill(x + 4, y + 4, x + 6, y + 6, 0xFF9A9A9A);
                }
                default -> g.fill(x + 1, y + 3, x + 7, y + 5, 0xFF888888);
            }
        }
    }

    // ------------------------------------------------------------------ config screen
    static class ConfigScreen extends Screen {
        static final String[] ANCHORS = {"Top-left", "Top-center", "Top-right", "Middle-left", "Center",
                "Middle-right", "Bottom-left", "Bottom-center", "Bottom-right"};

        ConfigScreen() { super(Component.literal("Biome HUD")); }

        private void btn(int x, int y, int w, String label, Runnable action) {
            addRenderableWidget(Button.builder(Component.literal(label), b -> {
                action.run();
                Cfg.save();
                rebuildWidgets();
            }).bounds(x, y, w, 20).build());
        }

        private static String onOff(boolean b) { return b ? "ON" : "OFF"; }

        @Override
        protected void init() {
            Cfg c = Cfg.I;
            int left = this.width / 2 - 100;
            int y = Math.max(22, this.height / 2 - 112);
            int row = 22;

            btn(left, y, 200, "HUD: " + onOff(c.enabled), () -> c.enabled = !c.enabled); y += row;
            btn(left, y, 200, "Position: " + ANCHORS[c.anchor], () -> c.anchor = (c.anchor + 1) % 9); y += row;

            btn(left, y, 30, "-10", () -> c.offsetX -= 10);
            btn(left + 30, y, 30, "-1", () -> c.offsetX -= 1);
            Button lx = Button.builder(Component.literal("X offset: " + c.offsetX), b -> { })
                    .bounds(left + 60, y, 80, 20).build();
            lx.active = false;
            addRenderableWidget(lx);
            btn(left + 140, y, 30, "+1", () -> c.offsetX += 1);
            btn(left + 170, y, 30, "+10", () -> c.offsetX += 10);
            y += row;

            btn(left, y, 30, "-10", () -> c.offsetY -= 10);
            btn(left + 30, y, 30, "-1", () -> c.offsetY -= 1);
            Button ly = Button.builder(Component.literal("Y offset: " + c.offsetY), b -> { })
                    .bounds(left + 60, y, 80, 20).build();
            ly.active = false;
            addRenderableWidget(ly);
            btn(left + 140, y, 30, "+1", () -> c.offsetY += 1);
            btn(left + 170, y, 30, "+10", () -> c.offsetY += 10);
            y += row;

            btn(left, y, 200, "Size: x" + c.scale, () -> c.scale = c.scale % 3 + 1); y += row;
            btn(left, y, 200, "Weather / particle effects: " + onOff(c.effects), () -> c.effects = !c.effects); y += row;
            btn(left, y, 200, "Biome transition animation: " + onOff(c.transitions), () -> c.transitions = !c.transitions); y += row;
            btn(left, y, 200, "Idle animation: " + onOff(c.idle), () -> c.idle = !c.idle); y += row;
            btn(left, y, 200, "Text (biome + weather): " + onOff(c.showText), () -> c.showText = !c.showText); y += row;

            btn(left, y, 98, "Reset", () -> Cfg.I = new Cfg());
            addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
                    .bounds(left + 102, y, 98, 20).build());
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            super.extractRenderState(graphics, mouseX, mouseY, delta);
            Renderer.render(graphics, true);   // live preview at the configured position
            String title = "Biome HUD settings (preview shown at its real position)";
            graphics.text(this.font, title, (this.width - this.font.width(title)) / 2, 8, 0xFFFFFFFF, true);
        }

        @Override
        public void onClose() {
            Cfg.save();
            Minecraft.getInstance().gui.setScreen(null);
        }
    }
}
