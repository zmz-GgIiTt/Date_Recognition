"""Read one photo. Product and work-order information never enter this module."""

from dataclasses import dataclass
import re

import cv2
import numpy as np

from .ocr import ink_regions
from .rules import parse_code_date


def parse_line(raw):
    text = re.sub(r"\s+", "", raw).upper().replace("：", ":")
    match = re.fullmatch(r"(PD|BB):([0-9]{8})", text)
    return match.groups() if match else None


def parse_side(raw):
    """A bare date has no field identity until paired with a dated time above."""
    text = re.sub(r"\s+", "", raw).replace("：", ":")
    match = re.fullmatch(r"([0-9]{8})((?:[01][0-9]|2[0-3]):[0-5][0-9])", text)
    if match:
        return "PD", match[1], match[2]
    if re.fullmatch(r"[0-9]{8}", text):
        return "BB", text, None
    return None


def contrast(line):
    gray = cv2.cvtColor(line, cv2.COLOR_BGR2GRAY)
    low, high = np.percentile(gray, (2, 95))
    out = (gray.astype(np.float32) - low) * (255 / max(1, high - low))
    return cv2.cvtColor(np.clip(out, 0, 255).astype("uint8"), cv2.COLOR_GRAY2BGR)


@dataclass
class Field:
    name: str
    digits: str
    raw: str
    confidence: float
    corners: np.ndarray  # original image, ordered in reading direction
    time: str | None = None

    def as_dict(self):
        day = parse_code_date(self.digits)
        return dict(raw=self.raw, digits=self.digits, date=day.isoformat() if day else None, time=self.time,
                    score=round(self.confidence, 4), corners=self.corners.round().astype(int).tolist())


def compatible(a, b):
    """Require similarly oriented, nearby lines before combining PD and BB."""
    start, end, _, bottom = a.corners
    axis = end - start
    width = np.linalg.norm(axis)
    height = np.linalg.norm(bottom - start)
    other = b.corners[1] - b.corners[0]
    other_width = np.linalg.norm(other)
    if not (0.55 * width <= other_width <= 1.8 * width):
        return False
    unit = axis / width
    shift = b.corners.mean(axis=0) - a.corners.mean(axis=0)
    spacing = abs(shift @ np.array([-unit[1], unit[0]]))
    return (unit @ other > 0.9 * other_width and abs(shift @ unit) < width * 0.55
            and 0.35 * height <= spacing <= 3.0 * height)


def select_fields(candidates):
    fields = {}
    for item in candidates:
        if item.name in fields:
            return {}, "AMBIGUOUS"
        fields[item.name] = item
    if len(fields) < 2:
        return fields, "MISSING_FIELD"
    if not compatible(fields["PD"], fields["BB"]):
        return {}, "AMBIGUOUS"
    return fields, "STABLE"


def select_side(candidates):
    # The vertical order is in text coordinates, even for rotated photos.
    dated = [f for f in candidates if f.time]
    lower = [f for f in candidates if not f.time]
    if not dated:
        return {}, "MISSING_FIELD"
    if len(dated) != 1 or len(lower) > 1:
        return {}, "AMBIGUOUS"
    pd = dated[0]
    if not lower:
        return {"PD": pd}, "MISSING_FIELD"
    bb = lower[0]
    left, right, _, bottom = pd.corners
    width = np.linalg.norm(right - left)
    height = np.linalg.norm(bottom - left)
    u = (right - left) / width
    gap = (bb.corners.mean(axis=0) - pd.corners.mean(axis=0)) @ np.array([-u[1], u[0]])
    offset = abs((bb.corners[0] - left) @ u)
    ratio = np.linalg.norm(bb.corners[1] - bb.corners[0]) / width
    if (not compatible(pd, bb) or not .40 * height <= gap <= 1.9 * height
            or offset > .24 * width or ratio > .95):
        return {}, "AMBIGUOUS"
    return {"PD": pd, "BB": bb}, "STABLE"


def read_pass(engine, image, clockwise, size):
    view = cv2.rotate(image, cv2.ROTATE_90_CLOCKWISE) if clockwise else image
    regions = []
    detected = engine.detect(view, size) if size else ink_regions(view)
    for region in detected:
        a, b, _, d = region.corners
        aspect = np.linalg.norm(b - a) / np.linalg.norm(d - a)
        if 3 <= aspect <= 16:
            regions.append(region)
    if len(regions) > 12:
        return {}, "AMBIGUOUS" if size else "MISSING_FIELD"

    candidates = []
    side = []
    weak = False
    for region in regions:
        crop = region.crop(view)
        enhanced = contrast(crop)
        # Both directions on one crop are alternatives, not independent votes.
        variants = [crop, enhanced, crop[::-1, ::-1], enhanced[::-1, ::-1]]
        matches = {}
        for i, (text, score, scores) in enumerate(engine.read_lines(variants)):
            parsed = parse_line(text)
            side_line = parse_side(text) if not parsed else None
            if not parsed and not side_line:
                continue
            # Spacing between the date and clock varies. Never relax the
            # threshold for a digit or a colon to accommodate a weak space.
            if side_line:
                if len(scores) != len(text):
                    continue
                scores = [s for ch, s in zip(text, scores) if not ch.isspace()]
                score = float(np.mean(scores))
            if score < 0.90 or min(scores) < 0.60:
                weak = True
                continue
            corners = region.corners.copy()
            if clockwise:
                corners = np.column_stack((corners[:, 1], image.shape[0] - 1 - corners[:, 0]))
            if i >= 2:
                corners = np.roll(corners, 2, axis=0)
            key = parsed or side_line
            if key not in matches or score > matches[key].confidence:
                matches[key] = Field(key[0], key[1], text, score, corners,
                                     time=side_line[2] if side_line else None)
        if len(matches) > 1:
            return {}, "CONFLICT"
        for key, field in matches.items():
            (side if len(key) == 3 else candidates).append(field)
    if candidates and any(f.time for f in side):
        return {}, "AMBIGUOUS"
    fields, reason = select_fields(candidates) if candidates else select_side(side)
    if reason == "MISSING_FIELD" and weak:
        reason = "LOW_CONFIDENCE"
    return fields, reason


def recognize(engine, image):
    """Try orthogonal text layouts, then a larger detection resolution if needed."""
    best, reason = {}, "MISSING_FIELD"
    for size in (736, None, 1120):
        for clockwise in (False, True):
            found, state = read_pass(engine, image, clockwise, size)
            if state in ("CONFLICT", "AMBIGUOUS"):
                return {}, state
            if any(best[key].digits != found[key].digits for key in best.keys() & found.keys()):
                return {}, "CONFLICT"
            if state == "STABLE":
                return found, state
            # Never assemble a complete pair from different detections.
            if len(found) > len(best) or (not best and state == "LOW_CONFIDENCE"):
                best, reason = found, state
    return best, reason
