"""Local file picker and command-line entry point. No network access."""

import argparse
from datetime import datetime
import json
from pathlib import Path
import sys
from time import perf_counter
import webbrowser

import cv2
from PIL import Image

from date_recognition.ocr import OCR, Region, read_photo
from date_recognition.recognize import recognize
from date_recognition.report import describe, save_report
from date_recognition.rules import verify


def select_photos(args):
    import tkinter as tk
    from tkinter import filedialog, simpledialog
    root = tk.Tk()
    root.withdraw()
    try:
        root_dir = Path(__file__).resolve().parent
        samples = root_dir.parent / "test_images"
        selected = filedialog.askopenfilenames(
            title="选择瓶盖照片（可多选）", parent=root,
            initialdir=str(samples if samples.is_dir() else root_dir / "test_images"),
            filetypes=[("照片", "*.png *.jpg *.jpeg *.bmp *.webp")])
        if selected and args.days is None:
            args.days = simpledialog.askinteger(
                "核验设置", "输入本组照片的保质期天数（例如 30 或 35）\n点取消可仅识别日期。",
                parent=root, minvalue=2)
        return [Path(p) for p in selected]
    finally:
        root.destroy()


def expand(paths):
    for path in paths:
        if path.is_dir():
            for file in sorted(path.iterdir()):
                if file.is_file() and file.suffix.lower() in {".jpg", ".jpeg", ".png", ".webp", ".bmp"}:
                    yield file
        else:
            yield path


def inspect(engine, path, days, order_pd):
    started = perf_counter()
    image = read_photo(path)
    fields, state = recognize(engine, image)
    reading = {"status": ("UNREADABLE", "PARTIAL", "COMPLETE")[len(fields)]}
    crops = {}
    for name in ("PD", "BB"):
        field = fields.get(name)
        reading[name.lower()] = field.as_dict() if field else None
        if field:
            crops[name] = Region(field.corners, field.confidence).crop(image)
    verdict = verify(*[fields[k].digits if k in fields else None for k in ("PD", "BB")],
                     days=days, order_pd=order_pd, reading=state)
    return dict(file=path.name, days=days, reading=reading, verification=verdict,
                elapsedMs=round((perf_counter() - started) * 1000)), crops


def main():
    parser = argparse.ArgumentParser(description="电脑端瓶盖喷码识别，省略路径时打开选图窗口")
    parser.add_argument("paths", nargs="*", type=Path, help="单张图片、多张图片或目录")
    parser.add_argument("--days", type=int, help="保质期天数，不填则仅识别与检查日期合法性")
    parser.add_argument("--order-pd", help="可选工单生产日期 YYYY-MM-DD")
    parser.add_argument("--out", type=Path, default=Path(__file__).resolve().parent / "results")
    parser.add_argument("--open-report", action="store_true", help="在本机浏览器打开离线报告")
    args = parser.parse_args()
    if args.days is not None and args.days < 2:
        parser.error("--days 不能小于 2")
    interactive = not args.paths
    paths = args.paths or select_photos(args)
    if not paths:
        return 0
    files = list(expand(paths))
    if not files:
        parser.error("目录中没有找到可识别的图片")
    print(f"正在加载本地模型，待识别 {len(files)} 张照片…", flush=True)
    started = perf_counter()
    engine = OCR()
    init_ms = round((perf_counter() - started) * 1000)
    output = args.out / datetime.now().strftime("%Y%m%d-%H%M%S-%f")
    output.mkdir(parents=True)
    rows = []
    failed = False
    for path in files:
        try:
            row, crops = inspect(engine, path, args.days, args.order_pd)
        except (OSError, ValueError, RuntimeError, cv2.error, Image.DecompressionBombError) as exc:
            failed = True
            row, crops = dict(file=path.name, error=str(exc)), {}
        print(path.name, describe(row), flush=True)
        rows.append((row, crops))
    data = {"modelLoadMs": init_ms, "results": [row for row, _ in rows]}
    (output / "results.json").write_text(json.dumps(data, indent=2, ensure_ascii=False), encoding="utf8")
    report = output / "report.html"
    save_report(report, rows, init_ms)
    print(f"本地报告  {report.resolve()}")
    if interactive or args.open_report:
        webbrowser.open(report.resolve().as_uri())
    return int(failed)


if __name__ == "__main__":
    sys.exit(main())
