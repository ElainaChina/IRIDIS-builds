#!/usr/bin/env python3
"""从用户提供的悬浮球 Logo 原图（白底版，经飞书传输已压平）重拆身体/眼睛两张白色 alpha 蒙版。

分类依据（实测原图）：
- 背景：纯白 (255,255,255)，干净无噪
- 描边（身体）：中性暗色，核心值 ≈ (14,14,14)，与白底之间的抗锯齿过渡是「前景色×α + 白×(1-α)」
  → 对中性色有精确解 α = 255 - min(R,G,B)（按核心值 14 归一化到不透明）
- 眼睛：青色渐变（R 远小于 G/B），内部本应不透明 → 直接置 255；边缘羽化按同式估 α
- 取景：与旧蒙版对齐——内容按宽缩放至 192、垂直居中（旧蒙版 union bbox x:0-191, y:19-172）
"""
from PIL import Image
import numpy as np

import os

HERE = os.path.dirname(os.path.abspath(__file__))          # scripts/ball-masks
REPO = os.path.dirname(os.path.dirname(HERE))              # 仓库根
SRC = os.path.join(HERE, "ball_logo_src.webp")
OUT_DIR = os.path.join(REPO, "app/src/main/res/drawable-nodpi")
OUT_BODY = os.path.join(OUT_DIR, "ball_body_mask.png")
OUT_EYES = os.path.join(OUT_DIR, "ball_eyes_mask.png")
SIZE = 192
CORE = 14          # 描边核心最暗值（实测）
NOISE_FLOOR = 20   # α 低于此值视为背景噪声置 0

im = np.array(Image.open(SRC).convert("RGB")).astype(np.int32)
h, w, _ = im.shape
r, g, b = im[:, :, 0], im[:, :, 1], im[:, :, 2]
mn = im.min(axis=2)

# 内容掩码（含抗锯齿边缘）；背景纯白，阈值宽松也不引入噪声（后续 α 噪声地板兜底）
content = mn < 252

# 眼睛 = 青色系；羽化环 = 弱青色（抗锯齿边缘）
cyan = (g > r + 20) & (b > r + 20)
feather = (g > r + 8) & (b > r + 8) & ~cyan

# 身体 α：α = 255-min 对黑-白混合精确；按核心值归一化使描边核心不透明
ab = np.clip((255 - mn) * 255.0 / (255 - CORE), 0, 255)
ab[~content] = 0
ab[ab < NOISE_FLOOR] = 0
ab[cyan | feather] = 0          # 眼睛及其羽化环不属于身体

# 眼睛 α：内部实心 255，羽化环按亮度估 α（青-白混合下近似精确）
ae = np.zeros_like(ab)
ae[cyan] = 255.0
af = (255 - mn).astype(float)
af = np.clip(af, 40, 255)
ae[feather] = af[feather]
ae[~content] = 0

# 取景：内容 bbox → 等比适配 192×192 → 垂直/水平居中
ys, xs = np.nonzero(content)
x0, x1, y0, y1 = xs.min(), xs.max(), ys.min(), ys.max()
cw, ch = x1 - x0 + 1, y1 - y0 + 1
scale = SIZE / max(cw, ch)
nw, nh = max(1, round(cw * scale)), max(1, round(ch * scale))
ox, oy = (SIZE - nw) // 2, (SIZE - nh) // 2
print(f"content bbox {cw}x{ch} -> {nw}x{nh} @({ox},{oy})")


def emit(alpha: np.ndarray, path: str) -> None:
    crop = alpha[y0:y1 + 1, x0:x1 + 1]
    img = Image.fromarray(crop.astype(np.uint8), "L").resize((nw, nh), Image.LANCZOS)
    canvas = np.zeros((SIZE, SIZE), dtype=np.uint8)
    canvas[oy:oy + nh, ox:ox + nw] = np.array(img)
    out = np.zeros((SIZE, SIZE, 4), dtype=np.uint8)
    out[:, :, 0:3] = 255          # 白色 alpha 图
    out[:, :, 3] = canvas
    Image.fromarray(out, "RGBA").save(path)
    a = out[:, :, 3]
    print(path, "alpha255:", int((a == 255).sum()), "partial:", int(((a > 0) & (a < 255)).sum()))


emit(ab, OUT_BODY)
emit(ae, OUT_EYES)
