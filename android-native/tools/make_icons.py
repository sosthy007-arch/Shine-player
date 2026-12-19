#!/usr/bin/env python3
"""Génère le logo SHINE PLAYER (triangle de lecture doré + étincelle sur fond bleu nuit) et toutes les icônes Android.
Sortie : android-native/icons/<dossier mipmap>/ic_launcher*.png et logo-512.png (version Play Store)."""
import os
from PIL import Image, ImageDraw, ImageFilter

OUT = os.path.join(os.path.dirname(__file__), "..", "icons")
GOLD_TOP, GOLD_BOTTOM = (247, 224, 168), (212, 162, 74)
NAVY_TOP, NAVY_BOTTOM = (16, 52, 122), (5, 17, 58)
M = 1024  # taille maîtresse

def gradient(size, top, bottom):
    img = Image.new("RGB", (size, size))
    px = img.load()
    for y in range(size):
        t = y / (size - 1)
        c = tuple(round(top[i] + (bottom[i] - top[i]) * t) for i in range(3))
        for x in range(size):
            px[x, y] = c
    return img

def star(draw, cx, cy, r, fill):
    """Étincelle à quatre branches."""
    k = r * 0.22
    draw.polygon([(cx, cy - r), (cx + k, cy - k), (cx + r, cy), (cx + k, cy + k),
                  (cx, cy + r), (cx - k, cy + k), (cx - r, cy), (cx - k, cy - k)], fill=fill)

def foreground():
    """Symbole seul sur fond transparent, contenu dans la zone sûre des icônes adaptatives (≈ 60 %)."""
    layer = Image.new("L", (M, M), 0)
    d = ImageDraw.Draw(layer)
    # triangle de lecture, coins arrondis, légèrement décalé à droite pour paraître centré
    cx, cy, h = M * 0.515, M * 0.52, M * 0.40
    w = h * 0.88
    pts = [(cx - w / 2, cy - h / 2), (cx - w / 2, cy + h / 2), (cx + w / 2, cy)]
    r = M * 0.035
    d.polygon(pts, fill=255)
    d.line(pts + [pts[0]], fill=255, width=int(r * 2), joint="curve")
    for x, y in pts:
        d.ellipse([x - r, y - r, x + r, y + r], fill=255)
    mask = layer.filter(ImageFilter.GaussianBlur(1.2))
    gold = gradient(M, GOLD_TOP, GOLD_BOTTOM)
    out = Image.new("RGBA", (M, M), (0, 0, 0, 0))
    out.paste(gold, (0, 0), mask)
    # étincelle « shine » en haut à droite
    spark = Image.new("L", (M, M), 0)
    star(ImageDraw.Draw(spark), M * 0.68, M * 0.33, M * 0.115, 255)
    spark = spark.filter(ImageFilter.GaussianBlur(1.0))
    out.paste(Image.new("RGB", (M, M), (255, 255, 255)), (0, 0), spark)
    return out

def background():
    return gradient(M, NAVY_TOP, NAVY_BOTTOM).convert("RGBA")

def rounded(img, radius_ratio):
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, img.size[0] - 1, img.size[1] - 1],
                                           radius=int(img.size[0] * radius_ratio), fill=255)
    out = img.copy(); out.putalpha(mask); return out

def circle(img):
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).ellipse([0, 0, img.size[0] - 1, img.size[1] - 1], fill=255)
    out = img.copy(); out.putalpha(mask); return out

def save(img, size, path):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.resize((size, size), Image.LANCZOS).save(path, optimize=True)

fg, bg = foreground(), background()
full = Image.alpha_composite(bg, fg)          # icône pleine (anciennes versions d'Android)
legacy_square = rounded(full, 0.22)
legacy_round = circle(full)
densities = {"mdpi": (48, 108), "hdpi": (72, 162), "xhdpi": (96, 216), "xxhdpi": (144, 324), "xxxhdpi": (192, 432)}
for name, (legacy, adaptive) in densities.items():
    d = os.path.join(OUT, "mipmap-" + name)
    save(legacy_square, legacy, os.path.join(d, "ic_launcher.png"))
    save(legacy_round, legacy, os.path.join(d, "ic_launcher_round.png"))
    save(fg, adaptive, os.path.join(d, "ic_launcher_foreground.png"))
save(rounded(full, 0.22), 512, os.path.join(OUT, "logo-512.png"))
save(full.convert("RGB"), 64, os.path.join(OUT, "favicon-64.png"))
print("icônes générées dans", os.path.abspath(OUT))
