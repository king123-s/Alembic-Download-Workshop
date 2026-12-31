"""Generate clean alchemy textures and nine-patch panels from bundled doc assets.

Uses direct RGB float math (no PIL alpha-pen compositing) so paper fibers are
subtle, and places the 9-patch marker frame strictly outside panel artwork.
"""
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "app" / "src" / "main" / "res" / "drawable-nodpi"
ASSETS = ROOT / "doc" / "ui原型+交互参考" / "素材" / "Fantasy Props MegaKit[Standard]" / "Textures"


def mirrored_tile(arr: np.ndarray) -> np.ndarray:
    h, w = arr.shape[:2]
    out = np.zeros((h * 2, w * 2, 3), dtype=np.float32)
    out[:h, :w] = arr
    out[:h, w:] = arr[:, ::-1]
    out[h:, :w] = arr[::-1, :]
    out[h:, w:] = arr[::-1, ::-1]
    return out


def make_parchment_tile() -> Image.Image:
    rng = np.random.default_rng(41)
    raw = Image.open(ASSETS / "T_Page_Noise.png").convert("L")
    patch = raw.crop((1200, 1200, 2600, 2600)).resize((128, 128), Image.Resampling.BOX)
    n = mirrored_tile(np.repeat(np.asarray(patch, dtype=np.float32)[..., None], 3, axis=-1))[..., 0]
    lo, hi = np.percentile(n, 5), np.percentile(n, 95)
    n = np.clip((n - lo) / max(hi - lo, 1.0), 0.0, 1.0)
    n = 0.35 + 0.30 * n

    dark = np.array([225.0, 203.0, 163.0])
    light = np.array([247.0, 235.0, 210.0])
    rgb = dark[None, None, :] * (1.0 - n[..., None]) + light[None, None, :] * n[..., None]
    rgb = np.clip(rgb + rng.normal(0.0, 1.5, (256, 256, 1)), 0, 255)
    im = Image.fromarray(rgb.astype(np.uint8), "RGB")

    r = np.random.default_rng(19)
    for _ in range(360):
        x, y = int(r.integers(0, 256)), int(r.integers(0, 254))
        length = int(r.choice([3, 5, 8, 12, 16]))
        shade = -6 if r.random() < 0.55 else 5
        dx, dy = min(255, x + length), min(255, y + int(r.choice([-1, 0, 0, 1])))
        for step in range(4):
            t = step / 4.0
            px = int(round(x + (dx - x) * t))
            py = int(round(y + (dy - y) * t))
            c0 = im.getpixel((px, py))
            im.putpixel((px, py), tuple(max(0, min(255, v + shade)) for v in c0))
    return im


def make_oak_tile() -> Image.Image:
    wood = Image.open(ASSETS / "T_Trim_Furniture_BaseColor.png").convert("L").crop((60, 80, 420, 440))
    patch = np.asarray(wood.resize((128, 128), Image.Resampling.BOX), dtype=np.float32)
    t = mirrored_tile(np.repeat(patch[..., None], 3, axis=-1))[..., 0]
    lo, hi = np.percentile(t, 5), np.percentile(t, 95)
    t = np.clip((t - lo) / max(hi - lo, 1.0), 0.0, 1.0)[..., None]
    low = np.array([22.0, 15.0, 11.0])
    high = np.array([58.0, 40.0, 28.0])
    rgb = low + (high - low) * t
    return Image.fromarray(np.uint8(np.clip(rgb, 0, 255)), "RGB")


def rounded_mask(size: int, radius: int, inset: int = 0) -> np.ndarray:
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        (inset, inset, size - 1 - inset, size - 1 - inset), radius=radius, fill=255
    )
    return np.asarray(mask, dtype=np.float32) > 127


def blend(dst: np.ndarray, color, alpha) -> np.ndarray:
    a = np.asarray(alpha, dtype=np.float32)
    if a.ndim == 2:
        a = a[..., None]
    col = np.asarray(color, dtype=np.float32)
    return dst * (1.0 - a) + col * a


def make_panel(name: str, kind: str, parchment_tile: Image.Image, oak_tile: Image.Image) -> None:
    size = 192
    radius = 22
    if kind == "parchment":
        tex = np.asarray(parchment_tile.resize((size, size), Image.Resampling.BILINEAR), dtype=np.float32)
        yy, xx = np.mgrid[0:size, 0:size]
        edge = np.minimum(np.minimum(xx, size - 1 - xx), np.minimum(yy, size - 1 - yy)).astype(np.float32)
        vignette = np.clip(1.0 - edge / 18.0, 0.0, 1.0) * 0.06
        canvas = tex * (1.0 - vignette[..., None]) + np.array([205, 176, 130]) * vignette[..., None]
        border_col = (126, 88, 38)
        rim_light = (255, 250, 232)
        rim_alpha = 0.25
    else:
        tex = np.asarray(oak_tile.resize((size, size), Image.Resampling.BILINEAR), dtype=np.float32)
        canvas = np.array([34.0, 25.0, 20.0])[None, None, :] * 0.70 + tex * 0.30
        border_col = (168, 128, 66)
        rim_light = (232, 202, 142)
        rim_alpha = 0.12

    mask = rounded_mask(size, radius, inset=0)
    canvas = canvas * mask[..., None]
    ring = mask & ~rounded_mask(size, radius, inset=2)
    canvas = blend(canvas, border_col, ring.astype(np.float32) * 0.95)
    inner_ring = rounded_mask(size, radius, inset=2) & ~rounded_mask(size, radius, inset=3)
    canvas = blend(canvas, rim_light, inner_ring.astype(np.float32) * rim_alpha)

    alpha = mask.astype(np.uint8) * 255
    local = Image.fromarray(np.dstack([np.clip(canvas, 0, 255).astype(np.uint8), alpha]), "RGBA")

    framed = Image.new("RGBA", (size + 2, size + 2), (0, 0, 0, 0))
    framed.paste(local, (1, 1))
    for c in range(34, size - 32):
        framed.putpixel((c + 1, 0), (0, 0, 0, 255))
        framed.putpixel((0, c + 1), (0, 0, 0, 255))
    for c in range(28, size - 26):
        framed.putpixel((c + 1, size + 1), (0, 0, 0, 255))
        framed.putpixel((size + 1, c + 1), (0, 0, 0, 255))
    framed.save(OUT / f"{name}.9.png", optimize=True)


if __name__ == "__main__":
    parchment = make_parchment_tile()
    parchment.save(OUT / "alchemy_parchment_tile.png", optimize=True)
    oak = make_oak_tile()
    oak.save(OUT / "alchemy_oak_tile.png", optimize=True)
    make_panel("alchemy_parchment_panel", "parchment", parchment, oak)
    make_panel("alchemy_dark_panel", "dark", parchment, oak)
    for stale in ("alchemy_brass_button.9.png", "alchemy_cta_button.9.png"):
        stale_path = OUT / stale
        if stale_path.exists():
            stale_path.unlink()
    print("clean alchemy textures and nine-patch panels generated")
