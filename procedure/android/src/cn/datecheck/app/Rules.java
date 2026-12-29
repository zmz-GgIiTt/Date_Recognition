package cn.datecheck.app;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Calendar checks only. The product and work order never change the OCR reading. */
public final class Rules {
    private Rules() {}

    public static final class Result {
        public final String status;
        public final String message;
        public final String expected;

        private Result(String status, String message, LocalDate expected) {
            this.status = status;
            this.message = message;
            this.expected = expected == null ? null : expected.toString();
        }
    }

    static LocalDate parse(String digits) {
        if (digits == null) return null;
        if (!digits.matches("[0-9]{8}") || digits.startsWith("0000")) return null;
        try {
            return LocalDate.parse(digits, DateTimeFormatter.BASIC_ISO_DATE);
        } catch (DateTimeException invalid) {
            return null;
        }
    }

    private static void compare(List<String> errors, String field, LocalDate actual, LocalDate expected) {
        long diff = actual.toEpochDay() - expected.toEpochDay();
        if (diff != 0) {
            errors.add(field + (diff > 0 ? "晚 " : "早 ") + Math.abs(diff) + " 天");
        }
    }

    /** PD and BB are raw eight-digit fields. orderPd is optional and uses YYYY-MM-DD. */
    public static Result check(String pd, String bb, String issue, Integer days, String orderPd) {
        return check(pd,bb,issue,days,orderPd,2);
    }

    public static Result check(String pd, String bb, String issue, Integer days, String orderPd, int cut) {
        if (issue != null && !issue.isEmpty()) {
            return new Result("REVIEW", issue, null);
        }
        boolean missingPd = pd == null || !pd.matches("[0-9]{8}");
        boolean missingBb = bb == null || !bb.matches("[0-9]{8}");
        if (missingPd || missingBb) {
            String field = missingPd && missingBb ? "生产日期和截止日" : missingPd ? "生产日期" : "截止日";
            return new Result("REVIEW", field + "未读清，请重拍", null);
        }

        LocalDate production = parse(pd);
        LocalDate printed = parse(bb);
        if (production == null || printed == null) {
            String field = production == null && printed == null ? "生产日期和截止日均"
                    : production == null ? "生产日期" : "截止日";
            return new Result("FAIL", field + "不存在", null);
        }
        if (printed.isBefore(production)) {
            return new Result("FAIL", "截止日早于生产日期", null);
        }

        List<String> errors = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        if (orderPd != null) {
            LocalDate order = orderPd.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")
                    ? parse(orderPd.replace("-", "")) : null;
            if (order == null) {
                missing.add("请检查工单生产日期");
            } else {
                compare(errors, "生产日", production, order);
            }
        }

        LocalDate expected = null;
        if (days == null) {
            missing.add("请选择产品、保质期或分组");
        } else if (days == 0) {
            missing.add("年或月标示，未按天核算");
        } else if (days < 1 || days > 9999 || cut < 0 || cut > Math.min(days,9) ||
                   days - (long)cut > LocalDate.of(9999, 12, 31).toEpochDay() - production.toEpochDay()) {
            missing.add("请检查保质期天数");
        } else {
            expected = production.plusDays(days - (long)cut);
            compare(errors, "截止日", printed, expected);
        }

        // A confirmed discrepancy still matters when the other check is unavailable.
        if (!errors.isEmpty()) return new Result("FAIL", String.join("，", errors), expected);
        if (!missing.isEmpty()) return new Result("REVIEW", String.join("，", missing), expected);
        return new Result("PASS", orderPd == null ? "截止日符合规则" : "生产日与工单一致，截止日符合规则", expected);
    }
}
