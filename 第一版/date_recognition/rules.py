"""Calendar checks on observed PD/BB digits, independent of OCR and storage."""

import re
from datetime import date, timedelta


def _has_eight_digits(value: str | None) -> bool:
    return isinstance(value, str) and re.fullmatch(r"[0-9]{8}", value) is not None


def parse_code_date(digits: str | None) -> date | None:
    """Parse exactly YYYYMMDD. Do not guess or repair ambiguous characters."""
    if not _has_eight_digits(digits):
        return None
    try:
        return date(int(digits[:4]), int(digits[4:6]), int(digits[6:]))
    except ValueError:
        return None


def verify(
    pd8: str | None,
    bb8: str | None,
    *,
    days: int | None = None,
    order_pd: str | None = None,
    reading: str = "STABLE",
) -> dict:
    """Check BB against the observed PD and optionally check PD against a work order.

    The work order uses YYYY-MM-DD. Positive deviations mean the printed date
    is late. Missing evidence is reviewed, never filled from the expected date.
    """
    expected_bb = None
    pd_delta = bb_delta = None

    def result(status: str, *reasons: str) -> dict:
        return {
            "status": status,
            "reasons": list(reasons),
            "orderPd": order_pd,
            "expectedBb": expected_bb.isoformat() if expected_bb else None,
            "bbDeviationDays": bb_delta,
            "pdDeviationDays": pd_delta,
        }

    if reading != "STABLE":
        return result("REVIEW", reading or "AMBIGUOUS")
    if not pd8 or not bb8:
        return result("REVIEW", "MISSING_FIELD")
    if not (_has_eight_digits(pd8) and _has_eight_digits(bb8)):
        return result("REVIEW", "AMBIGUOUS")

    pd, bb = parse_code_date(pd8), parse_code_date(bb8)
    if pd is None or bb is None:
        reasons = [code for code, value in (("INVALID_PD", pd), ("INVALID_BB", bb))
                   if value is None]
        return result("FAIL", *reasons)
    if bb < pd:
        return result("FAIL", "REVERSED")

    pending = []
    if order_pd is not None:
        if isinstance(order_pd, str) and re.fullmatch(r"[0-9]{4}-[0-9]{2}-[0-9]{2}", order_pd):
            order = parse_code_date(order_pd.replace("-", ""))
        else:
            order = None
        if order is None:
            pending.append("INVALID_ORDER_PD")
        else:
            pd_delta = (pd - order).days

    if days is None:
        pending.append("NO_PRODUCT")
    elif not isinstance(days, int) or days < 2 or days - 2 > (date.max - pd).days:
        pending.append("INVALID_RULE")
    else:
        expected_bb = pd + timedelta(days=days - 2)
        bb_delta = (bb - expected_bb).days

    # Independent mismatches take precedence over missing comparison data.
    errors = []
    if pd_delta:
        errors.append("PD_DIFF")
    if bb_delta:
        errors.append("BB_DIFF")
    if errors:
        return result("FAIL", *errors)
    if pending:
        return result("REVIEW", *pending)
    return result("PASS", "OK")
