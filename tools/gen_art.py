#!/usr/bin/env python3
"""Generates 128x64 pixel-art biome backgrounds into the mod's resources."""
import math, os, random, sys
from PIL import Image

W, H, GROUND = 128, 64, 44
OUT = sys.argv[1] if len(sys.argv) > 1 else "src/main/resources/assets/biomehud/textures/gui/bg"
os.makedirs(OUT, exist_ok=True)

def hexc(s):
    s = s.lstrip("#"); return tuple(int(s[i:i+2], 16) for i in (0, 2, 4))

class Art:
    def __init__(self, seed):
        self.im = Image.new("RGB", (W, H)); self.px = self.im.load(); self.r = random.Random(seed)
    def put(self, x, y, c):
        if 0 <= x < W and 0 <= y < H: self.px[x, y] = hexc(c) if isinstance(c, str) else c
    def rect(self, x, y, w, h, c):
        for j in range(h):
            for i in range(w): self.put(x + i, y + j, c)
    def sky(self, top, bot, y1=GROUND):
        a, b = hexc(top), hexc(bot)
        for y in range(y1):
            t = y / max(1, y1 - 1)
            band = round(t * 7) / 7
            for x in range(W):
                tt = band
                if abs(t - band) < 0.04 and (x + y) % 2 == 0: tt = min(1, band + 1/7)
                self.put(x, y, tuple(int(a[i] + (b[i] - a[i]) * tt) for i in range(3)))
    def fill(self, c, y0=0, y1=H):
        for y in range(y0, y1):
            for x in range(W): self.put(x, y, c)
    def noise(self, c1, c2, y0, y1, density=0.18):
        for y in range(y0, y1):
            for x in range(W):
                if self.r.random() < density: self.put(x, y, c1 if self.r.random() < 0.5 else c2)
    def disc(self, cx, cy, r, c):
        for y in range(cy - r, cy + r + 1):
            for x in range(cx - r, cx + r + 1):
                if (x - cx) ** 2 + (y - cy) ** 2 <= r * r + 1: self.put(x, y, c)
    def sun(self, x, y, c="#fff3a0", r=4): self.disc(x, y, r, c)
    def clouds(self, c="#ffffff", sh="#dfe9f5", n=3, ymin=4, ymax=18):
        for _ in range(n):
            x, y = self.r.randint(0, W - 24), self.r.randint(ymin, ymax); w = self.r.randint(14, 24)
            self.rect(x + 2, y, w - 4, 3, c); self.rect(x, y + 2, w, 3, c); self.rect(x + 3, y - 2, w // 2, 3, c)
            self.rect(x, y + 4, w, 1, sh)
    def hills(self, c, base, amp, per, ph=0, y1=GROUND + 2):
        hs = []
        for x in range(W):
            h = int(base - amp * (0.6 * math.sin(x / per + ph) + 0.4 * math.sin(x / (per * 0.43) + ph * 2)))
            hs.append(h)
            for y in range(h, y1): self.put(x, y, c)
        return hs
    def ground(self, top, mid, dark, y0=GROUND):
        self.fill(mid, y0, H); self.rect(0, y0, W, 2, top); self.rect(0, y0 + 2, W, 1, dark)
        for x in range(W):
            if self.r.random() < 0.35: self.put(x, y0 + 2 + self.r.randint(0, 1), top)
        self.noise(dark, top, y0 + 4, H, 0.12)
    def tree(self, x, yb, h=14, trunk="#6b4a2b", leaf="#3f8f2e", leaf2="#2f7a22", w=11):
        th = h // 2 + 1
        self.rect(x - 1, yb - th, 2, th, trunk)
        top = yb - h
        for j in range(h // 2 + 2):
            ww = w - abs(j - (h // 4 + 1)) * 2 // 1
            ww = max(4, min(w, ww))
            self.rect(x - ww // 2, top + j, ww, 1, leaf if (j + x) % 3 else leaf2)
    def pine(self, x, yb, h=18, c="#245c32", c2="#1b4a28", snow=None):
        self.rect(x, yb - 3, 2, 3, "#5a3d22")
        for i in range(h // 3):
            ww = 3 + i * 2; y = yb - 3 - (h // 3 - i) * 3 + 3
            self.rect(x + 1 - ww // 2, y, ww, 3, c if i % 2 else c2)
            if snow: self.rect(x + 1 - ww // 2, y, ww, 1, snow)
    def birch(self, x, yb, h=16):
        self.rect(x, yb - h // 2, 2, h // 2, "#e6e2d3")
        for k in range(yb - h // 2, yb, 3): self.rect(x, k, 1, 1, "#3a3a3a")
        self.rect(x - 4, yb - h, 10, h // 2 - 1, "#8fc24f"); self.rect(x - 2, yb - h - 2, 6, 2, "#9bd05a")
    def cactus(self, x, yb, h=12, c="#3d8a3a", d="#2c6a2b"):
        self.rect(x, yb - h, 3, h, c); self.rect(x, yb - h, 1, h, d)
        self.rect(x - 3, yb - h // 2 - 2, 3, 2, c); self.rect(x - 3, yb - h // 2 - 5, 2, 4, c)
        self.rect(x + 3, yb - h // 2, 3, 2, c); self.rect(x + 5, yb - h // 2 - 3, 2, 4, c)
    def acacia(self, x, yb, c="#7aa33a", t="#8a6a3a"):
        self.rect(x, yb - 10, 2, 10, t); self.rect(x + 2, yb - 12, 2, 3, t); self.rect(x - 8, yb - 15, 22, 3, c); self.rect(x - 5, yb - 17, 14, 2, "#8fb948")
    def water(self, y0, c1, c2, hl):
        self.fill(c1, y0, H)
        for y in range(y0, H, 3):
            for x in range((y * 7) % 9, W, 9): self.rect(x, y, 4, 1, c2)
        for x in range(0, W, 5):
            if self.r.random() < 0.5: self.put(x + self.r.randint(0, 3), y0 + self.r.randint(0, 2), hl)
    def stars(self, n, c="#ffffff", y1=GROUND):
        for _ in range(n): self.put(self.r.randint(0, W - 1), self.r.randint(0, y1 - 1), c)
    def stalac(self, c, c2, n, ceil=True, lo=3, hi=10):
        for _ in range(n):
            x = self.r.randint(2, W - 3); h = self.r.randint(lo, hi)
            for j in range(h):
                ww = max(1, (h - j) * 3 // h) if ceil else max(1, (h - j) * 3 // h)
                y = j if ceil else H - 1 - j
                self.rect(x - ww // 2, y, ww, 1, c if j % 2 else c2)
    def save(self, name): self.im.save(os.path.join(OUT, name + ".png"))

def gen():
    # ---------- Overworld surface ----------
    a = Art(1); a.sky("#6fb6f2", "#bfe3ff"); a.sun(100, 10); a.clouds(); a.hills("#7fc05a", 36, 5, 9); a.ground("#5fb04a", "#8a5a34", "#6a4426")
    for x in (20, 70, 108): a.tree(x, GROUND, 13)
    for x in range(6, 120, 9): a.put(x, GROUND - 1, "#f5d34a" if x % 18 == 6 else "#e8505b")
    a.save("plains")
    a = Art(2); a.sky("#6fb6f2", "#bfe3ff"); a.sun(104, 9); a.clouds(n=2); a.hills("#4f9a45", 36, 5, 8); a.ground("#4f9a3a", "#7a4f2e", "#5c3a22")
    for x in (10, 30, 52, 78, 98, 118): a.tree(x, GROUND + 1, 16, leaf="#2f8a2c", leaf2="#256f24")
    a.save("forest")
    a = Art(3); a.sky("#7cc0f5", "#cfeaff"); a.clouds(n=2); a.hills("#8bc860", 37, 4, 10); a.ground("#6fbf4f", "#86582f", "#664226")
    for x in (14, 40, 66, 92, 114): a.birch(x, GROUND + 1)
    a.save("birch")
    a = Art(4); a.sky("#3a4a5c", "#6b7c86"); a.hills("#2d4a2a", 34, 5, 8); a.ground("#2f5a2a", "#4a3220", "#33221a")
    for x in (8, 26, 48, 70, 92, 112): a.tree(x, GROUND + 1, 20, trunk="#3a2616", leaf="#1d4a1c", leaf2="#153a16", w=15)
    a.save("dark_forest")
    a = Art(5); a.sky("#8fb4cf", "#cfe0ea"); a.clouds("#e8eef2", "#c9d6de", 2); a.hills("#3f6f50", 36, 5, 9); a.ground("#4c7a4a", "#6a5030", "#4a3822")
    for x in (12, 36, 60, 84, 108): a.pine(x, GROUND + 1, 21)
    a.save("taiga")
    a = Art(6); a.sky("#a8c4dc", "#e6f0f8"); a.clouds("#ffffff", "#dde8f2", 2); a.hills("#dfe9f2", 36, 5, 9); a.ground("#f4f8fb", "#cfdde8", "#a9bccb")
    for x in (16, 44, 74, 104): a.pine(x, GROUND + 1, 18, c="#2e5a45", c2="#254a38", snow="#ffffff")
    for x in range(0, W, 6): a.put(x + 2, GROUND - 1, "#ffffff")
    a.save("snowy")
    a = Art(7); a.sky("#6fc8a0", "#c8f0d0"); a.sun(100, 9, "#fff7b0"); a.hills("#2f8a3a", 34, 6, 7); a.ground("#2f9a3a", "#6a4a2a", "#4a3220")
    for x in (14, 44, 80, 110):
        a.rect(x, GROUND - 22, 3, 22, "#6a5030"); a.rect(x - 8, GROUND - 28, 19, 7, "#2a9a34"); a.rect(x - 5, GROUND - 31, 13, 4, "#35b040")
        for k in range(3): a.rect(x - 7 + k * 6, GROUND - 21, 1, 7 + k, "#2a8030")
    a.save("jungle")
    a = Art(8); a.sky("#7fc0f0", "#f3e2b0"); a.sun(20, 10, "#fff6a8", 5); a.hills("#e0c57a", 37, 4, 12); a.ground("#e8d08a", "#d6b873", "#bf9f5c")
    for x, h in ((28, 13), (70, 10), (104, 14)): a.cactus(x, GROUND + 1, h)
    a.save("desert")
    a = Art(9); a.sky("#f0a050", "#fbe0a0"); a.sun(96, 20, "#fff3c0", 6); a.hills("#c8a050", 38, 3, 12); a.ground("#b4a040", "#9a6a34", "#7a5028")
    for x in (24, 66, 100): a.acacia(x, GROUND + 1)
    a.save("savanna")
    a = Art(10); a.sky("#d98a50", "#f6cf9a"); a.hills("#b8552e", 34, 7, 8); a.ground("#c0643a", "#a84a28", "#7a3420")
    for k, y in enumerate(range(GROUND - 16, GROUND, 3)): a.rect(0, y, W, 1, ("#e6a15a", "#c0643a", "#d9d0b0")[k % 3]) if False else None
    for x in (14, 54, 92):
        a.rect(x, GROUND - 14, 12, 14, "#b0502a")
        for y in range(GROUND - 14, GROUND, 3): a.rect(x, y, 12, 1, ("#e0a060", "#d9d0b0", "#8a3a22")[(y // 3 + x) % 3])
    a.cactus(76, GROUND + 1, 9)
    a.save("badlands")
    a = Art(11); a.sky("#5f7a5a", "#9ab08a"); a.hills("#3a5a3a", 36, 3, 9); a.water(GROUND - 2, "#3f5f40", "#4f7050", "#6a8a60"); a.rect(0, GROUND + 4, W, 20, "#2f4a35"); a.noise("#6a8a50", "#3a5a3a", GROUND + 4, H, 0.2)
    for x in (18, 52, 86, 112):
        a.rect(x, GROUND - 14, 3, 15, "#4a3a22"); a.rect(x - 7, GROUND - 20, 17, 6, "#3a6a30")
        for k in range(4): a.rect(x - 6 + k * 4, GROUND - 14, 1, 4 + k % 2 * 3, "#6a8a40")
    a.save("swamp")
    a = Art(12); a.sky("#cfe6fa", "#fbe0ea"); a.sun(100, 10, "#fff3d0"); a.hills("#a8d27a", 37, 4, 10); a.ground("#8fcf6a", "#8a5a38", "#6a4228")
    for x in (16, 48, 82, 112):
        a.rect(x, GROUND - 8, 3, 9, "#5a3a3a"); a.rect(x - 7, GROUND - 17, 17, 9, "#f4a8c8"); a.rect(x - 4, GROUND - 20, 11, 3, "#fcc4dc")
    for x in range(4, 124, 7): a.put(x, GROUND - 1 - (x % 3), "#fcc4dc")
    a.save("cherry")
    a = Art(13); a.sky("#78b4ee", "#cce6ff"); a.clouds(n=2); a.hills("#8a98a8", 28, 14, 14, 1.0, GROUND + 2); a.hills("#6f7f8c", 36, 9, 8, 2.0); a.ground("#7fb865", "#6c6c6c", "#4f4f4f")
    a.noise("#9a9a9a", "#5a5a5a", GROUND + 4, H, 0.2)
    a.save("mountain")
    a = Art(14); a.sky("#9ec8ee", "#e6f2fb"); a.clouds("#ffffff", "#dde8f2", 2)
    hs = a.hills("#8fa4b8", 24, 14, 9, 2.5)
    for x, h in enumerate(hs):
        for y in range(h, h + 5): a.put(x, y, "#ffffff" if y - h < 3 else "#dfe9f2")
    hs2 = a.hills("#a9bccb", 38, 6, 7, 0.5)
    a.ground("#f4f8fb", "#cfdde8", "#a9bccb")
    a.save("peaks")
    a = Art(15); a.sky("#6fb6f2", "#cfeaff"); a.sun(104, 9); a.clouds(n=2); a.water(GROUND - 12, "#3f8fd8", "#5aa6e8", "#bfe4ff"); a.rect(0, GROUND - 3, W, 20, "#f0e2a8"); a.noise("#d6c78a", "#fff3c8", GROUND - 3, H, 0.15)
    for x in (22, 90):
        a.rect(x, GROUND - 17, 2, 14, "#7a5a32"); a.rect(x - 6, GROUND - 20, 6, 2, "#3f9a3a"); a.rect(x + 2, GROUND - 20, 6, 2, "#3f9a3a"); a.rect(x - 3, GROUND - 22, 8, 2, "#4fb04a")
    a.save("beach")
    a = Art(16); a.sky("#78b8f0", "#cfeaff"); a.clouds(n=2); a.hills("#6fb060", 34, 4, 9); a.rect(0, 36, W, 30, "#4f8f4a"); a.water(GROUND - 6, "#3f7fe0", "#5a9af0", "#cfe6ff"); 
    for x in (8, 40, 100): a.tree(x, 38, 12)
    a.save("river")
    a = Art(17); a.sky("#5aa6ee", "#cfeaff"); a.sun(30, 11); a.clouds(n=3); a.water(30, "#2f6fd0", "#3f84e4", "#bfe0ff")
    for y in range(44, H, 4): a.rect(0, y, W, 2, "#285fb8")
    a.save("ocean")
    a = Art(18); a.sky("#a88acc", "#e6c8e8"); a.clouds("#f4e6f8", "#d8c0e0", 2); a.hills("#b0a0c0", 37, 3, 10); a.ground("#a09ab0", "#8a8498", "#6a6478")
    a.noise("#c8b8d8", "#7a7088", GROUND + 1, H, 0.25)
    for x, hh in ((22, 12), (62, 9), (98, 13)):
        a.rect(x, GROUND - hh // 2, 3, hh // 2 + 1, "#f0e4e4"); a.rect(x - 7, GROUND - hh // 2 - 7, 17, 7, "#d63a3a"); a.rect(x - 5, GROUND - hh // 2 - 9, 13, 2, "#e85a5a")
        for k in (-4, 0, 4): a.rect(x + k, GROUND - hh // 2 - 5, 2, 2, "#ffffff")
    a.save("mushroom")
    a = Art(19); a.sky("#8a96a0", "#bcc4c8"); a.clouds("#aeb6bc", "#98a0a6", 3); a.hills("#6a6a62", 37, 3, 9); a.ground("#6c7468", "#5a544a", "#403c34")
    for x in (14, 46, 78, 106):
        a.rect(x, GROUND - 17, 3, 17, "#6a6a6a"); a.rect(x - 6, GROUND - 23, 15, 7, "#7a8a7a"); a.rect(x - 4, GROUND - 25, 11, 2, "#8a9a8a")
        a.rect(x + 3, GROUND - 16, 1, 7, "#9aa89a")
    a.save("pale")
    # ---------- Underground ----------
    def cavebg(seed, c1, c2, ore, floor1, floor2, glow=None, n=0):
        a = Art(seed); a.fill(c1); a.noise(c2, c1, 0, H, 0.30)
        for _ in range(14):
            x, y = a.r.randint(0, W - 3), a.r.randint(0, H - 3); a.rect(x, y, 2, 2, ore)
        a.rect(0, 0, W, 3, floor2); a.rect(0, GROUND, W, H - GROUND, floor1); a.rect(0, GROUND, W, 2, floor2); a.noise(floor2, c2, GROUND, H, 0.2)
        a.stalac(c2, floor2, 7, True); a.stalac(c2, floor2, 5, False, 2, 6)
        return a
    a = cavebg(20, "#6e6e6e", "#585858", "#2a2a2a", "#4e4e4e", "#3c3c3c")
    for x in (30, 80): a.rect(x, 20, 3, 3, "#e8b84a"); a.rect(x + 20, 30, 3, 2, "#d8d8d8")
    a.save("cave")
    a = cavebg(21, "#3d3f46", "#2e3036", "#18181c", "#34363c", "#26282d")
    for x in (24, 70, 104): a.rect(x, 18, 3, 3, "#5ae0e8"); a.rect(x + 8, 34, 2, 2, "#c83030")
    a.save("deepslate")
    a = cavebg(22, "#4a5a3a", "#3a4a2c", "#2a3a1c", "#3f5a2f", "#2f4a22")
    for x in range(4, W, 6): a.rect(x, 3, 1, 4 + (x * 7) % 9, "#6fd04a"); a.put(x, 8 + (x * 7) % 9, "#ffb43a")
    for x in range(6, W, 11): a.rect(x, GROUND - 3, 3, 3, "#ff9ec8")
    for x in range(10, W, 17): a.rect(x, GROUND - 5, 2, 5, "#7be05a")
    a.save("lush_caves")
    a = cavebg(23, "#8a7a62", "#6f6250", "#5a4c3c", "#7a6a54", "#5e5040")
    a.stalac("#a8967a", "#7a6a54", 10, True, 6, 16); a.stalac("#a8967a", "#7a6a54", 8, False, 4, 12)
    a.save("dripstone")
    a = cavebg(24, "#12212a", "#0b161d", "#0a1015", "#0c1a22", "#08121a")
    for x in (20, 60, 96): a.rect(x, 14, 5, 5, "#1fbfd0"); a.rect(x + 1, 15, 3, 3, "#7ff4ff")
    for x in (40, 80, 110): a.rect(x, GROUND - 4, 4, 4, "#2fc0d8")
    for x in range(8, W, 19): a.rect(x, GROUND - 2, 2, 2, "#1aa0b8")
    a.save("deep_dark")
    # ---------- Nether ----------
    def nether(seed, top, bot, g1, g2, lava="#ff7a1a"):
        a = Art(seed); a.sky(top, bot, H); a.noise(g2, bot, 0, H, 0.05)
        a.stalac(g2, g1, 8, True, 5, 14)
        a.rect(0, GROUND, W, H - GROUND, g1); a.rect(0, GROUND, W, 2, g2); a.noise(g2, "#000000" if False else g1, GROUND, H, 0.2)
        if lava:
            for x in range(0, W, 2): a.put(x, GROUND + 2 + (x // 2) % 2, lava)
        return a
    a = nether(30, "#5a1010", "#a8301c", "#6a2a2a", "#4a1c1c")
    for x in (20, 60, 100): a.rect(x, GROUND - 4, 6, 4, "#ff9a2a"); a.rect(x + 1, GROUND - 6, 4, 2, "#ffd25a")
    a.save("nether_wastes")
    a = nether(31, "#12303a", "#2a6a78", "#5a4a3a", "#3f3226", lava=None)
    for x in (16, 52, 90, 116): a.rect(x, GROUND - 6, 3, 6, "#35e0e8"); a.rect(x - 1, GROUND - 8, 5, 2, "#8ffcff")
    a.noise("#8a7a5a", "#3f3226", GROUND, H, 0.25)
    a.save("soul_sand")
    a = nether(32, "#3a0a14", "#8a1c2a", "#5a1a22", "#3a1018")
    for x in (14, 48, 82, 112):
        a.rect(x, GROUND - 22, 3, 22, "#7a2a38"); a.rect(x - 8, GROUND - 30, 19, 8, "#c02a3a"); a.rect(x - 5, GROUND - 33, 13, 3, "#e0485a")
        a.rect(x + 7, GROUND - 22, 1, 5, "#ffd060")
    a.save("crimson")
    a = nether(33, "#06222a", "#0e6a70", "#1a4a4a", "#0e3438")
    for x in (14, 48, 82, 112):
        a.rect(x, GROUND - 22, 3, 22, "#1a8a8a"); a.rect(x - 8, GROUND - 30, 19, 8, "#14b098"); a.rect(x - 5, GROUND - 33, 13, 3, "#2fe0b8")
        a.rect(x + 7, GROUND - 22, 1, 5, "#d0ff70")
    a.save("warped")
    a = nether(34, "#2a2a30", "#5a4a50", "#3a3a3f", "#26262a", lava="#ff7a1a")
    for x in (12, 40, 70, 98, 120): 
        h = 10 + (x * 5) % 18; a.rect(x, GROUND - h, 5, h, "#46464c"); a.rect(x, GROUND - h, 5, 1, "#6a6a72"); a.rect(x + 4, GROUND - h, 1, h, "#2e2e34")
    a.save("basalt")
    # ---------- The End ----------
    a = Art(40); a.sky("#07040f", "#2a1346", H); a.stars(70, "#d8c8ff"); a.stars(20, "#ffffff")
    for x, h in ((18, 26), (50, 32), (84, 22), (112, 28)):
        a.rect(x, GROUND - h, 4, h, "#14101c"); a.rect(x - 1, GROUND - h - 2, 6, 2, "#c83ad8"); a.rect(x + 1, GROUND - h - 4, 2, 2, "#ff7aff")
    a.rect(0, GROUND, W, H - GROUND, "#dfe0a8"); a.rect(0, GROUND, W, 2, "#f0f0c0"); a.noise("#bcbd88", "#f4f4cc", GROUND, H, 0.25)
    for x in range(0, W, 3): a.put(x, GROUND - 1, "#3a2a58") if x % 9 == 0 else None
    a.save("end")

if __name__ == "__main__":
    gen(); print("generated into", OUT)
