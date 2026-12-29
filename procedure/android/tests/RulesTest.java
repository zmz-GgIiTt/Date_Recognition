package cn.datecheck.app;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Objects;

/** Pure Java regression tests. Pass the path to 03-判定用例.csv as the first argument. */
public final class RulesTest {
    private static void require(boolean condition, String context) {
        if (!condition) throw new AssertionError(context);
    }

    private static String optional(String value) {
        return value.isEmpty() ? null : value;
    }

    private static void checkDelta(String field, String raw, String message, String context) {
        if (raw.isEmpty() || raw.equals("0")) return;
        int diff = Integer.parseInt(raw);
        String phrase = field + (diff < 0 ? "早 " : "晚 ") + Math.abs(diff) + " 天";
        require(message.contains(phrase), context + " expected " + phrase);
    }

    private static void checkFixture(String line) {
        // This project's fixture uses 13 comma-separated fields without quoted strings.
        String[] c = line.split(",", -1);
        require(c.length == 13, "Unexpected case format: " + line);
        String issue = c[5].equals("STABLE") ? null : c[5];
        Integer days = c[3].isEmpty() ? null : Integer.valueOf(c[3]);
        Rules.Result r = Rules.check(optional(c[6]), optional(c[7]), issue, days, optional(c[4]));
        String context = c[0] + " " + c[1] + " got " + r.status + " / " + r.message + " / " + r.expected;
        require(c[11].equals(r.status), context);
        require(Objects.equals(optional(c[8]), r.expected), context);
        checkDelta("截止日", c[9], r.message, context);
        checkDelta("生产日", c[10], r.message, context);
        if (issue != null) require(issue.equals(r.message), context);
    }

    public static void main(String[] args) throws Exception {
        Path path = Paths.get(args.length > 0 ? args[0] : "procedure/docs/mvp/03-判定用例.csv");
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        require(lines.size() >= 29, "Expected at least 28 cases");
        for (int i = 1; i < lines.size(); i++) checkFixture(lines.get(i));
        for (String pd : new String[]{null, "", "2026122", "202612210", "2O261221", "２０２６１２２１"}) {
            require("REVIEW".equals(Rules.check(pd, "20270123", null, 35, null).status), "bad PD: " + pd);
        }
        for (String order : new String[]{"", "20270229", "2027-02-29", "2026-1-2", "0000-01-01"}) {
            require("REVIEW".equals(Rules.check("20261221", "20270123", null, 35, order).status), "bad order: " + order);
        }
        Rules.Result uncertain = Rules.check("20261221", "20270123", "读数冲突", 35, null);
        require("REVIEW".equals(uncertain.status) && "读数冲突".equals(uncertain.message), "ambiguous reading");
        require("REVIEW".equals(Rules.check("99991231", "99991231", null, 3, null).status), "overflow date");
        require("REVIEW".equals(Rules.check("20261221", "20270123", null, Integer.MAX_VALUE, null).status), "huge duration");
        require("PASS".equals(Rules.check("99991231", "99991231", null, 2, null).status), "last day");
        System.out.println("OK: " + (lines.size() - 1) + " CSV cases and 15 edge cases");
    }
}
