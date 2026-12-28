#!/usr/bin/env python3
"""앱·패키지 아이콘을 그린다: 위치 핀에서 나가는 전파. (pip install cairocffi)"""
import math
from pathlib import Path

import cairocffi as cairo

PROJECT_ROOT = Path(__file__).resolve().parents[1]
ICON_SIZE = 192
BACKGROUND_COLOR = (0.09, 0.16, 0.24)
PIN_COLOR = (0.96, 0.97, 0.98)
SIGNAL_COLOR = (0.28, 0.81, 0.48)

surface = cairo.ImageSurface(cairo.FORMAT_ARGB32, ICON_SIZE, ICON_SIZE)
context = cairo.Context(surface)

corner_radius = 40
for corner_x, corner_y, start_angle in ((ICON_SIZE - corner_radius, corner_radius, -90), (ICON_SIZE - corner_radius, ICON_SIZE - corner_radius, 0),
                                        (corner_radius, ICON_SIZE - corner_radius, 90), (corner_radius, corner_radius, 180)):
    context.arc(corner_x, corner_y, corner_radius, math.radians(start_angle), math.radians(start_angle + 90))
context.close_path()
context.set_source_rgb(*BACKGROUND_COLOR)
context.fill()

pin_x, pin_y, pin_radius = 76, 78, 34
context.arc(pin_x, pin_y, pin_radius, math.radians(150), math.radians(30))
context.line_to(pin_x, 154)
context.close_path()
context.set_source_rgb(*PIN_COLOR)
context.fill()
context.arc(pin_x, pin_y, 13, 0, 2 * math.pi)
context.set_source_rgb(*BACKGROUND_COLOR)
context.fill()

context.set_source_rgb(*SIGNAL_COLOR)
context.set_line_width(12)
context.set_line_cap(cairo.LINE_CAP_ROUND)
for signal_radius in (56, 80):
    context.arc(pin_x, pin_y, signal_radius, math.radians(-38), math.radians(38))
    context.stroke()

for icon_path in ('app/res/drawable-nodpi/ic_launcher.png', 'package/res/icon.png'):
    surface.write_to_png(str(PROJECT_ROOT / icon_path))
