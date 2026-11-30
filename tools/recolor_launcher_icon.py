#!/usr/bin/env python3
"""지니브라우저 런처 아이콘 색 바꾸기 (v2.2.1, 요구사항 4).

v2.1.3 부터 아이콘은 흰 바탕 위의 **핑크 요정**(날개·몸통·지팡이 별)이었습니다.
이 스크립트는 그림의 모양과 안티에일리어싱은 그대로 두고, 색만 **요정 녹색**으로 옮깁니다.

  - 핑크 계열은 모두 같은 밝기(L) 축을 공유하므로(336~338°), 밝기별로 정해 둔
    에메랄드~민트 색표(stops)에 맞춰 칠합니다.
      · 몸통·별: 에메랄드(#1EC488 부근)
      · 날개 바깥(아주 옅은 부분): 민트~라임빛(#96ECC9 ~ #D2F6D6)
  - 흰 바탕·투명 여백·회색 안티에일리어싱 픽셀은 건드리지 않습니다.

사용:
    python3 tools/recolor_launcher_icon.py            # 모든 밀도(mipmap-*)를 그 자리에서 고칩니다
    python3 tools/recolor_launcher_icon.py --check     # 핑크가 남아 있는지 검사만 합니다
"""

import colorsys
import glob
import os
import sys

# 밝기(L) → 목표 색. 0.45(가장 진한 핑크) ~ 1.0(흰색) 사이를 잇습니다.
STOPS = [
    (0.45, (6, 112, 74)),
    (0.55, (10, 142, 92)),
    (0.62, (14, 165, 108)),
    (0.70, (30, 196, 136)),
    (0.80, (108, 224, 180)),
    (0.87, (150, 236, 201)),
    (0.93, (210, 246, 214)),
    (1.00, (255, 255, 255)),
]

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
RES = os.path.join(ROOT, "app", "src", "main", "res")


def target_color(light):
    light = min(1.0, max(0.0, light))
    for i in range(len(STOPS) - 1):
        l0, c0 = STOPS[i]
        l1, c1 = STOPS[i + 1]
        if l0 <= light <= l1:
            t = (light - l0) / (l1 - l0) if l1 > l0 else 0.0
            return tuple(round(c0[k] + (c1[k] - c0[k]) * t) for k in range(3))
    return STOPS[-1][1]


def is_pink(r, g, b):
    """핑크 계열인지: 빨강이 가장 크고, 초록이 파랑보다 작으며, 색이 살아 있는 픽셀."""
    if r <= g or r <= b:
        return False
    if g >= b:
        return False
    return (r - min(g, b)) >= 20


def recolor(im):
    px = im.load()
    width, height = im.size
    changed = 0
    for y in range(height):
        for x in range(width):
            r, g, b, a = px[x, y]
            if a == 0:
                continue
            if not is_pink(r, g, b):
                continue
            _, light, _ = colorsys.rgb_to_hls(r / 255.0, g / 255.0, b / 255.0)
            nr, ng, nb = target_color(light)
            px[x, y] = (nr, ng, nb, a)
            changed += 1
    return changed


def count_pink(im):
    px = im.load()
    width, height = im.size
    total = 0
    for y in range(height):
        for x in range(width):
            r, g, b, a = px[x, y]
            if a and is_pink(r, g, b):
                total += 1
    return total


def icon_paths():
    paths = []
    for folder in sorted(glob.glob(os.path.join(RES, "mipmap-*"))):
        if os.path.basename(folder) == "mipmap-anydpi-v26":
            continue
        paths.extend(sorted(glob.glob(os.path.join(folder, "*.png"))))
    return paths


def main():
    from PIL import Image  # noqa: F401  (Pillow 이 없으면 여기서 친절히 실패합니다)

    check_only = "--check" in sys.argv
    failed = False
    for path in icon_paths():
        im = Image.open(path).convert("RGBA")
        if check_only:
            left = count_pink(im)
            if left:
                print("PINK LEFT", left, os.path.relpath(path, ROOT))
                failed = True
            continue
        changed = recolor(im)
        im.save(path)
        print("recolored", changed, os.path.relpath(path, ROOT))
    if check_only and failed:
        sys.exit(1)
    print("OK" if not check_only else "OK: 핑크가 남아 있지 않습니다")


if __name__ == "__main__":
    main()
