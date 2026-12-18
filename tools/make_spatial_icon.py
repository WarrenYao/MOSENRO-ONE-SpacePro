#!/usr/bin/env python3
"""Build MOSENRO ONE PICO Spatial launcher layers from the glass "M" icon.

The Spatial Desktop icon is not the mipmap launcher. It is the two-layer
stack declared by res/values/drawables_3d.xml (PXRC-Package-R1001):

  icon_3d_layer_0 / icon_3d_sdf_0   background
  icon_3d_layer_1 / icon_3d_sdf_1   foreground

SDF encoding, measured from the PICO template maps that shipped in this
repo (the white disc + blue cards the reviewer actually saw) and confirmed
against `pico-cli project icon create` 1.0.0, which emitted the SDF PNGs
checked in beside these layers (mean absolute error under 1 level):

  * 1024x1024, 8-bit RGBA PNG
  * R = G = B = A
  * 0 outside the layer's opaque shape (alpha < 128)
  * inside, an unsigned Euclidean distance to that boundary:
        value = clamp(round(distance_px / 32 * 255), 0, 255)
    so the field saturates at 255 once the pixel is 32px inside the edge.
    Gradient magnitude on the ramp is 255/32.

Background layer: dark obsidian radial gradient, fully opaque inside the
inscribed circle (PICO rejects transparent pixels there) and transparent
in the corners.

Foreground layer: the glass "M" and central orb, matted off that gradient.
The silhouette sits inside the 80% circular safe zone (radius <= 0.8 * 512)
so the system circular mask cannot clip it. Edge coverage is a 1px
antialiased rim using interior glass color, so the matte has no dark halo.
"""

from __future__ import annotations

import argparse
from pathlib import Path

import numpy as np
from PIL import Image
from scipy.ndimage import (
    binary_closing,
    binary_erosion,
    distance_transform_edt,
    gaussian_filter,
    label,
)

SIZE = 1024
CENTER = (SIZE - 1) / 2.0
SAFE_RADIUS = 0.80 * (SIZE / 2.0)  # 80% of the inscribed-circle radius
SDF_SPREAD_PX = 32.0
# Radial background fitted to the darkest ring of the source icon.
# bg(r) = c0 + c1 * exp(-(r / sigma)^2), per channel. Not pure black.
BG_PARAMS = (
    (14.54, 16.06, 249.08),  # R
    (24.02, 59.93, 280.50),  # G
    (28.12, 52.83, 301.03),  # B
)
SCORE_THRESHOLD = 18.0


def disk(radius: int) -> np.ndarray:
    y, x = np.ogrid[-radius : radius + 1, -radius : radius + 1]
    return (x * x + y * y) <= radius * radius


def radial_background(radius: np.ndarray) -> np.ndarray:
    bg = np.zeros(radius.shape + (3,), np.float32)
    for channel, (c0, c1, sigma) in enumerate(BG_PARAMS):
        bg[..., channel] = c0 + c1 * np.exp(-((radius / sigma) ** 2))
    return np.clip(bg, 0, 255)


def foreground_score(src: np.ndarray, bg: np.ndarray) -> np.ndarray:
    """How much a pixel belongs to the glass mark rather than the backdrop."""
    delta = src - bg
    luma = (
        0.2126 * delta[..., 0] + 0.7152 * delta[..., 1] + 0.0722 * delta[..., 2]
    )
    return (
        np.maximum(delta[..., 1], 0) * 0.55
        + np.maximum(delta[..., 2], 0) * 0.35
        + np.maximum(delta[..., 0], 0) * 0.25
        + np.maximum(luma, 0)
    )


def clean_mask(score: np.ndarray) -> np.ndarray:
    mask = score > SCORE_THRESHOLD
    component, count = label(mask)
    if count:
        sizes = np.bincount(component.ravel())
        keep = sizes >= 80
        keep[0] = False
        mask = keep[component]
    mask = binary_closing(mask, structure=disk(2))
    # Fill pinholes in the glass body. Leave the large counters of the M open.
    filled_labels, hole_count = label(~mask)
    if hole_count:
        sizes = np.bincount(filled_labels.ravel())
        # Background touches the border, so its component is huge. Small
        # enclosed holes are the ones whose component does not touch the edge.
        border = np.unique(
            np.concatenate(
                [
                    filled_labels[0, :],
                    filled_labels[-1, :],
                    filled_labels[:, 0],
                    filled_labels[:, -1],
                ]
            )
        )
        small = (sizes <= 64) & (np.arange(sizes.size) != 0)
        small[border] = False
        mask = mask | small[filled_labels]
    # The orb's bloom is a low-contrast halo. Thresholding it leaves a
    # serrated cap. Cut that halo back to the sharp glass/sphere edge,
    # which is the high-score contour directly beneath it.
    return _trim_orb_halo(mask, score)


def _trim_orb_halo(mask: np.ndarray, score: np.ndarray) -> np.ndarray:
    hard = score > 150.0
    trimmed = mask.copy()
    # The halo lives in the valley between the two peaks, above the orb.
    x0, x1 = 450, 590
    for x in range(x0, x1):
        column_hard = np.flatnonzero(hard[:, x])
        if column_hard.size == 0:
            continue
        edge = int(column_hard[0])
        # Only the soft cap above that edge. Leave the glass body below it.
        cap = slice(max(0, edge - 48), edge)
        soft = trimmed[cap, x] & (score[cap, x] < 120.0)
        trimmed[cap, x] = trimmed[cap, x] & ~soft
    # A 2px close restores a continuous rim if the cut nicked a real edge.
    trimmed = binary_closing(trimmed, structure=disk(1))
    # Smooth only the crown contour. The rest of the glass keeps its hard edge.
    crown = np.zeros(mask.shape, dtype=bool)
    crown[360:450, 450:590] = True
    softened = gaussian_filter(trimmed.astype(np.float32), 1.35) > 0.5
    trimmed = np.where(crown, softened, trimmed)
    return trimmed


def sdf_from_alpha(alpha: np.ndarray) -> np.ndarray:
    """Match the template SDF: interior distance, 32px spread, all channels.

    Pad with a 1px False border before EDT so shapes touching the canvas edge
    (like the circular background) do not produce edge-midpoint protrusions.
    """
    inside = alpha >= 128
    padded = np.pad(inside, 1, mode="constant", constant_values=False)
    distance = distance_transform_edt(padded)[1:-1, 1:-1]
    value = np.clip(np.rint(distance * (255.0 / SDF_SPREAD_PX)), 0, 255).astype(
        np.uint8
    )
    value[~inside] = 0
    return np.repeat(value[..., None], 4, axis=2)


def build_layers(src_rgb: np.ndarray) -> tuple[np.ndarray, np.ndarray, dict]:
    if src_rgb.shape != (SIZE, SIZE, 3):
        raise SystemExit(f"source icon must be {SIZE}x{SIZE} RGB, got {src_rgb.shape}")
    src = src_rgb.astype(np.float32)
    yy, xx = np.mgrid[0:SIZE, 0:SIZE]
    radius = np.sqrt((xx - CENTER) ** 2 + (yy - CENTER) ** 2)
    bg_rgb = radial_background(radius)

    mask = clean_mask(foreground_score(src, bg_rgb))
    # 1px rim: deep interior stays the original pixel, the rim takes the
    # nearest interior glass color so background does not fringe the edge.
    core = binary_erosion(mask, structure=disk(1), border_value=0)
    if int(core.sum()) < 1000:
        core = mask
    _, (near_y, near_x) = distance_transform_edt(~core, return_indices=True)
    coverage = gaussian_filter(mask.astype(np.float32), 0.65)
    interior = distance_transform_edt(mask) >= 1.25
    coverage[interior] = 1.0
    coverage[coverage < 0.04] = 0.0
    coverage = np.clip(coverage, 0, 1)

    fg = np.zeros((SIZE, SIZE, 4), np.float32)
    fg[..., :3] = src
    rim = (coverage > 0) & ~interior
    fg[rim, :3] = src[near_y[rim], near_x[rim]]
    fg[..., 3] = coverage * 255.0

    # Keep every painted pixel inside the circular safe zone.
    painted = coverage > 0
    max_radius = float(radius[painted].max()) if painted.any() else 0.0
    if max_radius > SAFE_RADIUS:
        scale = SAFE_RADIUS / max_radius
        raise SystemExit(
            f"foreground extends to r={max_radius:.1f}, outside the "
            f"{SAFE_RADIUS:.1f}px safe zone (scale {scale:.3f} required)"
        )

    circle = radius <= (SIZE / 2.0)
    layer0 = np.zeros((SIZE, SIZE, 4), np.uint8)
    layer0[..., :3] = np.clip(np.rint(bg_rgb), 0, 255).astype(np.uint8)
    layer0[..., 3] = np.where(circle, 255, 0).astype(np.uint8)

    layer1 = np.clip(np.rint(fg), 0, 255).astype(np.uint8)
    # Fully transparent pixels carry no edge color.
    layer1[layer1[..., 3] == 0, :3] = 0

    stats = {
        "max_radius": max_radius,
        "safe_radius": SAFE_RADIUS,
        "opaque_fg": int((layer1[..., 3] >= 128).sum()),
        "circle_transparent": int((circle & (layer0[..., 3] < 255)).sum()),
    }
    return layer0, layer1, stats


def composite(layer0: np.ndarray, layer1: np.ndarray) -> np.ndarray:
    fg = layer1.astype(np.float32)
    bg = layer0.astype(np.float32)
    alpha = fg[..., 3:4] / 255.0
    out = fg[..., :3] * alpha + bg[..., :3] * (1.0 - alpha)
    # Square canvas: corners outside the disc stay transparent in the layers,
    # so flatten them to the same obsidian edge color for the store image.
    return np.clip(np.rint(out), 0, 255).astype(np.uint8)


def circular_preview(flat: np.ndarray) -> np.ndarray:
    yy, xx = np.mgrid[0:SIZE, 0:SIZE]
    radius = np.sqrt((xx - CENTER) ** 2 + (yy - CENTER) ** 2)
    canvas = np.zeros((SIZE, SIZE, 4), np.uint8)
    inside = radius <= (SIZE / 2.0)
    canvas[inside, :3] = flat[inside]
    canvas[inside, 3] = 255
    return canvas


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--source",
        type=Path,
        default=Path("app/src/main/res/mipmap-xxxhdpi/ic_spatial_launcher.png"),
    )
    parser.add_argument(
        "--drawable",
        type=Path,
        default=Path("app/src/main/res/drawable"),
    )
    parser.add_argument(
        "--preview-dir",
        type=Path,
        default=None,
        help="Also write flattened and circular previews here.",
    )
    args = parser.parse_args()

    src = np.array(Image.open(args.source).convert("RGB"))
    layer0, layer1, stats = build_layers(src)
    sdf0 = sdf_from_alpha(layer0[..., 3])
    sdf1 = sdf_from_alpha(layer1[..., 3])

    args.drawable.mkdir(parents=True, exist_ok=True)
    outputs = {
        "icon_3d_layer_0.png": layer0,
        "icon_3d_layer_1.png": layer1,
        "icon_3d_sdf_0.png": sdf0,
        "icon_3d_sdf_1.png": sdf1,
    }
    for name, image in outputs.items():
        path = args.drawable / name
        Image.fromarray(image, "RGBA").save(path, "PNG", optimize=True)
        print(f"wrote {path} {image.shape[1]}x{image.shape[0]}")

    print(
        "foreground max radius {max_radius:.1f}px / safe {safe_radius:.1f}px, "
        "opaque fg pixels {opaque_fg}, circle transparency violations "
        "{circle_transparent}".format(**stats)
    )
    if stats["circle_transparent"] or stats["opaque_fg"] < 1000:
        raise SystemExit("layer sanity check failed")

    if args.preview_dir:
        args.preview_dir.mkdir(parents=True, exist_ok=True)
        flat = composite(layer0, layer1)
        Image.fromarray(flat, "RGB").save(args.preview_dir / "icon_flat.png")
        Image.fromarray(circular_preview(flat), "RGBA").save(
            args.preview_dir / "icon_circular.png"
        )
        # Foreground isolated on black, to judge the matte.
        fg_view = np.zeros((SIZE, SIZE, 3), np.uint8)
        a = layer1[..., 3:4].astype(np.float32) / 255.0
        fg_view = np.clip(layer1[..., :3].astype(np.float32) * a, 0, 255).astype(
            np.uint8
        )
        Image.fromarray(fg_view, "RGB").save(args.preview_dir / "icon_fg_on_black.png")
        print(f"previews in {args.preview_dir}")


if __name__ == "__main__":
    main()
