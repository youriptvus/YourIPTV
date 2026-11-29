"""Prepare proportional Android resources from this project's owner-supplied PNG masters."""
from pathlib import Path
import argparse
import hashlib
import json
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def contain(image, size, *, transparent=False):
    scale = min(size[0] / image.width, size[1] / image.height)
    fitted = image.resize(
        (max(1, int(image.width * scale)), max(1, int(image.height * scale))),
        Image.Resampling.LANCZOS,
    )
    canvas = Image.new('RGBA' if transparent else 'RGB', size,
                       (0, 0, 0, 0) if transparent else '#05080d')
    canvas.paste(fitted, ((size[0] - fitted.width) // 2, (size[1] - fitted.height) // 2))
    return canvas


def local_output(root, relative):
    path = root / relative
    if not path.resolve().is_relative_to(root.resolve()):
        raise ValueError('Artwork output must stay inside this project.')
    path.parent.mkdir(parents=True, exist_ok=True)
    return path


def prepare(source, root=ROOT):
    names = ['YourIPTV_App_Icon_1024.png', 'YourIPTV_App_Icon_512.png',
             'YourIPTV_Wallpaper_Background.png', 'YourIPTV_Extracted_Banner.png']
    images = {}
    for name in names:
        with Image.open(source / name) as loaded:
            images[name] = loaded.convert('RGBA')
    icon = images[names[0]]
    wallpaper = images[names[2]]
    if icon.size != (1024, 1024) or images[names[1]].size != (512, 512):
        raise ValueError('Expected the original 1024px and 512px square icon masters.')
    resource_root = Path('app/src/main/res')
    files = []
    for density, size in [('mdpi', 48), ('hdpi', 72), ('xhdpi', 96), ('xxhdpi', 144), ('xxxhdpi', 192)]:
        square = contain(icon, (size, size), transparent=True)
        round_icon = square.copy()
        mask = Image.new('L', (size, size), 0)
        ImageDraw.Draw(mask).ellipse((0, 0, size - 1, size - 1), fill=255)
        round_icon.putalpha(mask)
        for prefix in ('mipmap-', 'mipmap-television-'):
            for name, artwork in [('ic_launcher.png', square), ('ic_launcher_round.png', round_icon)]:
                path = local_output(root, resource_root / (prefix + density) / name)
                artwork.save(path)
                files.append(path)
        # A 108dp adaptive foreground is clipped to a 72dp viewport. Keep the complete
        # square master inside the central 66dp safe area so common masks retain the title.
        side = round(size * 108 / 48)
        safe = round(side * 66 / 108)
        foreground = Image.new('RGBA', (side, side), (0, 0, 0, 0))
        fitted = contain(icon, (safe, safe), transparent=True)
        foreground.paste(fitted, ((side - safe) // 2, (side - safe) // 2))
        path = local_output(root, resource_root / ('mipmap-' + density) / 'ic_launcher_foreground.png')
        foreground.save(path)
        files.append(path)
    for density, size in [('xhdpi', (320, 180)), ('xxxhdpi', (640, 360))]:
        path = local_output(root, resource_root / ('drawable-' + density) / 'banner.png')
        contain(wallpaper, size).save(path)
        files.append(path)
    exports = []
    for path in files:
        with Image.open(path) as exported:
            dimensions = list(exported.size)
        exports.append({'file': path.relative_to(root).as_posix(),
                        'sha256': sha(path), 'size': dimensions})
    provenance = {
        'ownerSupplied': True,
        'aiUsed': True,
        'method': 'Uniform proportional resampling and centered padding; no stretching or redraw.',
        'androidAdaptiveSafeAreaDp': 66,
        'masters': [{'file': name, 'sha256': sha(source / name),
                     'size': list(images[name].size)} for name in names],
        'exports': exports,
    }
    local_output(root, Path('branding/Artwork-Provenance.json')).write_text(
        json.dumps(provenance, indent=2) + '\n', encoding='utf-8')
    return provenance


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', type=Path, default=ROOT / 'branding/current')
    args = parser.parse_args()
    result = prepare(args.source)
    print(json.dumps({'exportedFiles': len(result['exports']), 'proportionalFit': True,
                      'adaptiveSafeAreaDp': 66}))
