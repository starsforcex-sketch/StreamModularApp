#!/usr/bin/env python3
"""Genera los iconos de launcher de StreamModular (PNG por densidad + foreground adaptive)."""
from PIL import Image, ImageDraw
import os

RES = "/home/user/StreamModularApp/app/src/main/res"
DENSITIES = {"mdpi": 1.0, "hdpi": 1.5, "xhdpi": 2.0, "xxhdpi": 3.0, "xxxhdpi": 4.0}
SS = 8  # supersampling

BG_TOP = (26, 22, 48)
BG_BOTTOM = (11, 12, 18)
BORDER = (44, 42, 66)
TILE_A = (176, 132, 255)
TILE_B = (110, 69, 226)
WHITE = (255, 255, 255)


def lerp(c1, c2, t):
    return tuple(int(round(a + (b - a) * t)) for a, b in zip(c1, c2))


def rounded_rect_gradient(size, radius_ratio, transparent=False):
    """Fondo con degradado vertical y esquinas redondeadas."""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    grad = Image.new("RGBA", (size, size))
    d = ImageDraw.Draw(grad)
    for y in range(size):
        d.line([(0, y), (size, y)], fill=lerp(BG_TOP, BG_BOTTOM, y / max(1, size - 1)) + (255,))
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, size - 1, size - 1], radius=int(size * radius_ratio), fill=255
    )
    img.paste(grad, (0, 0), mask)
    return img


def draw_logo(img, center_scale=1.0):
    """Dibuja 4 tiles modulares + triángulo de play centrado."""
    size = img.size[0]
    d = ImageDraw.Draw(img)
    unit = size * center_scale
    tile = unit * 0.42
    gap = unit * 0.10
    origin = (size - (tile * 2 + gap)) / 2.0

    for row in range(2):
        for col in range(2):
            x = origin + col * (tile + gap)
            y = origin + row * (tile + gap)
            t = (row + col) / 2.0
            color = lerp(TILE_A, TILE_B, t)
            d.rounded_rectangle(
                [x, y, x + tile, y + tile],
                radius=int(tile * 0.26),
                fill=color + (255,),
            )

    # Triángulo de play (isósceles apuntando a la derecha), centrado ópticamente.
    # Se dibuja un contorno oscuro para separarlo de los tiles.
    tri_w = unit * 0.44
    tri_h = unit * 0.48
    cx = size / 2 + unit * 0.02
    cy = size / 2
    points = [
        (cx - tri_w / 2, cy - tri_h / 2),
        (cx - tri_w / 2, cy + tri_h / 2),
        (cx + tri_w / 2, cy),
    ]
    d.polygon(points, fill=BG_BOTTOM + (255,))
    d.line(points + [points[0]], fill=BG_BOTTOM + (255,), width=int(unit * 0.055), joint="curve")
    d.polygon(points, fill=WHITE + (255,))


def legacy_icon(px):
    big = px * SS
    img = rounded_rect_gradient(big, 0.23)
    draw_logo(img, center_scale=0.80)
    # borde sutil
    d = ImageDraw.Draw(img)
    d.rounded_rectangle(
        [0, 0, big - 1, big - 1],
        radius=int(big * 0.23),
        outline=BORDER + (255,),
        width=max(1, big // 96),
    )
    return img.resize((px, px), Image.LANCZOS)


def round_icon(px):
    big = px * SS
    img = rounded_rect_gradient(big, 0.0)
    draw_logo(img, center_scale=0.78)
    mask = Image.new("L", (big, big), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, big - 1, big - 1], fill=255)
    out = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    out.paste(img, (0, 0), mask)
    return out.resize((px, px), Image.LANCZOS)


def adaptive_foreground(px):
    """108dp canvas, contenido dentro de la zona segura central (~66%)."""
    big = px * SS
    img = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    draw_logo(img, center_scale=0.62)
    return img.resize((px, px), Image.LANCZOS)


def main():
    for name, scale in DENSITIES.items():
        folder = os.path.join(RES, f"mipmap-{name}")
        os.makedirs(folder, exist_ok=True)
        legacy_icon(int(48 * scale)).save(os.path.join(folder, "ic_launcher.png"))
        round_icon(int(48 * scale)).save(os.path.join(folder, "ic_launcher_round.png"))
        adaptive_foreground(int(108 * scale)).save(
            os.path.join(folder, "ic_launcher_foreground.png")
        )
        print(f"mipmap-{name}: {int(48 * scale)}px / fg {int(108 * scale)}px")

    docs = "/home/user/StreamModularApp/docs"
    os.makedirs(docs, exist_ok=True)
    preview = Image.new("RGBA", (640, 320), (13, 14, 20, 255))
    preview.paste(legacy_icon(256), (32, 32), legacy_icon(256))
    preview.paste(round_icon(256), (352, 32), round_icon(256))
    preview.convert("RGB").save(os.path.join(docs, "app-icon.png"))
    print("docs/app-icon.png")


if __name__ == "__main__":
    main()
