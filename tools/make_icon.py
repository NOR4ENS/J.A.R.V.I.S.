"""Rebuild the Windows icon with Python 3.11+ and Pillow 11.3.

Run python tools/make_icon.py [--preview path.png]. The app build uses the
checked-in ICO directly and does not require Pillow.
"""
import argparse
from io import BytesIO
from pathlib import Path
from struct import pack

from PIL import Image, ImageDraw


OUTPUT = Path(__file__).resolve().parents[1] / 'windows' / 'Jarvis.ico'
SIZES = (16, 20, 24, 32, 40, 48, 64, 128, 256)

# Left edge, width and height of each capsule up to the central peak. At
# tray sizes the spaces between bars should still land on whole pixels.
SMALL = {
    16: ((3, 1, 2), (5, 1, 6), (7, 2, 10)),
    20: ((3, 2, 4), (6, 2, 8), (9, 2, 12)),
    24: ((4, 2, 4), (7, 2, 8), (11, 2, 14)),
    32: ((5, 3, 6), (10, 3, 12), (14, 4, 18)),
}


def render(size):
    scale = 8
    side = size * scale
    image = Image.new('RGBA', (side, side))
    draw = ImageDraw.Draw(image)

    def disk(inset, color):
        p = round(inset * scale)
        draw.ellipse((p, p, side - 1 - p, side - 1 - p), color)

    # A navy rim separates the mint ring from a light taskbar.
    rim = max(.5, size * .027)
    ring = max(1.25, size * .058)
    disk(0, '#061522')
    disk(rim, '#65f6d6')
    disk(rim + ring, '#071923')
    if size >= 40:
        disk(rim + ring + size * .035, '#163e49')
        disk(rim + ring + size * .047, '#0b2633')

    bars = SMALL.get(size) or [(size * x, size * .0875, size * h)
                               for x, h in ((.185, .17), (.321, .355), (.45625, .57))]
    for (x, width, height), color in zip(bars, ('#63f7d6', '#8effe3', '#e6fff9')):
        left, width, height = (round(value * scale) for value in (x, width, height))
        top = (side - height) // 2
        for pos in {left, side - left - width}:
            draw.rounded_rectangle((pos, top, pos + width - 1, top + height - 1),
                                   width // 2, color)
    return image.resize((size, size), Image.Resampling.LANCZOS)


def encode(image):
    size = image.width
    if size == 256:
        buffer = BytesIO()
        image.save(buffer, 'PNG')
        return buffer.getvalue()
    # System.Drawing on .NET Framework expects DIBs for smaller frames.
    # Each stores bottom-up BGRA pixels followed by a DWORD-padded AND mask.
    pixels = image.transpose(Image.Transpose.FLIP_TOP_BOTTOM)
    stride = ((size + 31) // 32) * 4
    mask = bytearray(stride * size)
    for y in range(size):
        for x in range(size):
            if not pixels.getpixel((x, y))[3]:
                mask[y * stride + x // 8] |= 128 >> (x % 8)
    header = pack('<IiiHH6I', 40, size, size * 2, 1, 32, 0, size * size * 4, 0, 0, 0, 0)
    return header + pixels.tobytes('raw', 'BGRA') + mask


def write_icon(images):
    data = bytearray(pack('<HHH', 0, 1, len(images)))
    frames = bytearray()
    start = len(data) + 16 * len(images)
    for size, image in images.items():
        frame = encode(image)
        data += pack('<BBBBHHII', size % 256, size % 256, 0, 0, 1, 32,
                     len(frame), start + len(frames))
        frames += frame
    OUTPUT.write_bytes(data + frames)


def preview(images, path):
    width = sum(images) + 10 * len(images) + 96 + 30
    sheet = Image.new('RGB', (width, 560))
    for y, background in ((0, '#1b1c20'), (280, '#f7f7f7')):
        sheet.paste(background, (0, y, sheet.width, y + 280))
        x = 15
        for image in images.values():
            sheet.paste(image, (x, y + 140 - image.width // 2), image)
            x += image.width + 10
        large = images[16].resize((96, 96), Image.Resampling.NEAREST)
        sheet.paste(large, (x, y + 92), large)
    sheet.save(path)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--preview', type=Path)
    args = parser.parse_args()
    icons = {size: render(size) for size in SIZES}
    write_icon(icons)
    if args.preview:
        preview(icons, args.preview)
