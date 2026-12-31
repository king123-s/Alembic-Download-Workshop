#!/usr/bin/env python3
"""Alembic 素材统一化：去背景（真透明 / 棋盘 / 纯黑）+ 压进 Alembic 色板。

用法：
    python tools/recolor_assets.py
    python tools/recolor_assets.py --sat 0.78 --tint 0.16

输出目录默认 tools/recolor_out/：
    <原名>_recolor.png   去背 + 压色后的透明 RGBA
    preview_compare.png  原图 vs 压色后（铺在橡木底上）的对比总览
"""

import argparse
import os
from PIL import Image, ImageDraw
import numpy as np

# Alembic 设计 token（供阴影 / 高光分级染色与对比预览使用）
OAK = (0x1E, 0x18, 0x15)        # 深橡木背景
PARCHMENT = (0xF1, 0xE4, 0xCA)  # 羊皮纸高光
BRASS = (0xB6, 0x8B, 0x4C)      # 黄铜

DEFAULT_SRC = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "doc", "ui原型+交互参考", "素材",
)
DEFAULT_OUT = os.path.join(
    os.path.dirname(os.path.abspath(__file__)), "recolor_out"
)


def remove_background(im: Image.Image, strength: float = 1.0) -> Image.Image:
    """自动识别背景类型并去背，返回 RGBA。"""
    im = im.convert("RGBA")
    arr = np.asarray(im, dtype=np.uint8).copy()
    rgb = arr[..., :3].astype(np.float32)
    alpha = arr[..., 3].copy()

    # 1) 已有真实透明通道
    if alpha.min() < 200:
        # 轻度清理半透明灰白毛边
        alpha = np.clip((alpha.astype(np.float32) - 12) * 255 / 243, 0, 255).astype(np.uint8)
        arr[..., 3] = alpha
        return Image.fromarray(arr, "RGBA")

    # 2) 判断背景类型：纯黑 / 深灰棋盘 / 浅灰棋盘
    corner = np.concatenate([
        rgb[:64, :64].reshape(-1, 3), rgb[:64, -64:].reshape(-1, 3),
        rgb[-64:, :64].reshape(-1, 3), rgb[-64:, -64:].reshape(-1, 3),
    ])
    corner_lum = corner @ np.array([0.2126, 0.7152, 0.0722], dtype=np.float32)
    corner_spread = float(corner_lum.max() - corner_lum.min())
    corner_mean = float(corner_lum.mean())

    mx = rgb.max(axis=2)
    mn = rgb.min(axis=2)
    lum = rgb @ np.array([0.2126, 0.7152, 0.0722], dtype=np.float32)
    neutral = (mx - mn) < (22 * strength)

    if corner_mean < 20:
        # 纯黑背景：只去掉与四角连通的近黑区域
        bg_cand = neutral & (lum < 16 * strength)
    elif corner_spread > 18 and corner_mean > 170:
        # 浅灰棋盘：中性灰且亮度较高（棋盘两色一般 200~255）
        bg_cand = neutral & (lum > 165 / strength)
    else:
        # 深灰棋盘：中性深灰（棋盘两色一般 20~45）
        bg_cand = neutral & (lum < 65 * strength)

    # 从四角对候选背景做连通域扩散，避免误删元素内部的相近颜色
    # Pillow 13 的 floodfill 对 RGB 模式可靠，对 L 模式不生效，故用 RGB 掩码
    mask_gray = (np.where(bg_cand, 128, 0)).astype(np.uint8)
    mask_img = Image.fromarray(np.stack([mask_gray] * 3, axis=2), "RGB")
    w, h = mask_img.size
    seeds = [(0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1),
             (w // 2, 0), (w // 2, h - 1), (0, h // 2), (w - 1, h // 2)]
    for seed in seeds:
        if mask_img.getpixel(seed) == (128, 128, 128):
            ImageDraw.floodfill(mask_img, seed, (255, 255, 255), thresh=0)

    bg_mask = np.asarray(mask_img)[..., 0] == 255

    # 轻微羽化 1px 抗锯齿，避免硬边
    bg_u8 = Image.fromarray((bg_mask * 255).astype(np.uint8), "L")
    bg_soft = np.asarray(bg_u8.filter(ImageFilter_Gaussian(0.6)), dtype=np.float32) / 255.0
    new_alpha = np.clip(255 * (1 - bg_soft), 0, 255).astype(np.uint8)
    arr[..., 3] = np.minimum(alpha, new_alpha)
    return Image.fromarray(arr, "RGBA")


def ImageFilter_Gaussian(radius):
    from PIL import ImageFilter
    return ImageFilter.GaussianBlur(radius)


def recolor(im: Image.Image, sat: float = 0.82, warm: float = 0.025,
            tint: float = 0.12) -> Image.Image:
    """保持明度降饱和 + 轻微暖化 + 阴影/高光分别向橡木/羊皮纸 token 靠拢。"""
    arr = np.asarray(im.convert("RGBA"), dtype=np.float32)
    rgb = arr[..., :3] / 255.0
    a = arr[..., 3:4]

    lum = (rgb * np.array([0.2126, 0.7152, 0.0722], dtype=np.float32)).sum(axis=2, keepdims=True)
    out = lum + sat * (rgb - lum)                    # 降饱和，保留明暗层次
    out[..., 0:1] *= (1 + warm)                      # 暖化：略提红
    out[..., 2:3] *= (1 - warm)                      # 暖化：略压蓝

    oak = np.array(OAK, dtype=np.float32) / 255.0
    parchment = np.array(PARCHMENT, dtype=np.float32) / 255.0
    l = lum[..., 0]
    shadow_w = (tint * np.clip((0.38 - l) / 0.38, 0, 1))[..., None]
    hi_w = (tint * np.clip((l - 0.62) / 0.38, 0, 1))[..., None]
    out = out * (1 - shadow_w - hi_w) + oak * shadow_w + parchment * hi_w

    out = np.clip(out, 0, 1)
    res = np.concatenate([out * 255.0, a], axis=2).astype(np.uint8)
    return Image.fromarray(res, "RGBA")


def on_oak(im: Image.Image, size=(384, 256)) -> Image.Image:
    """把透明图铺到橡木底上，便于观察边缘与整体色调。"""
    bg = Image.new("RGBA", im.size, OAK + (255,))
    bg.alpha_composite(im)
    return bg.convert("RGB").resize(size, Image.Resampling.LANCZOS)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--src", default=DEFAULT_SRC)
    ap.add_argument("--out", default=DEFAULT_OUT)
    ap.add_argument("--sat", type=float, default=0.82, help="饱和度保留系数，0.82 表示降 18%")
    ap.add_argument("--warm", type=float, default=0.025, help="暖化强度")
    ap.add_argument("--tint", type=float, default=0.12, help="橡木/羊皮纸分级染色强度")
    ap.add_argument("--strength", type=float, default=1.0, help="去背阈值强度")
    args = ap.parse_args()

    os.makedirs(args.out, exist_ok=True)
    files = sorted(f for f in os.listdir(args.src)
                   if f.lower().endswith(".png") and not f.startswith("_"))
    if not files:
        raise SystemExit(f"未找到 PNG：{args.src}")

    rows = []
    for name in files:
        src_path = os.path.join(args.src, name)
        im = Image.open(src_path)
        cut = remove_background(im, args.strength)
        styled = recolor(cut, args.sat, args.warm, args.tint)
        stem = os.path.splitext(name)[0]
        out_path = os.path.join(args.out, stem + "_recolor.png")
        styled.save(out_path, optimize=True)
        alpha = np.asarray(styled)[..., 3]
        transparent_pct = float((alpha < 250).mean() * 100)
        print(f"{name}: 透明像素 {transparent_pct:.1f}% -> {out_path}")

        rows.append((name, on_oak(im.convert("RGBA")), on_oak(styled)))

    # 对比总览：左原图 / 右压色，均铺橡木底
    cw, ch = 384, 256
    gap, label_h = 12, 26
    sheet = Image.new("RGB", (cw * 2 + gap, (ch + label_h) * len(rows) + gap), OAK)
    draw = ImageDraw.Draw(sheet)
    for i, (name, before, after) in enumerate(rows):
        y = i * (ch + label_h)
        draw.text((4, y + 4), f"原图  {name}", fill=PARCHMENT)
        draw.text((cw + gap + 4, y + 4), "压色后（去背 + 色板统一）", fill=PARCHMENT)
        sheet.paste(before, (0, y + label_h))
        sheet.paste(after, (cw + gap, y + label_h))
    sheet_path = os.path.join(args.out, "preview_compare.png")
    sheet.save(sheet_path)
    print(f"对比总览 -> {sheet_path}")


if __name__ == "__main__":
    main()
