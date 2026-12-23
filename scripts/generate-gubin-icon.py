#!/usr/bin/env python3
"""Generate launcher icon artwork while keeping the licensed Gubin portrait unchanged."""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "assets/gubin_portrait_source.png"
FOREGROUND = ROOT / "app/src/main/res/drawable-nodpi/gubin_icon_foreground.png"
RES = ROOT / "app/src/main/res"
OUTER = 1024
BG_TOP = (12, 43, 77)
BG_EDGE = (5, 20, 39)
CYAN = (91, 213, 232)
GOLD = (239, 190, 113)


def make_background(size: int) -> Image.Image:
    """Quiet blue radial gradient; no generated/retouched face details."""
    px = Image.new("RGB", (size, size))
    pix = px.load()
    cx = cy = (size - 1) / 2
    max_radius = (2 ** 0.5) * size / 2
    for y in range(size):
        for x in range(size):
            distance = ((x - cx) ** 2 + (y - cy) ** 2) ** 0.5 / max_radius
            t = min(1.0, max(0.0, distance * 1.2))
            # Smooth radial blend, brighter behind the portrait.
            t = t * t * (3 - 2 * t)
            pix[x, y] = tuple(round(BG_TOP[i] * (1 - t) + BG_EDGE[i] * t) for i in range(3))
    return px


def make_foreground(size: int, portrait: Image.Image) -> Image.Image:
    scale = size / OUTER
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    center = size // 2
    draw = ImageDraw.Draw(layer)

    # A restrained halo and double rim make the portrait read clearly at small sizes.
    halo = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    hd = ImageDraw.Draw(halo)
    radius = round(358 * scale)
    box = (center - radius, center - radius, center + radius, center + radius)
    hd.ellipse(box, fill=(37, 147, 191, 48))
    halo = halo.filter(ImageFilter.GaussianBlur(max(1, round(22 * scale))))
    layer.alpha_composite(halo)
    draw = ImageDraw.Draw(layer)

    outer_r = round(354 * scale)
    draw.ellipse((center-outer_r, center-outer_r, center+outer_r, center+outer_r),
                 fill=(7, 25, 47, 255), outline=(*CYAN, 255), width=max(1, round(8 * scale)))
    gold_r = round(337 * scale)
    draw.ellipse((center-gold_r, center-gold_r, center+gold_r, center+gold_r),
                 outline=(*GOLD, 255), width=max(1, round(4 * scale)))

    diameter = round(652 * scale)
    photo = portrait.resize((diameter, diameter), Image.Resampling.LANCZOS).convert("RGBA")
    mask = Image.new("L", (diameter, diameter), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, diameter - 1, diameter - 1), fill=255)
    photo.putalpha(mask)
    layer.alpha_composite(photo, (center - diameter // 2, center - diameter // 2))

    # A fine inner rim separates the unaltered photograph from the blue field.
    draw = ImageDraw.Draw(layer)
    inner_r = round((diameter / 2) + 2 * scale)
    draw.ellipse((center-inner_r, center-inner_r, center+inner_r, center+inner_r),
                 outline=(255, 255, 255, 130), width=max(1, round(2 * scale)))
    return layer


def circle_mask(size: int) -> Image.Image:
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, size - 1, size - 1), fill=255)
    return mask


def main() -> None:
    portrait = Image.open(SOURCE).convert("RGB")
    # This foreground file contains only the portrait medallion and transparent margins.
    foreground = make_foreground(OUTER, portrait)
    foreground.save(FOREGROUND, optimize=True)

    background = make_background(OUTER).convert("RGBA")
    icon = background.copy()
    icon.alpha_composite(foreground)
    icon_rgb = icon.convert("RGB")

    # Keep pre-adaptive launcher assets and store listing artwork in sync.
    densities = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for density, size in densities.items():
        folder = RES / f"mipmap-{density}"
        folder.mkdir(parents=True, exist_ok=True)
        square = icon_rgb.resize((size, size), Image.Resampling.LANCZOS)
        square.save(folder / "ic_launcher.webp", "WEBP", quality=96, method=6)
        round_icon = square.convert("RGBA")
        round_icon.putalpha(circle_mask(size))
        round_icon.save(folder / "ic_launcher_round.webp", "WEBP", lossless=True, method=6)

    listing_icon = ROOT / "fastlane/metadata/android/en-US/images/icon.png"
    listing_icon.parent.mkdir(parents=True, exist_ok=True)
    icon_rgb.resize((512, 512), Image.Resampling.LANCZOS).save(listing_icon, optimize=True)

    preview = ROOT / "gubin-dpi-icon-preview.png"
    icon_rgb.save(preview, optimize=True)
    print(f"Wrote {preview}")


if __name__ == "__main__":
    main()
