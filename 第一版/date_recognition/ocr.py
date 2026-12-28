"""PP-OCRv5 mobile text detection and CTC recognition, CPU only."""

from contextlib import chdir
from dataclasses import dataclass
import os
from pathlib import Path
import warnings

import cv2
import numpy as np
from PIL import Image, ImageOps
import yaml


MODELS = Path(__file__).resolve().parents[1] / "models"
DET = "PP-OCRv5_mobile_det_infer"
REC = "en_PP-OCRv5_mobile_rec_infer"


def read_photo(path):
    with Image.open(path) as photo:
        rgb = ImageOps.exif_transpose(photo).convert("RGB")
        return cv2.cvtColor(np.asarray(rgb), cv2.COLOR_RGB2BGR)


class Predictor:
    def __init__(self, folder):
        os.environ.setdefault("GLOG_minloglevel", "2")
        with warnings.catch_warnings():
            warnings.filterwarnings("ignore", message="No ccache found.*")
            from paddle import inference
        config = inference.Config(str(folder / "inference.json"),
                                  str(folder / "inference.pdiparams"))
        config.disable_gpu()
        config.disable_glog_info()
        config.set_cpu_math_library_num_threads(4)
        config.enable_mkldnn()
        config.set_mkldnn_cache_capacity(8)
        self.model = inference.create_predictor(config)
        self.input = self.model.get_input_handle(self.model.get_input_names()[0])
        self.output = self.model.get_output_handle(self.model.get_output_names()[0])

    def __call__(self, batch):
        data = np.ascontiguousarray(batch, dtype=np.float32)
        self.input.reshape(data.shape)
        self.input.copy_from_cpu(data)
        self.model.run()
        return self.output.copy_to_cpu()


@dataclass
class Region:
    corners: np.ndarray
    score: float

    def crop(self, image):
        a, b, _, d = self.corners
        width = max(1, round(np.linalg.norm(b - a)))
        height = max(1, round(np.linalg.norm(d - a)))
        dest = np.float32([[0, 0], [width - 1, 0], [width - 1, height - 1], [0, height - 1]])
        matrix = cv2.getPerspectiveTransform(self.corners, dest)
        return cv2.warpPerspective(image, matrix, (width, height),
                                   borderMode=cv2.BORDER_REPLICATE)


def boxes(prob, image_shape):
    """Expand each shrunken DB text component and map it to original pixels."""
    scale = np.float32([image_shape[1] / prob.shape[1], image_shape[0] / prob.shape[0]])
    # A detected cap rim can contain both text contours.
    contours, _ = cv2.findContours((prob > 0.30).astype('uint8'),
                                   cv2.RETR_LIST, cv2.CHAIN_APPROX_SIMPLE)
    regions = []
    for contour in contours:
        center, (w, h), angle = cv2.minAreaRect(contour)
        if min(w, h) < 3 or max(w, h) < 15:
            continue
        x, y, bw, bh = cv2.boundingRect(contour)
        mask = np.zeros((bh, bw), np.uint8)
        cv2.fillPoly(mask, [contour - np.int32([x, y])], 1)
        score = cv2.mean(prob[y:y + bh, x:x + bw], mask)[0]
        if score < 0.5:
            continue
        if h > w:
            w, h = h, w
            angle += 90
        angle = (angle + 90) % 180 - 90
        axis = np.float32([np.cos(np.deg2rad(angle)), np.sin(np.deg2rad(angle))])
        padding = 1.5 * w * h / (2 * (w + h))
        u = axis * (w / 2 + padding)
        v = np.float32([-axis[1], axis[0]]) * (h / 2 + padding)
        points = np.float32(center) + np.stack([-u-v, u-v, u+v, -u+v])
        regions.append(Region(points * scale, score))
    return sorted(regions, key=lambda r: r.score, reverse=True)


def ink_regions(view):
    """Group dark strokes into lines when the detector merges them with a cap rim."""
    gray = cv2.cvtColor(view, cv2.COLOR_BGR2GRAY)
    scale = min(1., 1200 / max(gray.shape))
    if scale < 1:
        gray = cv2.resize(gray, None, fx=scale, fy=scale, interpolation=cv2.INTER_AREA)
    ink = cv2.morphologyEx(gray, cv2.MORPH_BLACKHAT, np.ones((15, 15), np.uint8))
    _, mask = cv2.threshold(ink, 0, 255, cv2.THRESH_BINARY + cv2.THRESH_OTSU)
    if not mask.any():
        return []
    lines = cv2.morphologyEx(mask, cv2.MORPH_CLOSE, np.ones((3, 17), np.uint8))
    parts, _ = cv2.findContours(lines, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    found = []
    for part in parts:
        x, y, w, h = cv2.boundingRect(part)
        if h < 9 or not 4 <= w / h <= 13:
            continue
        pad = h * .2
        left, right = x-pad, x+w+pad
        top, bottom = y-pad, y+h+pad
        pts = np.float32([[left, top],[right, top],[right, bottom],[left, bottom]]) / scale
        found.append(Region(pts, 0.))
    return found


class OCR:
    def __init__(self, models=MODELS):
        for name in (DET, REC):
            for file in ("inference.json", "inference.pdiparams", "inference.yml"):
                if not (models / name / file).is_file():
                    raise FileNotFoundError(f"Missing {name}/{file}. Run python fetch_models.py")
        # Windows Paddle Inference may reject absolute paths with non-ASCII
        # characters. Load relative paths during single-threaded startup only.
        with chdir(models):
            self.det = Predictor(Path(DET))
            self.rec = Predictor(Path(REC))
        config = yaml.safe_load((models / REC / "inference.yml").read_text(encoding="utf-8"))
        self.chars = [""] + config["PostProcess"]["character_dict"] + [" "]

    def detect(self, image, limit=960):
        scale = limit / max(image.shape[:2])
        shape = tuple(max(1, round(dim * scale / 32)) * 32 for dim in image.shape[1::-1])
        data = cv2.resize(image, shape).astype(np.float32) / 255
        data -= np.float32([0.485, 0.456, 0.406])
        data /= np.float32([0.229, 0.224, 0.225])
        prob = self.det(data.transpose(2, 0, 1)[None])[0, 0]
        return boxes(prob, image.shape)

    def read_lines(self, crops):
        if not crops:
            return []
        widths = [min(768, max(1, round(48 * im.shape[1] / im.shape[0]))) for im in crops]
        batch = np.zeros((len(crops), 3, 48, max(320, max(widths))), np.float32)
        for i, (im, width) in enumerate(zip(crops, widths)):
            pixels = cv2.resize(im, (width, 48)).astype(np.float32)
            batch[i, :, :, :width] = (pixels.transpose(2, 0, 1) / 127.5 - 1)
        return [self.decode(probs) for probs in self.rec(batch)]

    def decode(self, probs):
        indices = probs.argmax(axis=1)
        keep = (indices != 0) & np.r_[True, indices[1:] != indices[:-1]]
        text = "".join(self.chars[k] for k in indices[keep])
        scores = probs.max(axis=1)[keep]
        return text, float(scores.mean()) if len(scores) else 0., scores
