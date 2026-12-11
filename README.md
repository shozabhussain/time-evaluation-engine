# Configurable Time Evaluation Engine

A small Java backend that evaluates attendance data with **configurable rules** and produces **wages**. A wage here is a named duration for a day, week or month, not an amount of money.

Rules live in a YAML file. Each wage is a [CEL](https://cel.dev) expression, the Common Expression Language used by Kubernetes, Envoy and Firebase. New wages, thresholds and combinations need **no code changes**.

```yaml
- name: WEEKLY_OT
  period: WEEK
  expr: 'max(duration("0s"), WEEKLY_OT_RAW - sum(DAILY_OT))'
```

## Contents
- [Setup and running](#setup-and-running)
- [Input](#input)
- [Output](#output)
- [Writing rules](#writing-rules)
- [How evaluation works](#how-evaluation-works) (with a worked example)
- [Examples](#examples)

Design, assumptions and trade-offs: **[DESIGN.md](DESIGN.md)**.

## Setup and running

You need **JDK 21 or newer**. Nothing else has to be installed: the Maven wrapper downloads Maven, plus the CEL, Jackson and JUnit dependencies, from Maven Central on first use.

```bash
./mvnw test                       # run the test suite (99 tests)
./mvnw package                    # build target/time-evaluation-engine.jar (includes all dependencies)

java -jar target/time-evaluation-engine.jar \
     --rules examples/rules-all.yaml \
     --input examples/input-scenario5.yaml
```

| Option | Meaning |
|---|---|
| `--rules <file>` | wage rules, `.yaml`/`.yml` |
| `--input <file>` | daily information and attendance, `.yaml`/`.yml` |

Exit codes are `0` for success, `1` for invalid rules or input (every problem is listed), and `2` for wrong usage.

Use it as a library:

```java
TimeEvaluationEngine engine = TimeEvaluationEngine.load(Path.of("rules.yaml")); // checks the rules up front
List<WageResult> wages = engine.evaluate(Path.of("input.yaml"));
```

On Windows, use `mvnw.cmd`. In IntelliJ, open `pom.xml` as a Maven project.

## Input

There are two sections, as in the assignment: daily information, and attendance intervals that each carry a date.

```yaml
days:
  - { date: 2026-12-07, weekday: MON, holiday: false, expected: 8h, window: "08:00-17:00" }
  - { date: 2026-12-12, weekday: SAT, holiday: false, expected: 0 }        # no window
attendance:
  - { date: 2026-12-07, start: "07:00", end: "12:00" }
  - { date: 2026-12-07, start: "12:30", end: "16:30" }
```

- Durations are written `8h`, `30m`, `8h30m` or `0`. Times are `HH:MM`, and `24:00` is allowed as an end time.
- `weekday` is optional. If given, it is checked against the date.
- `holiday` defaults to `false`, `expected` to `0`, and `window` to none.
- The input is validated, and **all** problems are reported together:
  - malformed values and unknown fields
  - a weekday that doesn't match the date
  - duplicate dates
  - intervals with start ≥ end
  - overlapping intervals
  - attendance on a date that has no daily information

### Weekly template

Instead of listing every date, the daily information can be given **once per weekday**, plus a list of holidays and any exceptions:

```yaml
schedule:                     # a weekday left out (here SAT, SUN) expects no work and has no window
  MON: { expected: 8h, window: "08:00-17:00" }
  TUE: { expected: 8h, window: "08:00-17:00" }
  WED: { expected: 8h, window: "08:00-17:00" }
  THU: { expected: 8h, window: "08:00-17:00" }
  FRI: { expected: 6h, window: "08:00-14:00" }
holidays: [2026-12-25, 2026-12-26]
from: 2026-12-01              # optional, see below
to: 2026-12-31
days:                         # optional exceptions for single dates
  - { date: 2026-12-24, expected: 4h }           # half day; the template's window is kept
  - { date: 2026-12-31, window: none }           # no window that day
attendance:
  - { date: 2026-12-07, start: "07:00", end: "12:00" }
```

- **Which dates exist:** every date from `from` to `to`, **including days without attendance**. This keeps weeks complete, and rules such as undertime see the days not worked. Without `from`/`to`, the range runs from the first to the last date in `days` and `attendance`. Set `to` when the period ends with days off, or the last week will be reported as partial.
- **How each date's values are decided**, one field at a time:
  1. a `days` entry for that date, for the fields it gives;
  2. otherwise, if the date is in `holidays`: holiday, expected `0`, no window;
  3. otherwise, the template for its weekday.
- Holidays outside the range are ignored, so one yearly list can be reused.
- Everything is still validated: unknown or repeated weekdays, malformed template values, and dates outside `from`/`to` are reported.
- `from`/`to` are only allowed together with `schedule`. Without a template, the dates are exactly those listed under `days`, as before.

[`examples/input-scenario5-template.yaml`](examples/input-scenario5-template.yaml) is scenario 5 written this way. A test checks that it gives exactly the same results as the fully listed `input-scenario5.yaml`.

## Output

The engine produces one value per wage per period: each day for DAY wages, each Monday–Sunday week for WEEK wages, and each calendar month for MONTH wages. Wages marked `output: false` never appear.

They are printed as one table per period, one row per date, week or month, one column per wage. DAY, WEEK and MONTH wages can't share one grid (there is no "WEEKLY_OT on 2026-12-09"), so each period gets its own table. Scenario 5:

```
DAY         ATTENDANCE  DAILY_OT  OUTSIDE_WINDOW  HOLIDAY_WORK  SUNDAY_WORK
2026-12-07         10h        2h           1h30m            0h           0h
2026-12-08         10h        2h           1h30m            0h           0h
2026-12-09          8h        0h              0h            0h           0h
...
2026-12-19          4h        0h              4h            0h           0h
2026-12-20          0h        0h              0h            0h           0h

WEEK      WEEKLY_OT  DAILY_OT_TOTAL
2026-W50         0h              4h
2026-W51         4h              2h

MONTH              MONTHLY_ATTENDANCE  MONTHLY_DAILY_OT
2026-12 (partial)                 88h                6h
```

- Durations are written as hours and minutes: `9h`, `1h30m`, `45m`, and `-2h` for a negative value.
- Zero is written `0h`, like any other value. Every date in the input gets a row, even if all its wages are zero, so no date goes missing.
- Columns follow the order of the wages in the rule file, so the rule author decides how the table reads.
- The first column is the date, the ISO week (`2026-W51`) or the month (`2026-12`).
- `(partial)` means the input does not cover every day of that week or month, so its totals cover only the days present.

## Writing rules

```yaml
wages:
  - name: DAILY_OT                     # UPPER_SNAKE_CASE, unique
    period: DAY                        # DAY, WEEK or MONTH
    when: 'weekday in ["MON", "TUE", "WED", "THU", "FRI"]'     # optional; if false the wage is 0
    expr: 'max(duration("0s"), ATTENDANCE - duration("8h"))'   # must produce a duration
    output: true                       # optional; false = intermediate value, not reported
```

`when` and `expr` are CEL expressions. Everything else is plain YAML. Tips:
- In YAML, wrap CEL in single quotes so its `"..."` strings need no escaping.
- Use `>-` for expressions that span several lines.

### Precedence between overlapping wages

Some wages must not both be paid for the same time. For example, a Sunday that is also a holiday pays only the holiday wage. List such wages in an `exclusive` group, highest priority first:

```yaml
exclusive:
  - [HOLIDAY_WORK, SUNDAY_WORK]                  # holiday outranks Sunday
```

Groups can be any length, e.g. `[CHRISTMAS_WORK, HOLIDAY_WORK, SUNDAY_WORK]`.

For each day (or week, or month), the first wage in the group whose `when` holds is paid, and the rest become 0. This goes by the condition, not the amount: on a holiday Sunday `SUNDAY_WORK` is 0 even if `HOLIDAY_WORK` comes to 0. Rules that refer to a lower-priority wage see the value **after** precedence is applied. For example, a `SUNDAY_EXTRA: max(duration("0s"), SUNDAY_WORK - duration("1h"))` is 0 on a holiday Sunday.

The engine checks groups when it loads the file:
- every member exists
- all members have the same period
- a wage belongs to at most one group
- a group has at least two wages
- every member but the last has a `when` (without one, it would apply every day and outrank the rest)

Internally, each lower-priority wage depends on the higher-priority ones, so ordering and cycle detection need nothing new. A higher-priority wage that uses a lower-priority one is reported as a cycle, with a hint.

Without groups, the same result can be written by hand: `when: 'weekday == "SUN" && !holiday'`. But every lower wage has to negate every higher one, and forgetting one silently pays twice.

### What a rule can use

| | DAY rules | WEEK rules | MONTH rules |
|---|---|---|---|
| Built-in values | `attendance`, `expected`, `attendance_inside_window`, `attendance_outside_window` (durations); `weekday` (`"MON"`…`"SUN"`), `date` (`"2026-12-07"`), `holiday` (bool) | `week` (`"2026-W50"`), `start`, `end`, `days_count` (int), `partial` (bool) | `month` (`"2026-12"`), `start`, `end`, `days_count`, `partial` |
| Other DAY wages | as a duration | as a **list** of that week's daily values | as a **list** of that month's daily values |
| Other WEEK wages | no | as a duration | no (see [DESIGN.md](DESIGN.md#trade-offs)) |
| Other MONTH wages | no | no | as a duration |

| Function or operator | Meaning |
|---|---|
| `duration("8h")`, `duration("30m")` | duration literal (CEL syntax) |
| `+`, `-`, `<`, `>`, `==`, `&&`, `\|\|`, `!`, `in`, `? :` | standard CEL |
| `sum(LIST)` | total of a list of durations, e.g. `sum(DAILY_OT)` in a WEEK rule |
| `max(a, b)`, `min(a, b)` | larger or smaller of two durations, e.g. `max(duration("0s"), x)` to clamp at zero |
| `LIST.exists(d, d > duration("10h"))`, `.all`, `.filter`, `.size()` | standard CEL list macros |

### Checked when loading, before any data is read
The engine rejects the rules file, listing every problem, for:
- syntax errors
- type errors (an `expr` that isn't a duration, a `when` that isn't a bool)
- references to unknown wages
- references the period can't see, with a hint
- cycles (`A → B → A`)
- invalid names or periods
- duplicate names

Some mistakes are invisible to type checking and only show up when an expression runs, such as `duration("8x")`: the type checker only sees that `duration` receives a string. To catch them at load time, each rule is **dry-run** once against sample values (all durations zero, a Monday, not a holiday). This covers the branches those sample values reach; see [DESIGN.md](DESIGN.md#trade-offs).

See `examples/invalid/` for each case:

```
error in examples/invalid/type-error.yaml: invalid rule configuration:
  - WEEKLY_OT.expr: ERROR: <input>:1:12: found no matching overload for '_-_' applied to '(list(duration), duration)' ...
 | ATTENDANCE - duration("40h")
 | ...........^
    hint: in WEEK rules a DAY wage is the list of its daily values; aggregate it, e.g. sum(ATTENDANCE)
```

## How evaluation works

1. **Load.** Each rule is parsed and type-checked. Its dependencies are the wage names it refers to, read from CEL's checked syntax tree. Rules are sorted so that every rule comes after the rules it uses (Kahn's algorithm, with declaration order breaking ties). **The order of rules in the file doesn't matter.**
2. **DAY pass.** For each date, the DAY rules run in order, and each result is visible to the rules after it.
3. **WEEK pass.** For each Monday–Sunday week, each DAY wage becomes the list of that week's daily values, which `sum()` adds up. Then the WEEK rules run.
4. **MONTH pass.** The same, for each calendar month.
5. **Output.** Wages marked `output: false` are left out. A week or month that the input doesn't fully cover is marked **partial**.

**If a wage's `when` is false, its value is zero, not missing**, so references to it and `sum()` over it still work. Saturday's `DAILY_OT` is `0h`, and it contributes 0 to the week.

### Worked example: scenario 5, example B (week 2026-W51)

| | Mon | Tue | Wed | Thu | Fri | Sat | Sun |
|---|---|---|---|---|---|---|---|
| ATTENDANCE | 9h | 9h | 8h | 8h | 8h | 4h | 0 |
| DAILY_OT (`when` Mon–Fri) | 1h | 1h | 0 | 0 | 0 | 0 (`when` false) | 0 |

- `WEEKLY_OT_RAW = max(0, sum(ATTENDANCE) − 40h) = 46h − 40h = 6h` (hidden)
- `WEEKLY_OT = max(0, WEEKLY_OT_RAW − sum(DAILY_OT)) = 6h − 2h = 4h`

Example A gives `max(0, 2h − 4h) = 0h`, with daily OT staying at 4h.

```
$ java -jar target/time-evaluation-engine.jar --rules examples/rules-all.yaml --input examples/input-scenario5.yaml
...                                    (DAY table, as in the Output section)
WEEK      WEEKLY_OT  DAILY_OT_TOTAL
2026-W50         0h              4h      <- example A: 4h daily, 0h weekly
2026-W51         4h              2h      <- example B: 2h daily, 4h weekly
```

## Examples

[`examples/rules-all.yaml`](examples/rules-all.yaml) covers all five scenarios; [DESIGN.md](DESIGN.md#the-five-scenarios) maps each scenario to its rule. [`examples/rules-expected-ot.yaml`](examples/rules-expected-ot.yaml) is a second rule set: overtime and undertime against each day's `expected` duration, plus monthly totals and a balance.

| Example input | Shows |
|---|---|
| `input-basic.yaml` | gaps, time before and after the window, a part-time day, early and late shifts |
| `input-sunday-holiday.yaml` | an ordinary Sunday, weekday holidays, Sunday holidays (short and over 8h) |
| `input-scenario5.yaml` | examples A and B as two consecutive weeks |
| `input-scenario5-template.yaml` | the same, with a weekly template instead of listing every day |
| `invalid/` | rule files rejected at load time, one per kind of mistake |
