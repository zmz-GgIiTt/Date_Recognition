"""Human-readable summary and a self-contained local evidence report."""

import base64
from html import escape

import cv2
from .rules import DEFAULT_DEDUCTION


STATUS = {"PASS": "打码通过", "FAIL": "异常", "REVIEW": "待复核"}
REASONS = {
    "OK": "截止日符合规则", "NO_PRODUCT": "未提供保质期，仅识别日期",
    "INVALID_RULE": "保质期或扣减天数无效", "INVALID_ORDER_PD": "工单日期无效",
    "INVALID_PD": "生产日期不存在", "INVALID_BB": "截止日期不存在",
    "REVERSED": "截止日早于生产日", "MISSING_FIELD": "未读全两行，请重拍",
    "LOW_CONFIDENCE": "文字不清，请重拍", "AMBIGUOUS": "无法确定唯一一组日期，请只拍一个瓶盖",
    "CONFLICT": "读数冲突，请重拍",
}


def reason_text(verdict):
    messages = []
    for code in verdict["reasons"]:
        if code in ("BB_DIFF", "PD_DIFF"):
            key, label = ("bbDeviationDays", "截止日") if code == "BB_DIFF" else ("pdDeviationDays", "生产日")
            n = verdict[key]
            messages.append(f"{label}{'晚' if n > 0 else '早'} {abs(n)} 天")
        else:
            messages.append(REASONS.get(code, code))
    return "，".join(messages)


def value(row, name):
    field = row["reading"][name.lower()]
    if not field:
        return "未读清"
    stamp = field["date"] or field["digits"]
    return f"{stamp} {field['time']}" if field.get("time") else stamp


def rule_text(row):
    days = row["days"]
    if days is None:
        return "未设置保质期"
    deduction = row.get("deductionDays", DEFAULT_DEDUCTION)
    return f"保质期 {days} 天 − 扣减 {deduction} 天 = 生产日期后 {days - deduction} 天"


def describe(row):
    if "error" in row:
        return f"处理失败 {row['error']}"
    verdict = row["verification"]
    return (f"PD {value(row, 'PD')}  BB {value(row, 'BB')}  "
            f"{rule_text(row)}  应印 {verdict['expectedBb'] or '—'}  {STATUS[verdict['status']]} · "
            f"{reason_text(verdict)}  {row['elapsedMs']} ms")


def render_row(row, crops):
    name = escape(row["file"])
    if "error" in row:
        return f"<article><h2>{name}</h2>处理失败 · {escape(row['error'])}</article>"
    v = row["verification"]
    side = (row["reading"]["pd"] or {}).get("time")
    lines = []
    for code, label in (("PD", "生产日期"), ("BB", "实际截止日")):
        evidence = "未定位"
        if code in crops:
            png = cv2.imencode(".png", crops[code])[1]
            encoded = base64.b64encode(png).decode("ascii")
            evidence = f'<img alt="{code} 原图局部" src="data:image/png;base64,{encoded}">'
        detail = ("上行含时间" if code == "PD" else "下行") if side else code
        lines.append(f'<div class="line"><div><small>{label} · {detail}</small>'
                     f'<strong>{value(row, code)}</strong></div>{evidence}</div>')
    rule = rule_text(row)
    order = escape(v["orderPd"]) if v["orderPd"] else "未提供，生产日未核对"
    if v["orderPd"] and v["pdDeviationDays"] is None:
        order += "（未核对）"
    return f"""<article><small>{name}　·　{row['elapsedMs']} ms</small>
<h2 class="{v['status']}">{STATUS[v['status']]}　{reason_text(v)}</h2>
{''.join(lines)}
<footer>核验规则　{rule}<br>应印截止日　<b>{v['expectedBb'] or '—'}</b><br>工单生产日　{order}</footer></article>"""


def save_report(path, rows, init_ms):
    body = "".join(render_row(*item) for item in rows)
    path.write_text("""<!doctype html><html lang="zh-CN"><meta charset="utf-8">
<title>瓶盖日期识别结果</title><style>
body{background:#f0f4f6;color:#172e40;max-width:680px;margin:40px auto;padding:0 24px;
font:16px/1.65 "Microsoft YaHei",sans-serif;font-variant-numeric:tabular-nums}
h1{margin:0;font-size:26px}h2{font-size:20px;margin:12px 0 18px}
article{background:white;border:1px solid #d9e1e6;border-radius:14px;padding:24px;margin:20px 0;break-inside:avoid}
small{color:#4b6273;font-size:14px;overflow-wrap:anywhere}strong{display:block;font-size:23px}
.line{display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;
border-top:1px solid #e1e7eb;padding:16px 0;gap:12px}img{width:320px;max-width:100%}
.PASS{color:#08734e}.FAIL{color:#b73224}.REVIEW{color:#946100}
footer{padding:14px 18px;background:#f3f6f8;border-radius:8px;line-height:2}
</style><body><h1>瓶盖日期识别结果</h1>""" +
                    f"<small>共 {len(rows)} 张　·　模型加载 {init_ms} ms，单张耗时另计</small>"
                    + body + "</body></html>", encoding="utf8")
