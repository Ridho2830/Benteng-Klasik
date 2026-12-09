#!/usr/bin/env python3
"""
Generator Aset 2D Pixel Art (16-bit Top-Down RPG) untuk Benteng Klasik.
Tema: Anak Sekolah di Halaman Sekolah (Benteng = Pohon Besar, Semak-semak, Tembok Bata).

Seluruh aset digambar pada grid piksel asli (native pixel grid) menggunakan palet
16-bit terkurasi, lalu diekspor dalam ukuran native (1x) dan crisp pixel-scaled (2x NEAREST)
dengan alpha transparency penuh (RGBA PNG) yang siap dimuat Java Swing (ImageIO).
"""

import math
import os
import random
from PIL import Image, ImageDraw, ImageFont

BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS_DIR = os.path.join(BASE_DIR, "assets")

DIRS = {
    "chars": os.path.join(ASSETS_DIR, "sprites", "characters"),
    "chars_1x": os.path.join(ASSETS_DIR, "sprites", "characters", "1x_32px"),
    "fortress": os.path.join(ASSETS_DIR, "sprites", "fortress"),
    "fortress_1x": os.path.join(ASSETS_DIR, "sprites", "fortress", "1x_96px"),
    "props": os.path.join(ASSETS_DIR, "sprites", "props"),
    "props_1x": os.path.join(ASSETS_DIR, "sprites", "props", "1x"),
    "tiles": os.path.join(ASSETS_DIR, "tiles"),
    "tiles_1x": os.path.join(ASSETS_DIR, "tiles", "1x"),
    "preview": os.path.join(ASSETS_DIR, "preview"),
}

# ==============================================================================
# PALET 16-BIT HALAMAN SEKOLAH (Hue-Shifted Pixel Art Palette)
# ==============================================================================
PAL = {
    # Outlines
    "out_char": (30, 23, 38, 255),
    "out_leaf": (17, 36, 27, 255),
    "out_wood": (34, 19, 14, 255),
    "out_stone": (35, 39, 48, 255),
    "shadow_ground": (18, 32, 22, 85),

    # Kulit & wajah anak sekolah
    "skin_hi": (248, 204, 168, 255),
    "skin_mid": (232, 169, 124, 255),
    "skin_sh": (196, 129, 87, 255),
    "blush": (235, 130, 120, 255),
    "eye_dark": (26, 20, 35, 255),
    "eye_white": (255, 255, 255, 255),

    # Rambut hitam dengan kilau indigo
    "hair_dark": (26, 22, 38, 255),
    "hair_mid": (45, 39, 64, 255),
    "hair_hi": (78, 70, 105, 255),

    # Seragam kemeja putih & sepatu
    "shirt_hi": (252, 253, 255, 255),
    "shirt_mid": (230, 237, 246, 255),
    "shirt_sh": (184, 198, 216, 255),
    "sock": (242, 246, 252, 255),
    "shoe_dark": (34, 31, 43, 255),
    "shoe_hi": (76, 71, 92, 255),

    # Tim Z (Biru - Putih Biru)
    "z_hi": (108, 172, 255, 255),
    "z_mid": (46, 107, 226, 255),
    "z_dark": (28, 66, 156, 255),
    "z_deep": (18, 41, 102, 255),

    # Tim X (Merah - Putih Merah)
    "x_hi": (255, 122, 130, 255),
    "x_mid": (222, 53, 66, 255),
    "x_dark": (166, 27, 39, 255),
    "x_deep": (112, 16, 25, 255),

    # Dedaunan (Pohon Besar & Semak-semak)
    "leaf_0": (20, 52, 38, 255),     # terdalam
    "leaf_1": (31, 79, 51, 255),     # bayangan bawah
    "leaf_2": (48, 114, 62, 255),    # mid gelap
    "leaf_3": (74, 154, 72, 255),    # mid terang
    "leaf_4": (116, 196, 82, 255),   # pucuk matahari
    "leaf_5": (172, 230, 104, 255),  # highlight pucuk

    # Batang & Akar Pohon Besar
    "bark_0": (54, 30, 20, 255),
    "bark_1": (84, 49, 32, 255),
    "bark_2": (118, 72, 47, 255),
    "bark_3": (152, 98, 65, 255),
    "bark_4": (181, 125, 86, 255),

    # Rumput Lapangan Sekolah
    "grass_base": (88, 166, 72, 255),
    "grass_dark": (75, 148, 62, 255),
    "grass_deep": (62, 128, 53, 255),
    "grass_hi": (114, 194, 84, 255),
    "grass_tip": (148, 218, 102, 255),

    # Tembok Bata & Topi Beton Sekolah
    "mortar_hi": (214, 208, 198, 255),
    "mortar_mid": (182, 175, 164, 255),
    "mortar_sh": (140, 133, 123, 255),
    "brick_0": (118, 38, 29, 255),
    "brick_1": (158, 55, 42, 255),
    "brick_2": (192, 75, 57, 255),
    "brick_3": (218, 104, 83, 255),
    "conc_hi": (228, 232, 237, 255),
    "conc_mid": (194, 200, 209, 255),
    "conc_sh": (148, 156, 168, 255),
    "conc_dark": (104, 112, 125, 255),

    # Bunga taman & aksen
    "flw_yellow": (252, 211, 77, 255),
    "flw_orange": (249, 115, 22, 255),
    "flw_white": (248, 250, 252, 255),
}


def ensure_dirs():
    for path in DIRS.values():
        os.makedirs(path, exist_ok=True)
    raw_dir = os.path.join(ASSETS_DIR, "raw")
    if os.path.isdir(raw_dir) and not os.listdir(raw_dir):
        os.rmdir(raw_dir)


def scale_nearest(img: Image.Image, factor: int) -> Image.Image:
    return img.resize((img.width * factor, img.height * factor), Image.NEAREST)


def put_px(img: Image.Image, x: int, y: int, color):
    if 0 <= x < img.width and 0 <= y < img.height:
        if len(color) == 4 and color[3] < 255:
            old = img.getpixel((x, y))
            a = color[3] / 255.0
            na = old[3] / 255.0
            out_a = a + na * (1 - a)
            if out_a <= 0:
                return
            r = int((color[0] * a + old[0] * na * (1 - a)) / out_a)
            g = int((color[1] * a + old[1] * na * (1 - a)) / out_a)
            b = int((color[2] * a + old[2] * na * (1 - a)) / out_a)
            img.putpixel((x, y), (r, g, b, int(out_a * 255)))
        else:
            img.putpixel((x, y), color)


def fill_rect(img: Image.Image, x0: int, y0: int, w: int, h: int, color):
    for yy in range(y0, y0 + h):
        for xx in range(x0, x0 + w):
            put_px(img, xx, yy, color)


def fill_ellipse(img: Image.Image, cx: float, cy: float, rx: float, ry: float, color, wrap: bool = False):
    x_min = int(math.floor(cx - rx - 1))
    x_max = int(math.ceil(cx + rx + 1))
    y_min = int(math.floor(cy - ry - 1))
    y_max = int(math.ceil(cy + ry + 1))
    for yy in range(y_min, y_max + 1):
        for xx in range(x_min, x_max + 1):
            dx = (xx - cx) / max(rx, 0.001)
            dy = (yy - cy) / max(ry, 0.001)
            if dx * dx + dy * dy <= 1.0:
                tx = xx % img.width if wrap else xx
                ty = yy % img.height if wrap else yy
                put_px(img, tx, ty, color)


def add_pixel_outline(img: Image.Image, outline_color, skip_bottom_shadow=True) -> Image.Image:
    """Menambahkan garis tepi 1px di sekeliling piksel solid (alpha == 255)."""
    out = img.copy()
    w, h = img.size
    src = img.load()
    for y in range(h):
        for x in range(w):
            if src[x, y][3] == 255:
                continue
            # Cek 4-ketetanggaan piksel penuh
            has_solid_neighbor = False
            for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
                if 0 <= nx < w and 0 <= ny < h and src[nx, ny][3] == 255:
                    has_solid_neighbor = True
                    break
            if has_solid_neighbor:
                out.putpixel((x, y), outline_color)
    return out


# ==============================================================================
# 1. KARAKTER ANAK SEKOLAH (32x32 native -> 64x64 @2x + Full Spritesheet)
# ==============================================================================
def draw_school_kid_frame(team: str, gender: str, direction: str, pose: str) -> Image.Image:
    """
    Menggambar satu frame 32x32 pixel art karakter anak sekolah.
    team      : 'z' (Biru) atau 'x' (Merah)
    gender    : 'boy' atau 'girl'
    direction : 'down', 'left', 'right', 'up'
    pose      : 'idle', 'walk1', 'walk2', 'sprint'
    """
    canvas = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    body = Image.new("RGBA", (32, 32), (0, 0, 0, 0))

    c_hi = PAL["z_hi"] if team == "z" else PAL["x_hi"]
    c_mid = PAL["z_mid"] if team == "z" else PAL["x_mid"]
    c_dark = PAL["z_dark"] if team == "z" else PAL["x_dark"]
    c_deep = PAL["z_deep"] if team == "z" else PAL["x_deep"]

    # Bobbing vertikal & kemiringan sprint
    bob_y = -1 if pose in ("walk1", "walk2", "sprint") else 0
    lean_x = 0
    if pose == "sprint":
        if direction == "right":
            lean_x = 1
        elif direction == "left":
            lean_x = -1

    # Bayangan pijakan di rumput (semi-transparan, tidak ikut di-outline)
    fill_ellipse(canvas, 15.5, 28.5, 6.2, 2.0, PAL["shadow_ground"])

    # --- KAKI, KAUS KAKI PUTIH & SEPATU SEKOLAH ---
    # Offset langkah kaki kiri & kanan
    l_dy, r_dy = 0, 0
    l_dx, r_dx = 0, 0
    if pose == "walk1":
        l_dy, r_dy = -1, 1
    elif pose == "walk2":
        l_dy, r_dy = 1, -1
    elif pose == "sprint":
        if direction in ("left", "right"):
            l_dx, r_dx = -3, 3
            l_dy, r_dy = -1, 0
        else:
            l_dy, r_dy = -3, 1

    if direction in ("down", "up"):
        # Kaki kiri (x=12..14) & kaki kanan (x=17..19)
        for lx, dy in ((12 + l_dx, l_dy), (17 + r_dx, r_dy)):
            top_y = 24 + bob_y + dy
            fill_rect(body, lx, top_y, 3, 2, PAL["skin_mid"])        # lutut
            fill_rect(body, lx, top_y + 2, 3, 2, PAL["sock"])        # kaus kaki putih
            fill_rect(body, lx, top_y + 3, 3, 2, PAL["shoe_dark"])   # sepatu hitam
            put_px(body, lx + 1, top_y + 3, PAL["shoe_hi"])
    else:
        # Tampak samping (left / right)
        back_x = 14 + (l_dx if pose == "sprint" else (-1 if pose == "walk1" else 1 if pose == "walk2" else 0))
        front_x = 15 + (r_dx if pose == "sprint" else (2 if pose == "walk1" else -1 if pose == "walk2" else 0))
        for lx, dy, shade in ((back_x, l_dy, PAL["skin_sh"]), (front_x, r_dy, PAL["skin_mid"])):
            top_y = 24 + bob_y + dy
            fill_rect(body, lx, top_y, 3, 2, shade)
            fill_rect(body, lx, top_y + 2, 3, 2, PAL["sock"])
            shoe_x = lx - 1 if direction == "left" else lx
            fill_rect(body, shoe_x, top_y + 3, 4, 2, PAL["shoe_dark"])
            put_px(body, shoe_x + (1 if direction == "left" else 2), top_y + 3, PAL["shoe_hi"])

    # --- CELANA PENDEK / ROK SEKOLAH (y=21..24) ---
    hip_y = 21 + bob_y
    if gender == "boy":
        if direction in ("down", "up"):
            fill_rect(body, 11 + lean_x, hip_y, 10, 4, c_dark)
            fill_rect(body, 12 + lean_x, hip_y, 3, 3, c_mid)
            fill_rect(body, 17 + lean_x, hip_y, 3, 3, c_mid)
            fill_rect(body, 15 + lean_x, hip_y + 2, 2, 2, c_deep)  # belahan celana
            fill_rect(body, 11 + lean_x, hip_y, 10, 1, c_deep)     # sabuk sekolah
        else:
            fill_rect(body, 12 + lean_x, hip_y, 7, 4, c_dark)
            fill_rect(body, 13 + lean_x, hip_y + 1, 5, 3, c_mid)
            fill_rect(body, 12 + lean_x, hip_y, 7, 1, c_deep)
    else:
        # Rok lipit sekolah (sedikit melebar di bawah)
        if direction in ("down", "up"):
            fill_rect(body, 11 + lean_x, hip_y, 10, 2, c_dark)
            fill_rect(body, 10 + lean_x, hip_y + 2, 12, 3, c_mid)
            # Garis lipit rok pixel art
            for px in (11, 14, 17, 20):
                fill_rect(body, px + lean_x, hip_y + 1, 1, 4, c_deep)
            for px in (12, 15, 18):
                put_px(body, px + lean_x, hip_y + 2, c_hi)
        else:
            fill_rect(body, 12 + lean_x, hip_y, 7, 2, c_dark)
            fill_rect(body, 11 + lean_x, hip_y + 2, 9, 3, c_mid)
            for px in (12, 15, 18):
                fill_rect(body, px + lean_x, hip_y + 1, 1, 4, c_deep)

    # --- KEMEJA SERAGAM PUTIH & DASI TIM (y=15..21) ---
    sh_y = 15 + bob_y
    if direction in ("down", "up"):
        fill_rect(body, 11 + lean_x, sh_y, 10, 6, PAL["shirt_mid"])
        fill_rect(body, 12 + lean_x, sh_y, 7, 5, PAL["shirt_hi"])
        fill_rect(body, 11 + lean_x, sh_y + 5, 10, 1, PAL["shirt_sh"])
        if direction == "down":
            # Kerah V & Dasi warna tim
            put_px(body, 14 + lean_x, sh_y, PAL["shirt_sh"])
            put_px(body, 17 + lean_x, sh_y, PAL["shirt_sh"])
            fill_rect(body, 15 + lean_x, sh_y + 1, 2, 4, c_mid)
            put_px(body, 15 + lean_x, sh_y + 1, c_hi)
            put_px(body, 16 + lean_x, sh_y + 4, c_dark)
            # Saku kemeja kecil di dada kiri
            fill_rect(body, 18 + lean_x, sh_y + 2, 2, 2, PAL["shirt_sh"])
            put_px(body, 18 + lean_x, sh_y + 2, c_mid)  # badge sekolah kecil

        # Lengan pendek & tangan mengayun
        if pose == "walk1":
            la_dy, ra_dy = 1, -1
        elif pose == "walk2":
            la_dy, ra_dy = -1, 1
        elif pose == "sprint":
            la_dy, ra_dy = -2, 1
        else:
            la_dy, ra_dy = 0, 0
        # Lengan kiri layar (x=9..10)
        fill_rect(body, 9 + lean_x, sh_y + 1 + la_dy, 2, 3, PAL["shirt_mid"])
        fill_rect(body, 9 + lean_x, sh_y + 4 + la_dy, 2, 2, PAL["skin_mid"])
        # Lengan kanan layar (x=21..22)
        fill_rect(body, 21 + lean_x, sh_y + 1 + ra_dy, 2, 3, PAL["shirt_sh"])
        fill_rect(body, 21 + lean_x, sh_y + 4 + ra_dy, 2, 2, PAL["skin_sh"])
    else:
        # Torso samping
        fill_rect(body, 12 + lean_x, sh_y, 7, 6, PAL["shirt_mid"])
        fill_rect(body, 13 + lean_x, sh_y, 5, 5, PAL["shirt_hi"])
        tie_x = 12 + lean_x if direction == "left" else 18 + lean_x
        fill_rect(body, tie_x, sh_y + 1, 1, 4, c_mid)
        # Ayunan lengan samping
        arm_dx = 0
        arm_dy = 0
        if pose == "walk1":
            arm_dx = -2 if direction == "left" else 2
        elif pose == "walk2":
            arm_dx = 2 if direction == "left" else -2
        elif pose == "sprint":
            arm_dx = -3 if direction == "left" else 3
            arm_dy = -1
        fill_rect(body, 14 + lean_x + arm_dx, sh_y + 1 + arm_dy, 3, 3, PAL["shirt_hi"])
        fill_rect(body, 14 + lean_x + arm_dx, sh_y + 4 + arm_dy, 2, 2, PAL["skin_mid"])

    # --- KEPALA, WAJAH, RAMBUT & TOPI/PITA SEKOLAH (y=4..15) ---
    hy = 4 + bob_y
    hx = 10 + lean_x

    # Bentuk dasar kepala membulat (12x11)
    fill_rect(body, hx + 1, hy + 1, 10, 9, PAL["skin_mid"])
    fill_rect(body, hx, hy + 2, 12, 7, PAL["skin_mid"])
    fill_rect(body, hx + 2, hy + 10, 8, 1, PAL["skin_sh"])
    fill_rect(body, hx + 2, hy + 2, 7, 6, PAL["skin_hi"])

    if direction == "down":
        # Mata ekspresif 2x3 + catchlight putih + pipi merona
        for ex in (hx + 2, hx + 8):
            fill_rect(body, ex, hy + 6, 2, 3, PAL["eye_dark"])
            put_px(body, ex, hy + 6, PAL["eye_white"])
        put_px(body, hx + 1, hy + 8, PAL["blush"])
        put_px(body, hx + 10, hy + 8, PAL["blush"])
        # Senyum kecil ceria
        fill_rect(body, hx + 5, hy + 9, 2, 1, PAL["skin_sh"])
    elif direction == "left":
        fill_rect(body, hx + 2, hy + 6, 2, 3, PAL["eye_dark"])
        put_px(body, hx + 2, hy + 6, PAL["eye_white"])
        put_px(body, hx + 3, hy + 8, PAL["blush"])
    elif direction == "right":
        fill_rect(body, hx + 8, hy + 6, 2, 3, PAL["eye_dark"])
        put_px(body, hx + 9, hy + 6, PAL["eye_white"])
        put_px(body, hx + 8, hy + 8, PAL["blush"])

    if gender == "boy":
        # Rambut hitam pendek di pelipis/belakang + TOPI SEKOLAH (Merah-Putih / Biru-Putih)
        if direction == "down":
            # Rambut samping di bawah topi
            fill_rect(body, hx, hy + 4, 2, 3, PAL["hair_dark"])
            fill_rect(body, hx + 10, hy + 4, 2, 3, PAL["hair_dark"])
            # Mahkota topi sekolah
            fill_rect(body, hx + 1, hy - 1, 10, 4, c_mid)
            fill_rect(body, hx, hy + 1, 12, 3, c_mid)
            fill_rect(body, hx + 2, hy - 1, 6, 2, c_hi)
            # Panel depan putih khas topi SD/SMP Indonesia + emblem
            fill_rect(body, hx + 4, hy + 1, 4, 2, PAL["shirt_hi"])
            put_px(body, hx + 5, hy + 1, PAL["flw_yellow"])
            # Lidah topi (visor) melengkung di dahi
            fill_rect(body, hx + 1, hy + 3, 10, 2, c_dark)
            fill_rect(body, hx + 2, hy + 4, 8, 1, c_deep)
        elif direction == "up":
            # Belakang kepala penuh rambut & topi menghadap belakang
            fill_rect(body, hx, hy + 3, 12, 7, PAL["hair_dark"])
            fill_rect(body, hx + 2, hy + 4, 8, 4, PAL["hair_mid"])
            fill_rect(body, hx + 1, hy - 1, 10, 5, c_mid)
            fill_rect(body, hx, hy + 1, 12, 4, c_dark)
            fill_rect(body, hx + 3, hy, 6, 2, c_hi)
            # Pengait belakang topi putih
            fill_rect(body, hx + 4, hy + 4, 4, 1, PAL["shirt_mid"])
        elif direction == "left":
            fill_rect(body, hx + 5, hy + 3, 7, 7, PAL["hair_dark"])
            fill_rect(body, hx + 6, hy + 4, 4, 4, PAL["hair_mid"])
            fill_rect(body, hx + 1, hy - 1, 10, 4, c_mid)
            fill_rect(body, hx, hy + 1, 11, 3, c_dark)
            fill_rect(body, hx + 1, hy + 1, 3, 2, PAL["shirt_hi"])
            # Visor menonjol ke kiri
            fill_rect(body, hx - 3, hy + 3, 7, 2, c_deep)
            fill_rect(body, hx - 2, hy + 3, 5, 1, c_dark)
        elif direction == "right":
            fill_rect(body, hx, hy + 3, 7, 7, PAL["hair_dark"])
            fill_rect(body, hx + 2, hy + 4, 4, 4, PAL["hair_mid"])
            fill_rect(body, hx + 1, hy - 1, 10, 4, c_mid)
            fill_rect(body, hx + 1, hy + 1, 11, 3, c_dark)
            fill_rect(body, hx + 8, hy + 1, 3, 2, PAL["shirt_hi"])
            # Visor menonjol ke kanan
            fill_rect(body, hx + 8, hy + 3, 7, 2, c_deep)
            fill_rect(body, hx + 9, hy + 3, 5, 1, c_dark)
    else:
        # SISWI PEREMPUAN: Poni rapi, kilau rambut, kuncir dua & PITA TIM
        pigtail_lift = -1 if pose == "sprint" else 0
        if direction == "down":
            # Mahkota rambut & poni
            fill_rect(body, hx + 1, hy - 1, 10, 4, PAL["hair_dark"])
            fill_rect(body, hx, hy + 1, 12, 4, PAL["hair_dark"])
            fill_rect(body, hx + 2, hy, 8, 2, PAL["hair_mid"])
            fill_rect(body, hx + 3, hy + 1, 6, 1, PAL["hair_hi"])  # sheen
            # Helaian rambut samping wajah
            fill_rect(body, hx, hy + 5, 2, 5, PAL["hair_dark"])
            fill_rect(body, hx + 10, hy + 5, 2, 5, PAL["hair_dark"])
            # Kuncir dua kiri & kanan + pita warna tim
            fill_rect(body, hx - 3, hy + 4 + pigtail_lift, 3, 5, PAL["hair_dark"])
            put_px(body, hx - 2, hy + 5 + pigtail_lift, PAL["hair_mid"])
            fill_rect(body, hx + 12, hy + 4 + pigtail_lift, 3, 5, PAL["hair_dark"])
            put_px(body, hx + 13, hy + 5 + pigtail_lift, PAL["hair_mid"])
            # Pita rambut warna tim
            fill_rect(body, hx - 1, hy + 2, 2, 2, c_mid)
            put_px(body, hx - 1, hy + 2, c_hi)
            fill_rect(body, hx + 11, hy + 2, 2, 2, c_mid)
            put_px(body, hx + 12, hy + 2, c_hi)
        elif direction == "up":
            fill_rect(body, hx + 1, hy - 1, 10, 11, PAL["hair_dark"])
            fill_rect(body, hx, hy + 1, 12, 9, PAL["hair_dark"])
            fill_rect(body, hx + 2, hy + 1, 8, 6, PAL["hair_mid"])
            fill_rect(body, hx + 3, hy + 2, 6, 2, PAL["hair_hi"])
            fill_rect(body, hx - 3, hy + 4 + pigtail_lift, 3, 5, PAL["hair_dark"])
            fill_rect(body, hx + 12, hy + 4 + pigtail_lift, 3, 5, PAL["hair_dark"])
            fill_rect(body, hx - 1, hy + 2, 2, 2, c_mid)
            fill_rect(body, hx + 11, hy + 2, 2, 2, c_mid)
        elif direction == "left":
            fill_rect(body, hx + 1, hy - 1, 10, 4, PAL["hair_dark"])
            fill_rect(body, hx, hy + 1, 12, 3, PAL["hair_dark"])
            fill_rect(body, hx + 5, hy + 3, 7, 7, PAL["hair_dark"])
            fill_rect(body, hx + 3, hy + 1, 6, 2, PAL["hair_mid"])
            fill_rect(body, hx + 4, hy + 1, 4, 1, PAL["hair_hi"])
            # Kuncir belakang berkibar ke kanan
            fill_rect(body, hx + 11, hy + 3 + pigtail_lift, 4, 5, PAL["hair_dark"])
            put_px(body, hx + 13, hy + 4 + pigtail_lift, PAL["hair_mid"])
            fill_rect(body, hx + 10, hy + 2, 2, 2, c_mid)
            put_px(body, hx + 10, hy + 2, c_hi)
        elif direction == "right":
            fill_rect(body, hx + 1, hy - 1, 10, 4, PAL["hair_dark"])
            fill_rect(body, hx, hy + 1, 12, 3, PAL["hair_dark"])
            fill_rect(body, hx, hy + 3, 7, 7, PAL["hair_dark"])
            fill_rect(body, hx + 3, hy + 1, 6, 2, PAL["hair_mid"])
            fill_rect(body, hx + 4, hy + 1, 4, 1, PAL["hair_hi"])
            # Kuncir belakang berkibar ke kiri
            fill_rect(body, hx - 3, hy + 3 + pigtail_lift, 4, 5, PAL["hair_dark"])
            put_px(body, hx - 2, hy + 4 + pigtail_lift, PAL["hair_mid"])
            fill_rect(body, hx, hy + 2, 2, 2, c_mid)
            put_px(body, hx + 1, hy + 2, c_hi)

    # Tambahkan outline 1px gelap di seluruh karakter
    outlined_body = add_pixel_outline(body, PAL["out_char"])
    canvas.alpha_composite(outlined_body)

    # Efek kepulan debu / garis angin kecil saat SPRINT
    if pose == "sprint":
        dust_hi = (248, 250, 252, 235)
        dust_mid = (214, 222, 232, 195)
        if direction == "right":
            fill_rect(canvas, 4, 25, 3, 3, dust_mid)
            fill_rect(canvas, 5, 25, 2, 2, dust_hi)
            fill_rect(canvas, 2, 23, 2, 2, dust_hi)
        elif direction == "left":
            fill_rect(canvas, 25, 25, 3, 3, dust_mid)
            fill_rect(canvas, 25, 25, 2, 2, dust_hi)
            fill_rect(canvas, 28, 23, 2, 2, dust_hi)
        else:
            fill_rect(canvas, 6, 26, 3, 2, dust_hi)
            fill_rect(canvas, 23, 26, 3, 2, dust_hi)

    return canvas


def generate_all_characters():
    directions = ["down", "left", "right", "up"]
    poses = ["idle", "walk1", "walk2", "sprint"]

    for team in ("z", "x"):
        for gender in ("boy", "girl"):
            prefix = f"team_{team}_{gender}"
            # Spritesheet 4 kolom (pose) x 4 baris (arah), tiap sel 32x32
            sheet_1x = Image.new("RGBA", (32 * 4, 32 * 4), (0, 0, 0, 0))
            frames = {}
            for r_idx, d in enumerate(directions):
                for c_idx, p in enumerate(poses):
                    fr = draw_school_kid_frame(team, gender, d, p)
                    sheet_1x.paste(fr, (c_idx * 32, r_idx * 32))
                    frames[(d, p)] = fr

            # Simpan 1x (32x32) dan 2x (64x64)
            sheet_1x.save(os.path.join(DIRS["chars_1x"], f"{prefix}_sheet.png"))
            scale_nearest(sheet_1x, 2).save(os.path.join(DIRS["chars"], f"{prefix}_sheet.png"))

            for key_pose in ("idle", "sprint"):
                f1 = frames[("down", key_pose)]
                f1.save(os.path.join(DIRS["chars_1x"], f"{prefix}_{key_pose}.png"))
                scale_nearest(f1, 2).save(os.path.join(DIRS["chars"], f"{prefix}_{key_pose}.png"))


# ==============================================================================
# HELPER GUGUS DAUN PIXEL ART (Sculpted Pixel Leaf Clusters)
# ==============================================================================
def stamp_leaf_cluster(img: Image.Image, cx: int, cy: int, radius: int, rng: random.Random, wrap: bool = False):
    """Menggambar satu gugus dedaunan bertingkat bergaya 16-bit RPG (bukan noise acak)."""
    # Lapisan dasar gelap (bawah)
    fill_ellipse(img, cx, cy + 1, radius, radius * 0.88, PAL["leaf_1"], wrap=wrap)
    # Lapisan tengah
    fill_ellipse(img, cx, cy - 0.5, radius * 0.90, radius * 0.78, PAL["leaf_2"], wrap=wrap)
    # Lapisan terang menghadap cahaya matahari (kiri-atas)
    fill_ellipse(img, cx - radius * 0.14, cy - radius * 0.18, radius * 0.72, radius * 0.60, PAL["leaf_3"], wrap=wrap)
    fill_ellipse(img, cx - radius * 0.22, cy - radius * 0.30, radius * 0.45, radius * 0.36, PAL["leaf_4"], wrap=wrap)

    # Tekstur helai pucuk daun individual (crescent pixel stamps 2x1 / 2x2)
    n_tufts = max(4, radius)
    for _ in range(n_tufts):
        ang = rng.uniform(0, math.tau)
        dist = rng.uniform(0.15, 0.78) * radius
        lx = int(round(cx + math.cos(ang) * dist))
        ly = int(round(cy + math.sin(ang) * dist * 0.85))
        # Pilih warna sesuai posisi vertikal terhadap cahaya atas
        if ly < cy - radius * 0.22:
            col = PAL["leaf_5"] if rng.random() < 0.45 else PAL["leaf_4"]
        elif ly < cy + radius * 0.15:
            col = PAL["leaf_3"]
        else:
            col = PAL["leaf_1"] if rng.random() < 0.5 else PAL["leaf_0"]

        for dx, dy in ((0, 0), (1, 0), (0, 1)):
            if dx == 1 and dy == 1:
                continue
            tx = (lx + dx) % img.width if wrap else (lx + dx)
            ty = (ly + dy) % img.height if wrap else (ly + dy)
            put_px(img, tx, ty, col)


# ==============================================================================
# 2. BENTENG POHON BESAR (96x96 native -> 192x192 @2x)
# ==============================================================================
def draw_fortress_tree(team: str) -> Image.Image:
    """
    Menggambar Pohon Beringin / Pohon Rindang Besar Halaman Sekolah (96x96 native).
    team: 'z' (Biru), 'x' (Merah), atau 'neutral'
    Siluet tajuk + akar dirancang membulat agar selaras dengan hitbox lingkaran benteng.
    """
    rng = random.Random(101 if team == "z" else (202 if team == "x" else 303))
    canvas = Image.new("RGBA", (96, 96), (0, 0, 0, 0))
    solid = Image.new("RGBA", (96, 96), (0, 0, 0, 0))

    # Bayangan lembut tajuk pohon di rumput
    fill_ellipse(canvas, 48, 79, 34, 12, PAL["shadow_ground"])

    # --- BATANG POHON BESAR & AKAR MENJALAR ORGANIK (y=46..90) ---
    # Akar menjalar organik dari pangkal batang ke arah luar
    root_paths = [
        (40, 77, 24, 84, 3.4, True),
        (56, 77, 72, 84, 3.4, False),
        (43, 80, 31, 88, 3.2, True),
        (53, 80, 65, 88, 3.2, False),
        (48, 81, 47, 89, 3.0, True),
    ]
    for x0, y0, x1, y1, r_start, lit_left in root_paths:
        steps = 14
        for s in range(steps + 1):
            t = s / float(steps)
            rx = x0 + (x1 - x0) * t
            ry = y0 + (y1 - y0) * t + math.sin(t * math.pi) * 1.1
            rad = max(1.2, r_start * (1.0 - 0.62 * t))
            fill_ellipse(solid, rx, ry, rad * 1.25, rad * 0.8, PAL["bark_1"])
            hi_col = PAL["bark_3"] if lit_left else PAL["bark_2"]
            fill_ellipse(solid, rx - 0.4, ry - 0.5, rad * 0.85, rad * 0.5, hi_col)

    # Batang utama pohon besar (lebar & kokoh)
    for y in range(44, 86):
        t = (y - 44) / 42.0
        half_w = int(round(10 + 7 * (t ** 1.35)))
        for x in range(48 - half_w, 48 + half_w + 1):
            rel = (x - (48 - half_w)) / max(1, 2 * half_w)
            # Shading silinder kayu + alur kulit pohon vertikal
            groove = ((x * 3 + y // 3) % 7 == 0)
            if rel < 0.22:
                col = PAL["bark_3"] if not groove else PAL["bark_2"]
            elif rel < 0.48:
                col = PAL["bark_4"] if (rel < 0.34 and not groove) else PAL["bark_3"]
            elif rel < 0.76:
                col = PAL["bark_2"] if not groove else PAL["bark_1"]
            else:
                col = PAL["bark_0"] if groove else PAL["bark_1"]
            put_px(solid, x, y, col)

    # Lubang kayu kecil khas pohon tua halaman sekolah
    fill_ellipse(solid, 45, 60, 2.5, 3.2, PAL["bark_0"])
    fill_ellipse(solid, 45, 60, 1.5, 2.0, PAL["out_wood"])

    # --- PITA SABUK KAIN BENTENG & PANJI SEGITIGA SEKOLAH ---
    if team in ("z", "x"):
        c_hi = PAL["z_hi"] if team == "z" else PAL["x_hi"]
        c_mid = PAL["z_mid"] if team == "z" else PAL["x_mid"]
        c_dark = PAL["z_dark"] if team == "z" else PAL["x_dark"]
        c_deep = PAL["z_deep"] if team == "z" else PAL["x_deep"]

        # Sabuk kain melingkar di batang pohon (y=67..73)
        for y in range(67, 74):
            curve = int(round(1.5 * math.sin(((y - 67) / 6.0) * math.pi)))
            for x in range(35 - curve // 2, 62 + curve // 2):
                rel = (x - 35) / 27.0
                if y == 67 or y == 73:
                    col = c_deep
                elif rel < 0.35:
                    col = c_hi if y in (69, 70) else c_mid
                elif rel < 0.72:
                    col = c_mid
                else:
                    col = c_dark
                put_px(solid, x, y, col)
        # Garis putih tipis di tengah pita seragam sekolah
        for x in range(36, 61):
            if x % 2 == 0:
                put_px(solid, x, 70, PAL["shirt_hi"])

        # Simpul ikatan besar & ujung kain berkibar di sisi kanan batang
        fill_ellipse(solid, 57, 70, 3.2, 3.2, c_mid)
        put_px(solid, 56, 69, c_hi)
        for i in range(8):
            put_px(solid, 59 + i // 2, 72 + i, c_mid)
            put_px(solid, 60 + i // 2, 72 + i, c_dark)
            put_px(solid, 62 + i // 2, 71 + i, c_hi if i < 5 else c_mid)

    # --- TAJUK DEDAUNAN RINDANG BERLAPIS (Siluet Melingkar Top-Down) ---
    # Dasar massa gelap tajuk agar tidak berlubang
    fill_ellipse(solid, 48, 39, 39, 31, PAL["leaf_0"])

    # Gugus daun belakang/bawah -> tengah -> mahkota atas terkena matahari
    clusters = [
        # Lingkar bawah/belakang
        (20, 48, 13), (76, 48, 13), (30, 54, 13), (66, 54, 13), (48, 55, 14),
        # Lingkar samping luar
        (16, 36, 13), (80, 36, 13), (21, 24, 13), (75, 24, 13),
        # Lingkar atas belakang
        (34, 16, 13), (62, 16, 13), (48, 14, 14),
        # Lapisan tengah rimbun
        (28, 40, 14), (68, 40, 14), (48, 43, 15),
        (30, 28, 14), (66, 28, 14),
        # Mahkota utama atas (paling terang terkena sinar matahari)
        (40, 32, 15), (57, 32, 15),
        (42, 21, 14), (55, 22, 13), (48, 27, 15),
    ]
    for cx, cy, rad in clusters:
        stamp_leaf_cluster(solid, cx, cy, rad, rng)

    # Akar gantung pohon beringin menjuntai dari bawah tajuk
    for vx, vlen in ((23, 12), (29, 9), (67, 9), (73, 12)):
        for vy in range(54, 54 + vlen):
            put_px(solid, vx, vy, PAL["bark_1"] if vy % 2 == 0 else PAL["bark_2"])

    # Untaian bendera segitiga kecil (umbul-umbul tim sekolah) tergantung di bawah tajuk depan
    if team in ("z", "x"):
        c_hi = PAL["z_hi"] if team == "z" else PAL["x_hi"]
        c_mid = PAL["z_mid"] if team == "z" else PAL["x_mid"]
        c_dark = PAL["z_dark"] if team == "z" else PAL["x_dark"]
        for bx_start, bx_end in ((23, 39), (57, 73)):
            for xx in range(bx_start, bx_end + 1):
                sag = int(round(2.2 * math.sin(((xx - bx_start) / float(bx_end - bx_start)) * math.pi)))
                sy = 57 + sag
                put_px(solid, xx, sy, PAL["shirt_mid"])
                # Setiap 4px gantungkan bendera segitiga kecil selang-seling warna tim & putih
                rel_x = (xx - bx_start)
                if rel_x in (2, 7, 12):
                    is_team_col = (rel_x != 7)
                    f_main = c_mid if is_team_col else PAL["shirt_hi"]
                    f_sh = c_dark if is_team_col else PAL["shirt_sh"]
                    fill_rect(solid, xx - 1, sy + 1, 3, 2, f_main)
                    fill_rect(solid, xx - 1, sy + 3, 2, 1, f_sh)
                    put_px(solid, xx, sy + 4, f_sh)

    # Bunga-bunga kecil di tajuk pohon sesuai identitas tim
    if team in ("z", "x"):
        blossom_hi = PAL["z_hi"] if team == "z" else PAL["x_hi"]
        blossom_mid = PAL["z_mid"] if team == "z" else PAL["x_mid"]
    else:
        blossom_hi = PAL["flw_white"]
        blossom_mid = PAL["flw_yellow"]

    blossom_pts = [
        (24, 33), (35, 21), (59, 19), (71, 34),
        (31, 46), (52, 38), (64, 47), (44, 15), (20, 43), (74, 24)
    ]
    for bx, by in blossom_pts:
        put_px(solid, bx, by, blossom_hi)
        put_px(solid, bx + 1, by, blossom_mid)
        put_px(solid, bx, by + 1, blossom_mid)
        put_px(solid, bx - 1, by, blossom_mid)
        put_px(solid, bx, by - 1, PAL["flw_yellow"])

    outlined = add_pixel_outline(solid, PAL["out_leaf"])
    canvas.alpha_composite(outlined)
    return canvas


def draw_regen_ring(team: str, size: int = 128) -> Image.Image:
    """Indikator lingkaran Zona Regenerasi (+15% stamina) bergaya pixel art lembut."""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    cx = cy = (size - 1) / 2.0
    r_outer = size / 2.0 - 2
    c_main = (59, 130, 246) if team == "z" else (239, 68, 68)
    c_hi = (147, 197, 253) if team == "z" else (252, 165, 165)

    for y in range(size):
        for x in range(size):
            d = math.hypot(x - cx, y - cy)
            if d <= r_outer:
                # Aura sangat tipis di dalam zona
                if r_outer - 2.2 <= d <= r_outer:
                    # Garis putus-putus melingkar (dashed pixel ring)
                    ang = math.atan2(y - cy, x - cx)
                    seg = int(((ang + math.pi) / math.tau) * 32)
                    if seg % 2 == 0:
                        col = (*c_hi, 195) if d >= r_outer - 1.1 else (*c_main, 165)
                        img.putpixel((x, y), col)
                elif r_outer - 7 <= d < r_outer - 2.2:
                    img.putpixel((x, y), (*c_main, 26))
                else:
                    img.putpixel((x, y), (*c_main, 14))
    return img


def generate_fortresses():
    for team in ("z", "x", "neutral"):
        t1 = draw_fortress_tree(team)
        t1.save(os.path.join(DIRS["fortress_1x"], f"fortress_tree_{team}.png"))
        scale_nearest(t1, 2).save(os.path.join(DIRS["fortress"], f"fortress_tree_{team}.png"))

    for team in ("z", "x"):
        ring1 = draw_regen_ring(team, 128)
        ring1.save(os.path.join(DIRS["fortress_1x"], f"regen_zone_{team}.png"))
        scale_nearest(ring1, 2).save(os.path.join(DIRS["fortress"], f"regen_zone_{team}.png"))


# ==============================================================================
# 3. SEMAK-SEMAK TAMAN SEKOLAH (Sprites & Seamless Foliage Tile)
# ==============================================================================
def draw_bush_sprite(w: int, h: int, seed: int, revealed: bool = False) -> Image.Image:
    """Menggambar rumpun semak tempat bersembunyi (persegi membulat penuh gugus daun)."""
    rng = random.Random(seed)
    canvas = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    solid = Image.new("RGBA", (w, h), (0, 0, 0, 0))

    # Bayangan dasar semak
    fill_ellipse(canvas, w / 2.0, h - 4, w * 0.45, 4.5, PAL["shadow_ground"])

    # Massa daun dasar berbentuk rounded-rect agar menutup area hitbox BUSH dengan baik
    pad = 4
    fill_rect(solid, pad + 3, pad + 3, w - 2 * (pad + 3), h - 2 * pad - 4, PAL["leaf_0"])

    # Sebar gugus daun bertumpuk dari atas ke bawah
    step_x = 10
    step_y = 9
    centers = []
    for gy in range(pad + 7, h - pad - 4, step_y):
        for gx in range(pad + 7, w - pad - 4, step_x):
            jx = gx + rng.randint(-2, 2)
            jy = gy + rng.randint(-2, 2)
            rad = rng.randint(8, 11)
            centers.append((jy, jx, rad))
    # Pastikan keempat sudut terisi bulat
    for sx in (pad + 8, w - pad - 9):
        for sy in (pad + 8, h - pad - 8):
            centers.append((sy, sx, 9))

    centers.sort()  # gambar dari belakang (atas) ke depan (bawah)
    for cy, cx, rad in centers:
        stamp_leaf_cluster(solid, cx, cy, rad, rng)

    # Bunga-bunga kecil taman sekolah
    n_flowers = max(3, (w * h) // 450)
    for _ in range(n_flowers):
        fx = rng.randint(pad + 6, w - pad - 7)
        fy = rng.randint(pad + 6, h - pad - 8)
        fcol = PAL["flw_yellow"] if rng.random() < 0.6 else PAL["flw_white"]
        put_px(solid, fx, fy, PAL["flw_orange"] if fcol == PAL["flw_yellow"] else PAL["flw_yellow"])
        for dx, dy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            put_px(solid, fx + dx, fy + dy, fcol)

    outlined = add_pixel_outline(solid, PAL["out_leaf"])

    if revealed:
        # Mode Reveal (2 detik saat lawan menyentuh semak): sedikit transparan + indikator "!"
        px_data = outlined.load()
        for yy in range(h):
            for xx in range(w):
                r, g, b, a = px_data[xx, yy]
                if a > 0:
                    px_data[xx, yy] = (min(255, r + 18), min(255, g + 18), b, int(a * 0.72))
        canvas.alpha_composite(outlined)
        # Badge tanda seru kuning-merah kecil di tengah atas
        bx, by = w // 2 - 4, 2
        badge = Image.new("RGBA", (9, 13), (0, 0, 0, 0))
        fill_rect(badge, 1, 1, 7, 11, PAL["flw_yellow"])
        fill_rect(badge, 3, 2, 3, 5, PAL["x_dark"])
        fill_rect(badge, 3, 9, 3, 2, PAL["x_dark"])
        badge = add_pixel_outline(badge, PAL["out_char"])
        canvas.alpha_composite(badge, (bx, by))
    else:
        canvas.alpha_composite(outlined)

    return canvas


def draw_seamless_bush_tile(size: int = 32) -> Image.Image:
    """Tile dedaunan semak 100% seamless (wrap-around) untuk mengisi persegi BUSH ukuran apa pun."""
    rng = random.Random(777)
    img = Image.new("RGBA", (size, size), PAL["leaf_0"])
    pts = [
        (4, 5, 8), (18, 4, 9), (11, 13, 9), (26, 14, 8),
        (5, 23, 9), (20, 24, 9), (14, 28, 8), (29, 27, 8)
    ]
    for cx, cy, rad in pts:
        stamp_leaf_cluster(img, cx, cy, rad, rng, wrap=True)
    # Beberapa bunga kecil taman
    for fx, fy, fc in ((9, 8, PAL["flw_yellow"]), (24, 20, PAL["flw_white"])):
        put_px(img, fx, fy, PAL["flw_orange"])
        for dx, dy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            put_px(img, (fx + dx) % size, (fy + dy) % size, fc)
    return img


# ==============================================================================
# 4. TEMBOK BATA & BATU SEKOLAH (Tiles & 3/4 Top-Down Wall Segments)
# ==============================================================================
def draw_brick_wall_tile(size: int = 32) -> Image.Image:
    """Tile seamless tembok bata merah halaman sekolah (32x32 native)."""
    rng = random.Random(404)
    img = Image.new("RGBA", (size, size), PAL["mortar_mid"])
    brick_h = 8
    brick_w = 16

    for row in range(size // brick_h):
        y0 = row * brick_h
        # Garis nat semen horizontal
        fill_rect(img, 0, y0, size, 1, PAL["mortar_sh"])
        fill_rect(img, 0, y0 + 1, size, 1, PAL["mortar_hi"])
        offset = (brick_w // 2) if (row % 2 == 1) else 0

        for col_i in range(-1, size // brick_w + 1):
            x0 = col_i * brick_w + offset
            shade_pick = rng.choice([PAL["brick_1"], PAL["brick_2"], PAL["brick_2"], PAL["brick_0"]])
            for yy in range(y0 + 1, y0 + brick_h):
                for xx in range(x0 + 1, x0 + brick_w - 1):
                    wx = xx % size
                    if yy == y0 + 1:
                        c = PAL["brick_3"]
                    elif yy == y0 + brick_h - 1:
                        c = PAL["brick_0"]
                    else:
                        c = shade_pick
                    put_px(img, wx, yy, c)
            # Nat vertikal
            for yy in range(y0 + 1, y0 + brick_h):
                put_px(img, x0 % size, yy, PAL["mortar_sh"])
                put_px(img, (x0 + brick_w - 1) % size, yy, PAL["mortar_mid"])
            # Tekstur pori bata pixel
            px_speck = (x0 + rng.randint(3, 12)) % size
            py_speck = y0 + rng.randint(3, 5)
            put_px(img, px_speck, py_speck, PAL["brick_0"])
    return img


def draw_stone_wall_tile(size: int = 32) -> Image.Image:
    """Tile seamless tembok batako / batu abu-abu pagar sekolah."""
    rng = random.Random(505)
    img = Image.new("RGBA", (size, size), PAL["conc_dark"])
    bh, bw = 8, 16
    for row in range(size // bh):
        y0 = row * bh
        offset = (bw // 2) if (row % 2 == 1) else 0
        for col_i in range(-1, size // bw + 1):
            x0 = col_i * bw + offset
            base = rng.choice([PAL["conc_mid"], PAL["conc_sh"]])
            for yy in range(y0 + 1, y0 + bh - 1):
                for xx in range(x0 + 1, x0 + bw - 1):
                    wx = xx % size
                    c = PAL["conc_hi"] if yy == y0 + 1 else base
                    put_px(img, wx, yy, c)
    return img


def draw_wall_segment_horizontal() -> Image.Image:
    """Segmen tembok sekolah horizontal 3/4 top-down (topi beton di atas + muka bata merah di bawah)."""
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    # Garis outline atas & bawah
    fill_rect(img, 0, 0, 32, 32, PAL["out_stone"])
    # Topi beton atas (top surface y=1..12)
    fill_rect(img, 0, 1, 32, 11, PAL["conc_mid"])
    fill_rect(img, 0, 1, 32, 2, PAL["conc_hi"])
    fill_rect(img, 0, 10, 32, 2, PAL["conc_sh"])
    for sx in (0, 16):
        fill_rect(img, sx, 1, 1, 11, PAL["conc_sh"])
    # Bibir bayangan di bawah topi beton
    fill_rect(img, 0, 12, 32, 1, PAL["out_wood"])
    # Muka tembok bata merah (front face y=13..30)
    brick = draw_brick_wall_tile(32)
    img.paste(brick.crop((0, 0, 32, 18)), (0, 13))
    fill_rect(img, 0, 30, 32, 1, PAL["bark_0"])
    return img


def draw_wall_segment_vertical() -> Image.Image:
    """Segmen tembok sekolah vertikal 3/4 top-down (topi beton memanjang vertikal + lis bata merah di sisi)."""
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    fill_rect(img, 2, 0, 28, 32, PAL["out_stone"])
    # Lis dinding bata merah tipis yang terlihat di tepi kiri & kanan topi beton
    fill_rect(img, 3, 0, 3, 32, PAL["brick_1"])
    fill_rect(img, 26, 0, 3, 32, PAL["brick_0"])
    for y in range(0, 32, 6):
        fill_rect(img, 3, y, 3, 1, PAL["mortar_mid"])
        fill_rect(img, 26, y, 3, 1, PAL["mortar_sh"])
    # Topi beton utama memanjang vertikal di tengah (x=6..25)
    fill_rect(img, 6, 0, 20, 32, PAL["conc_mid"])
    fill_rect(img, 6, 0, 3, 32, PAL["conc_hi"])
    fill_rect(img, 23, 0, 3, 32, PAL["conc_sh"])
    # Sambungan nat lempeng beton tiap 16px
    for y in (0, 16):
        fill_rect(img, 6, y, 20, 1, PAL["conc_sh"])
        fill_rect(img, 6, y + 1, 20, 1, PAL["conc_hi"])
    return img


def draw_wall_pillar() -> Image.Image:
    """Tiang pilar beton & bata susun selang-seling sudut/ujung tembok sekolah (32x32 native)."""
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    fill_rect(img, 1, 1, 30, 30, PAL["out_stone"])
    # Topi pilar beton bertingkat di atas (y=2..14)
    fill_rect(img, 2, 2, 28, 12, PAL["conc_mid"])
    fill_rect(img, 2, 2, 28, 2, PAL["conc_hi"])
    fill_rect(img, 5, 4, 22, 6, PAL["conc_hi"])
    fill_rect(img, 2, 12, 28, 2, PAL["conc_sh"])
    fill_rect(img, 2, 14, 28, 1, PAL["out_wood"])
    # Muka depan pilar bata susun selang-seling (running bond, 3 lapis bata)
    brick = draw_brick_wall_tile(32)
    img.paste(brick.crop((2, 1, 28, 15)), (3, 15))
    # Sabuk plester dasar pilar
    fill_rect(img, 2, 28, 28, 2, PAL["conc_sh"])
    return img


def generate_props_and_walls():
    # Semak berbagai ukuran + varian reveal
    specs = [
        ("bush_small", 32, 32, 11, False),
        ("bush_medium", 64, 48, 22, False),
        ("bush_large", 80, 60, 33, False),
        ("bush_revealed", 64, 48, 22, True),
    ]
    for name, w, h, seed, rev in specs:
        b1 = draw_bush_sprite(w, h, seed, revealed=rev)
        b1.save(os.path.join(DIRS["props_1x"], f"{name}.png"))
        scale_nearest(b1, 2).save(os.path.join(DIRS["props"], f"{name}.png"))

    bt1 = draw_seamless_bush_tile(32)
    bt1.save(os.path.join(DIRS["tiles_1x"], "bush_foliage_tile.png"))
    scale_nearest(bt1, 2).save(os.path.join(DIRS["tiles"], "bush_foliage_tile.png"))

    # Tembok tiles & segmen
    wb1 = draw_brick_wall_tile(32)
    wb1.save(os.path.join(DIRS["tiles_1x"], "wall_brick_tile.png"))
    scale_nearest(wb1, 2).save(os.path.join(DIRS["tiles"], "wall_brick_tile.png"))

    ws1 = draw_stone_wall_tile(32)
    ws1.save(os.path.join(DIRS["tiles_1x"], "wall_stone_tile.png"))
    scale_nearest(ws1, 2).save(os.path.join(DIRS["tiles"], "wall_stone_tile.png"))

    for name, fn in (
        ("wall_horizontal", draw_wall_segment_horizontal),
        ("wall_vertical", draw_wall_segment_vertical),
        ("wall_pillar", draw_wall_pillar),
    ):
        seg = fn()
        seg.save(os.path.join(DIRS["props_1x"], f"{name}.png"))
        scale_nearest(seg, 2).save(os.path.join(DIRS["props"], f"{name}.png"))


# ==============================================================================
# 5. LANTAI LAPANGAN RUMPUT & PAVING PENJARA HALAMAN SEKOLAH (64x64 Seamless)
# ==============================================================================
def draw_grass_tile(size: int = 64) -> Image.Image:
    """Tile rumput halaman sekolah 100% seamless tanpa pola berulang mencolok."""
    rng = random.Random(888)
    base_col = (90, 168, 74, 255)
    soft_sh = (82, 157, 67, 255)
    soft_hi = (99, 178, 80, 255)
    img = Image.new("RGBA", (size, size), base_col)

    # Variasi mikro organik kecil (2-4px clusters) agar tidak membentuk pola blob berulang
    for _ in range(95):
        cx = rng.randint(0, size - 1)
        cy = rng.randint(0, size - 1)
        col = soft_sh if rng.random() < 0.55 else soft_hi
        for dx, dy in ((0, 0), (1, 0), (0, 1), (2, 0)):
            if rng.random() < 0.8:
                put_px(img, (cx + dx) % size, (cy + dy) % size, col)

    # Helai-helai rumput pixel halus (V-tufts & blade clusters) tersebar merata
    grid_n = 4
    cell = size // grid_n
    for gy_i in range(grid_n):
        for gx_i in range(grid_n):
            for _ in range(2):
                gx = (gx_i * cell + rng.randint(2, cell - 3)) % size
                gy = (gy_i * cell + rng.randint(2, cell - 3)) % size
                put_px(img, gx, gy, PAL["grass_deep"])
                put_px(img, (gx - 1) % size, (gy - 1) % size, PAL["grass_hi"])
                put_px(img, (gx + 1) % size, (gy - 1) % size, PAL["grass_hi"])
                if rng.random() < 0.45:
                    put_px(img, gx, (gy - 2) % size, PAL["grass_tip"])

    # Bunga semanggi mikro yang sangat halus
    for fx, fy, fc in ((18, 26, (238, 245, 235, 255)), (50, 54, (245, 224, 112, 255))):
        put_px(img, fx, fy, fc)
    return img


def draw_dirt_courtyard_tile(size: int = 64) -> Image.Image:
    """Tile tanah jalur halaman sekolah seamless halus tanpa pola blob besar."""
    rng = random.Random(999)
    c_base = (196, 164, 122, 255)
    c_dark = (185, 153, 112, 255)
    c_hi = (207, 176, 134, 255)
    c_pebble = (154, 126, 92, 255)
    img = Image.new("RGBA", (size, size), c_base)
    for _ in range(90):
        cx, cy = rng.randint(0, size - 1), rng.randint(0, size - 1)
        col = c_dark if rng.random() < 0.55 else c_hi
        for dx, dy in ((0, 0), (1, 0), (2, 0), (1, 1)):
            put_px(img, (cx + dx) % size, (cy + dy) % size, col)
    for _ in range(24):
        px, py = rng.randint(0, size - 1), rng.randint(0, size - 1)
        put_px(img, px, py, c_pebble)
        put_px(img, (px + 1) % size, py, c_hi)
    return img


def draw_prison_paving_tile(team: str, size: int = 64) -> Image.Image:
    """
    Tile area penjara (konblok halaman sekolah) dengan aksen garis kapur tim.
    Penjara bukan penghalang fisik bagi pemain bebas, melainkan batas area di lantai sekolah.
    """
    rng = random.Random(606 if team == "z" else 707)
    p_base = (204, 196, 182, 255)
    p_hi = (220, 213, 200, 255)
    p_sh = (182, 173, 158, 255)
    grout = (142, 134, 121, 255)

    img = Image.new("RGBA", (size, size), grout)
    bw, bh = 16, 8
    for row in range(size // bh):
        y0 = row * bh
        off = (bw // 2) if (row % 2 == 1) else 0
        for col_i in range(-1, size // bw + 1):
            x0 = col_i * bw + off
            tone = rng.choice([p_base, p_base, p_sh])
            for yy in range(y0 + 1, y0 + bh):
                for xx in range(x0 + 1, x0 + bw):
                    wx = xx % size
                    c = p_hi if yy == y0 + 1 else tone
                    put_px(img, wx, yy, c)

    # Sedikit rumput liar tumbuh di sela konblok
    for gx, gy in ((16, 16), (40, 48)):
        put_px(img, gx, gy, PAL["grass_dark"])
        put_px(img, gx + 1, gy - 1, PAL["grass_hi"])

    # Bingkai garis kapur putus-putus warna tim untuk versi kotak penjara (dan ubin lantai)
    return img


def draw_prison_zone_box(team: str, size: int = 80) -> Image.Image:
    """Kotak area penjara lengkap dengan lantai konblok + garis batas kapur putus-putus warna tim."""
    tile = draw_prison_paving_tile(team, 64)
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    for y in range(2, size - 2, 64):
        for x in range(2, size - 2, 64):
            crop_w = min(64, size - 2 - x)
            crop_h = min(64, size - 2 - y)
            img.paste(tile.crop((0, 0, crop_w, crop_h)), (x, y))

    c_hi = PAL["z_hi"] if team == "z" else PAL["x_hi"]
    c_mid = PAL["z_mid"] if team == "z" else PAL["x_mid"]
    c_dark = PAL["z_dark"] if team == "z" else PAL["x_dark"]

    # Garis kapur putus-putus tebal 3px di sekeliling batas penjara
    for i in range(size):
        dash = ((i // 5) % 2 == 0)
        if dash:
            for t in range(3):
                col = c_hi if t == 1 else c_mid
                put_px(img, i, t, col)
                put_px(img, i, size - 1 - t, col)
                put_px(img, t, i, col)
                put_px(img, size - 1 - t, i, col)
        else:
            put_px(img, i, 1, c_dark)
            put_px(img, i, size - 2, c_dark)
            put_px(img, 1, i, c_dark)
            put_px(img, size - 2, i, c_dark)
    return img


def generate_ground_tiles():
    g1 = draw_grass_tile(64)
    g1.save(os.path.join(DIRS["tiles_1x"], "grass_schoolyard.png"))
    scale_nearest(g1, 2).save(os.path.join(DIRS["tiles"], "grass_schoolyard.png"))

    d1 = draw_dirt_courtyard_tile(64)
    d1.save(os.path.join(DIRS["tiles_1x"], "dirt_courtyard.png"))
    scale_nearest(d1, 2).save(os.path.join(DIRS["tiles"], "dirt_courtyard.png"))

    for team in ("z", "x"):
        p1 = draw_prison_paving_tile(team, 64)
        p1.save(os.path.join(DIRS["tiles_1x"], f"prison_paving_{team}.png"))
        scale_nearest(p1, 2).save(os.path.join(DIRS["tiles"], f"prison_paving_{team}.png"))

        box1 = draw_prison_zone_box(team, 80)
        box1.save(os.path.join(DIRS["props_1x"], f"prison_zone_{team}.png"))
        scale_nearest(box1, 2).save(os.path.join(DIRS["props"], f"prison_zone_{team}.png"))


# ==============================================================================
# 6. PREVIEW CATALOG & MOCKUP ARENA PERTANDINGAN BENTENG KLASIK
# ==============================================================================
def generate_catalog_and_mockup():
    font = ImageFont.load_default()

    # --- A. KATALOG ASET (asset_catalog.png) ---
    cat_w, cat_h = 1040, 760
    cat = Image.new("RGBA", (cat_w, cat_h), (28, 34, 46, 255))
    draw = ImageDraw.Draw(cat)

    # Header
    draw.rectangle([0, 0, cat_w, 48], fill=(19, 24, 34, 255))
    draw.text((20, 16), "BENTENG KLASIK - 2D PIXEL ART ASSET PACK (TEMA ANAK SEKOLAH)", fill=(248, 250, 252, 255), font=font)

    # Panel 1: Benteng Pohon Besar
    draw.rounded_rectangle([16, 62, 508, 340], radius=8, fill=(39, 48, 63, 255), outline=(71, 85, 105, 255))
    draw.text((28, 72), "1. BENTENG POHON BESAR (FORTRESS Z & FORTRESS X)", fill=(147, 197, 253, 255), font=font)
    tree_z = Image.open(os.path.join(DIRS["fortress"], "fortress_tree_z.png"))
    tree_x = Image.open(os.path.join(DIRS["fortress"], "fortress_tree_x.png"))
    cat.alpha_composite(tree_z, (46, 102))
    cat.alpha_composite(tree_x, (282, 102))
    draw.text((88, 308), "fortress_tree_z.png", fill=(203, 213, 225, 255), font=font)
    draw.text((324, 308), "fortress_tree_x.png", fill=(203, 213, 225, 255), font=font)

    # Panel 2: Karakter Anak Sekolah (Tim Z Biru & Tim X Merah)
    draw.rounded_rectangle([524, 62, 1024, 340], radius=8, fill=(39, 48, 63, 255), outline=(71, 85, 105, 255))
    draw.text((536, 72), "2. KARAKTER ANAK SEKOLAH (IDLE & SPRINT - TIM Z & TIM X)", fill=(252, 165, 165, 255), font=font)

    char_items = [
        ("team_z_boy_idle.png", "Z Boy Idle", 548, 108),
        ("team_z_boy_sprint.png", "Z Boy Sprint", 664, 108),
        ("team_z_girl_idle.png", "Z Girl Idle", 780, 108),
        ("team_z_girl_sprint.png", "Z Girl Sprint", 896, 108),
        ("team_x_boy_idle.png", "X Boy Idle", 548, 222),
        ("team_x_boy_sprint.png", "X Boy Sprint", 664, 222),
        ("team_x_girl_idle.png", "X Girl Idle", 780, 222),
        ("team_x_girl_sprint.png", "X Girl Sprint", 896, 222),
    ]
    for fname, lbl, cx, cy in char_items:
        sp = Image.open(os.path.join(DIRS["chars"], fname))
        cat.alpha_composite(sp, (cx + 12, cy))
        draw.text((cx + 6, cy + 70), lbl, fill=(226, 232, 240, 255), font=font)

    # Panel 3: Semak-semak (Bush & Reveal)
    draw.rounded_rectangle([16, 356, 508, 740], radius=8, fill=(39, 48, 63, 255), outline=(71, 85, 105, 255))
    draw.text((28, 366), "3. SEMAK-SEMAK TAMAN SEKOLAH (BUSH & REVEAL 2s)", fill=(134, 239, 172, 255), font=font)
    b_med = Image.open(os.path.join(DIRS["props"], "bush_medium.png"))
    b_rev = Image.open(os.path.join(DIRS["props"], "bush_revealed.png"))
    b_lrg = Image.open(os.path.join(DIRS["props"], "bush_large.png"))
    b_sml = Image.open(os.path.join(DIRS["props"], "bush_small.png"))
    cat.alpha_composite(b_med, (44, 404))
    draw.text((54, 508), "bush_medium.png", fill=(203, 213, 225, 255), font=font)
    cat.alpha_composite(b_rev, (214, 404))
    draw.text((216, 508), "bush_revealed.png", fill=(203, 213, 225, 255), font=font)
    cat.alpha_composite(b_sml, (394, 420))
    draw.text((386, 508), "bush_small.png", fill=(203, 213, 225, 255), font=font)
    cat.alpha_composite(b_lrg, (64, 548))
    draw.text((92, 680), "bush_large.png (160x120)", fill=(203, 213, 225, 255), font=font)
    b_tile = Image.open(os.path.join(DIRS["tiles"], "bush_foliage_tile.png"))
    cat.alpha_composite(b_tile, (336, 576))
    cat.alpha_composite(b_tile, (400, 576))
    draw.text((336, 654), "bush_foliage_tile.png (x2)", fill=(203, 213, 225, 255), font=font)

    # Panel 4: Tembok Bata Sekolah, Rumput & Area Penjara
    draw.rounded_rectangle([524, 356, 1024, 740], radius=8, fill=(39, 48, 63, 255), outline=(71, 85, 105, 255))
    draw.text((536, 366), "4. TEMBOK SEKOLAH, LAPANGAN RUMPUT & AREA PENJARA", fill=(253, 224, 71, 255), font=font)

    w_hor = Image.open(os.path.join(DIRS["props"], "wall_horizontal.png"))
    w_pil = Image.open(os.path.join(DIRS["props"], "wall_pillar.png"))
    w_ver = Image.open(os.path.join(DIRS["props"], "wall_vertical.png"))
    w_brk = Image.open(os.path.join(DIRS["tiles"], "wall_brick_tile.png"))
    w_stn = Image.open(os.path.join(DIRS["tiles"], "wall_stone_tile.png"))

    # Rangkaian tembok contoh (pilar + 2 segmen horizontal + pilar)
    cat.alpha_composite(w_pil, (548, 404))
    cat.alpha_composite(w_hor, (612, 404))
    cat.alpha_composite(w_hor, (676, 404))
    cat.alpha_composite(w_pil, (740, 404))
    draw.text((554, 476), "wall_pillar + wall_horizontal (modular)", fill=(203, 213, 225, 255), font=font)

    cat.alpha_composite(w_ver, (832, 404))
    draw.text((820, 476), "wall_vertical", fill=(203, 213, 225, 255), font=font)
    cat.alpha_composite(w_brk, (926, 404))
    draw.text((920, 476), "brick_tile", fill=(203, 213, 225, 255), font=font)

    grass = Image.open(os.path.join(DIRS["tiles"], "grass_schoolyard.png"))
    dirt = Image.open(os.path.join(DIRS["tiles"], "dirt_courtyard.png"))
    prz = Image.open(os.path.join(DIRS["props"], "prison_zone_z.png"))

    cat.alpha_composite(grass.crop((0, 0, 112, 112)), (548, 520))
    draw.text((548, 642), "grass_schoolyard", fill=(203, 213, 225, 255), font=font)

    cat.alpha_composite(dirt.crop((0, 0, 112, 112)), (680, 520))
    draw.text((684, 642), "dirt_courtyard", fill=(203, 213, 225, 255), font=font)

    cat.alpha_composite(w_stn, (680, 666))
    draw.text((752, 692), "wall_stone_tile", fill=(203, 213, 225, 255), font=font)

    cat.alpha_composite(prz, (824, 514))
    draw.text((838, 682), "prison_zone_z.png", fill=(203, 213, 225, 255), font=font)

    cat.save(os.path.join(DIRS["preview"], "asset_catalog.png"))

    # --- B. MOCKUP ARENA IN-GAME (mockup_arena_preview.png - 1280x720) ---
    mw, mh = 1280, 720
    arena = Image.new("RGBA", (mw, mh), (0, 0, 0, 255))

    # 1. Tile rumput halaman sekolah di seluruh arena
    for yy in range(0, mh, grass.height):
        for xx in range(0, mw, grass.width):
            arena.paste(grass, (xx, yy))

    # 2. Zona Regenerasi di sekitar masing-masing Pohon Besar
    reg_z = Image.open(os.path.join(DIRS["fortress"], "regen_zone_z.png"))
    reg_x = Image.open(os.path.join(DIRS["fortress"], "regen_zone_x.png"))
    arena.alpha_composite(reg_z, (28, 232))
    arena.alpha_composite(reg_x, (996, 232))

    # 3. Area Penjara Tim Z & Tim X (di luar zona regen)
    prz_x = Image.open(os.path.join(DIRS["props"], "prison_zone_x.png"))
    arena.alpha_composite(prz, (268, 72))
    arena.alpha_composite(prz_x, (852, 488))

    # 4. Tembok bata tengah lapangan sekolah (vertikal & barikade pendek)
    arena.alpha_composite(w_pil, (608, 232))
    arena.alpha_composite(w_ver, (608, 296))
    arena.alpha_composite(w_ver, (608, 360))
    arena.alpha_composite(w_pil, (608, 424))

    arena.alpha_composite(w_pil, (416, 488))
    arena.alpha_composite(w_hor, (480, 488))
    arena.alpha_composite(w_pil, (544, 488))

    arena.alpha_composite(w_pil, (672, 168))
    arena.alpha_composite(w_hor, (736, 168))
    arena.alpha_composite(w_pil, (800, 168))

    # 5. Semak-semak tempat sembunyi
    arena.alpha_composite(b_lrg, (440, 180))
    arena.alpha_composite(b_lrg, (680, 412))
    arena.alpha_composite(b_rev, (540, 56))

    # 6. Benteng Pohon Besar Tim Z (Kiri) & Tim X (Kanan)
    arena.alpha_composite(tree_z, (60, 264))
    arena.alpha_composite(tree_x, (1028, 264))

    # 7. Anak-anak sekolah sedang bermain Benteng Klasik + Badge Nomor Global (0, 1..K, T)
    z_boy_0 = Image.open(os.path.join(DIRS["chars"], "team_z_boy_idle.png"))
    z_girl_sprint = scale_nearest(draw_school_kid_frame("z", "girl", "right", "sprint"), 2)
    z_boy_prison = Image.open(os.path.join(DIRS["chars"], "team_z_boy_idle.png"))

    x_girl_0 = Image.open(os.path.join(DIRS["chars"], "team_x_girl_idle.png"))
    x_boy_chase = scale_nearest(draw_school_kid_frame("x", "boy", "left", "sprint"), 2)
    x_girl_prison = Image.open(os.path.join(DIRS["chars"], "team_x_girl_idle.png"))

    placements = [
        (z_boy_0, 234, 344, "0", (37, 99, 235, 235)),         # Z1 menyentuh pohon Z (Nomor 0)
        (z_girl_sprint, 530, 340, "2", (37, 99, 235, 235)),   # Z2 sprint menyerang (Nomor 2)
        (x_boy_chase, 740, 326, "1", (220, 38, 38, 235)),     # X1 baru keluar, mengejar Z2 (Nomor 1)
        (x_girl_0, 982, 344, "0", (220, 38, 38, 235)),        # X2 menjaga pohon X (Nomor 0)
        (x_girl_prison, 316, 118, "7", (120, 30, 30, 235)),   # X3 tahanan di penjara Z (Nomor T=7)
        (z_boy_prison, 900, 534, "7", (25, 55, 130, 235)),    # Z3 tahanan di penjara X (Nomor T=7)
    ]

    mdraw = ImageDraw.Draw(arena)
    for sp, px, py, num_txt, badge_col in placements:
        arena.alpha_composite(sp, (px, py))
        # Badge nomor kepala & stamina bar mini
        bx, by = px + 22, py - 14
        mdraw.rounded_rectangle([bx, by, bx + 20, by + 13], radius=4, fill=badge_col, outline=(255, 255, 255, 230))
        mdraw.text((bx + 7, by + 1), num_txt, fill=(255, 255, 255, 255), font=font)

    # HUD Bar atas minimalis
    mdraw.rectangle([420, 10, 860, 42], fill=(20, 25, 35, 215), outline=(100, 116, 139, 255))
    mdraw.text((442, 20), "TIM Z (BIRU): 3   |   WAKTU 01:45   |   TIM X (MERAH): 3", fill=(248, 250, 252, 255), font=font)

    arena.save(os.path.join(DIRS["preview"], "mockup_arena_preview.png"))


def main():
    ensure_dirs()
    generate_all_characters()
    generate_fortresses()
    generate_props_and_walls()
    generate_ground_tiles()
    generate_catalog_and_mockup()
    print("Seluruh aset pixel art Benteng Klasik berhasil digenerate di:", ASSETS_DIR)


if __name__ == "__main__":
    main()
