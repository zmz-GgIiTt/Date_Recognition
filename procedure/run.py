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
from date_recognition.rules import DEFAULT_DEDUCTION, rule_error, verify


def ask_rule(root, default_deduction):
    import tkinter as tk
    from tkinter import simpledialog, ttk

    class RuleDialog(simpledialog.Dialog):
        def body(self, frame):
            self.days = tk.StringVar()
            self.deduction = tk.StringVar(value=str(default_deduction))
            ttk.Label(frame, text="本组照片共用同一条规则").grid(
                row=0, columnspan=2, padx=12, pady=8, sticky="w")
            for i, (label, var) in enumerate((("保质期（天）", self.days),
                                               ("扣减天数", self.deduction)), 1):
                ttk.Label(frame, text=label).grid(row=i, column=0, padx=12, sticky="w")
                entry = ttk.Entry(frame, textvariable=var, width=14)
                entry.grid(row=i, column=1, padx=12, pady=6, sticky="ew")
                if i == 1:
                    first = entry
            self.preview = ttk.Label(frame, width=44, anchor="w")
            self.preview.grid(row=3, columnspan=2, padx=12, pady=10)
            for var in (self.days, self.deduction):
                var.trace_add("write", self.refresh)
            self.refresh()
            return first

        def refresh(self, *_):
            try:
                days, deduction = (int(v.get().strip()) if v.get().strip().isdecimal() else None
                                   for v in (self.days, self.deduction))
            except ValueError:
                days = deduction = None
            error = rule_error(days, deduction)
            self.params = None if error else (days, deduction)
            self.preview.configure(text=error or f"应印截止日 = 生产日期 + {days} − {deduction} = 生产日期 + {days - deduction} 天",
                                   foreground="#a13c20" if error else "#08734e")
            if hasattr(self, "submit"):
                self.submit.configure(state="disabled" if error else "normal")

        def buttonbox(self):
            buttons = ttk.Frame(self)
            buttons.pack(fill="x", padx=12, pady=(0, 12))
            self.submit = ttk.Button(buttons, text="开始核验", command=self.ok)
            self.submit.pack(side="right")
            ttk.Button(buttons, text="仅识别日期", command=self.skip).pack(side="right", padx=8)
            ttk.Button(buttons, text="取消", command=self.cancel).pack(side="left")
            self.bind("<Return>", self.ok)
            self.bind("<Escape>", self.cancel)
            self.refresh()

        def skip(self):
            self.result = (None, default_deduction)
            self.cancel()

        def validate(self):
            return self.params is not None

        def apply(self):
            self.result = self.params

    return RuleDialog(root, "核验设置").result


def select_photos(args):
    import tkinter as tk
    from tkinter import filedialog
    root = tk.Tk()
    root.withdraw()
    try:
        root_dir = Path(__file__).resolve().parent
        samples = root_dir.parent / "test_images"
        selected = args.paths or filedialog.askopenfilenames(
            title="选择瓶盖照片（可多选）", parent=root,
            initialdir=str(samples if samples.is_dir() else root_dir / "test_images"),
            filetypes=[("照片", "*.png *.jpg *.jpeg *.bmp *.webp")])
        if selected and args.days is None:
            settings = ask_rule(root, args.deduction)
            if settings is None:
                return []
            args.days, args.deduction = settings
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


def inspect(engine, path, days, order_pd, deduction=DEFAULT_DEDUCTION):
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
                     days=days, deduction=deduction, order_pd=order_pd, reading=state)
    return dict(file=path.name, days=days, deductionDays=deduction if days is not None else None,
                reading=reading, verification=verdict,
                elapsedMs=round((perf_counter() - started) * 1000)), crops


def main():
    parser = argparse.ArgumentParser(description="电脑端瓶盖喷码识别，省略路径时打开选图窗口")
    parser.add_argument("paths", nargs="*", type=Path, help="单张图片、多张图片或目录")
    parser.add_argument("--days", type=int, help="保质期天数，不填则仅识别与检查日期合法性")
    parser.add_argument("--deduction", type=int, default=DEFAULT_DEDUCTION,
                        help="从保质期中扣减的天数，默认 %(default)s，可设为 0")
    parser.add_argument("--ask-rule", action="store_true", help="指定图片但未提供天数时也打开核验设置")
    parser.add_argument("--order-pd", help="可选工单生产日期 YYYY-MM-DD")
    parser.add_argument("--out", type=Path, default=Path(__file__).resolve().parent / "results")
    parser.add_argument("--open-report", action="store_true", help="在本机浏览器打开离线报告")
    args = parser.parse_args()
    if args.deduction < 0:
        parser.error("--deduction 不能为负数")
    if args.days is not None:
        error = rule_error(args.days, args.deduction)
        if error:
            parser.error(error)
    interactive = not args.paths
    paths = select_photos(args) if interactive or (args.ask_rule and args.days is None) else args.paths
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
            row, crops = inspect(engine, path, args.days, args.order_pd, args.deduction)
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
