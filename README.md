# Configurable Time Evaluation Engine

A small Java backend that evaluates attendance data with **configurable rules** and produces **wages**. A wage here is a named duration for a day, week or month, not an amount of money.

Rules live in a YAML (or JSON) file. Each wage is a [CEL](https://cel.dev) expression, the Common Expression Language used by Kubernetes, Envoy and Firebase. New wages, thresholds and combinations need **no code changes**.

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
- [The five scenarios](#the-five-scenarios)
- [Design](#design)
- [Assumptions](#assumptions)
- [Trade-offs](#trade-offs)
- [Not done / possible extensions](#not-done--possible-extensions)

## Setup and running

You need **JDK 21 or newer**. Nothing else has to be installed: the Maven wrapper downloads Maven, plus the CEL, Jackson and JUnit dependencies, from Maven Central on first use.

```bash
./mvnw test                       # run the test suite (116 tests)
./mvnw package                    # build target/time-evaluation-engine.jar (includes all dependencies)

java -jar target/time-evaluation-engine.jar \
     --rules examples/rules-all.yaml \
     --input examples/input-scenario5.yaml
```

| Option | Meaning |
|---|---|
| `--rules <file>` | wage rules, `.yaml`/`.yml` or `.json` |
| `--input <file>` | daily information and attendance, `.yaml`/`.yml` or `.json` |
| *(none)* | one table per period, one column per wage (see [Output](#output)) |
| `--long` | one row per wage per period instead |
| `--csv` | the per-period tables as CSV, values in minutes |
| `--json` | JSON, one object per wage per period (always includes zero values) |
| `--columns A,B,...` | only these wages, in this order (table and `--csv`) |
| `--show-zeros` | write zeros as `0h` instead of `-` (table), or list zero rows (`--long`) |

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

The engine always produces the same results: one value per wage per period (each day for DAY wages, each Monday–Sunday week for WEEK wages, each calendar month for MONTH wages). The output options only lay them out differently. Wages marked `output: false` never appear.

**Table (default)**, for people to read: one table per period, one row per date, week or month, one column per wage. DAY, WEEK and MONTH wages can't share one grid (there is no "WEEKLY_OT on 2026-12-09"), so each period gets its own table. Scenario 5:

```
DAY         ATTENDANCE  DAILY_OT  OUTSIDE_WINDOW  HOLIDAY_WORK  SUNDAY_WORK
2026-12-07         10h        2h           1h30m             -            -
2026-12-08         10h        2h           1h30m             -            -
2026-12-09          8h         -               -             -            -
...
2026-12-19          4h         -              4h             -            -
2026-12-20           -         -               -             -            -

WEEK      WEEKLY_OT  DAILY_OT_TOTAL
2026-W50          -              4h
2026-W51         4h              2h

MONTH              MONTHLY_ATTENDANCE  MONTHLY_DAILY_OT
2026-12 (partial)                 88h                6h
```

- Durations are written as hours and minutes: `9h`, `1h30m`, `45m`, and `-2h` for a negative value.
- **`-` means zero**, which keeps the table readable; `--show-zeros` writes `0h` instead. Every date in the input gets a row, even if all its wages are zero, so no date goes missing.
- Columns follow the order of the wages in the rule file. `--columns ATTENDANCE,WEEKLY_OT` shows only those wages, in that order; a period with none of them is left out. An unknown or hidden name is an error that lists the available wages.
- The first column is the date, the ISO week (`2026-W51`) or the month (`2026-12`).
- `(partial)` means the input does not cover every day of that week or month, so its totals cover only the days present.

**Long table (`--long`)**: one row per wage per period. It stays narrow however many wages there are, and suits filtering and sorting:

```
PERIOD  KEY                WAGE                VALUE
DAY     2026-12-07         OUTSIDE_WINDOW      1h30m
WEEK    2026-W51           WEEKLY_OT              4h
MONTH   2026-12 (partial)  MONTHLY_ATTENDANCE    88h
```

Here zero values are left out, since most rows would be `0h`; `--show-zeros` lists them all. Rows are sorted by period type, then date.

**CSV (`--csv`)**, for spreadsheets: the same per-period tables, one section each, separated by a blank line. Values are **whole minutes** so a spreadsheet can calculate with them, and zeros are written as `0`. WEEK and MONTH sections also carry the start and end dates and the partial flag:

```
date,ATTENDANCE,DAILY_OT,OUTSIDE_WINDOW,HOLIDAY_WORK,SUNDAY_WORK
2026-12-07,600,120,90,0,0
...

week,start,end,partial,WEEKLY_OT,DAILY_OT_TOTAL
2026-W50,2026-12-07,2026-12-13,false,0,240
2026-W51,2026-12-14,2026-12-20,false,240,120

month,start,end,partial,MONTHLY_ATTENDANCE,MONTHLY_DAILY_OT
2026-12,2026-12-01,2026-12-31,true,5280,360
```

**JSON (`--json`)**, for other programs:

```json
{
  "wages" : [ {
    "period" : "DAY",
    "key" : "2026-12-07",
    "start" : "2026-12-07",
    "end" : "2026-12-07",
    "partial" : false,
    "wage" : "OUTSIDE_WINDOW",
    "minutes" : 90,
    "display" : "1h30m"
  }, {
    "period" : "MONTH",
    "key" : "2026-12",
    "start" : "2026-12-01",
    "end" : "2026-12-31",
    "partial" : true,
    "wage" : "MONTHLY_ATTENDANCE",
    "minutes" : 5280,
    "display" : "88h"
  } ]
}
```

| Field | Meaning |
|---|---|
| `period` | `DAY`, `WEEK` or `MONTH` |
| `key` | the date, ISO week or month, as in the table |
| `start`, `end` | the first and last date of the period (inclusive) |
| `partial` | `true` if the input does not cover every day of the period |
| `wage` | the wage name |
| `minutes` | the exact value as a whole number of minutes; use this in calculations |
| `display` | the same value as written in the table |

JSON **always includes zero values**, so a missing row never has to be read as "zero". `--show-zeros` has no effect with `--json`, and `--columns` is not allowed with it (programs can pick the wages they need). Only one of `--long`, `--csv` and `--json` can be given.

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
- In JSON, use CEL's single-quoted strings: `"expr": "duration('8h')"`.
- Use `>-` for expressions that span several lines.

### Precedence between overlapping wages

Some wages must not both be paid for the same time. For example, a Sunday that is also a holiday pays only the holiday wage. List such wages in an `exclusive` group, highest priority first:

```yaml
exclusive:
  - [HOLIDAY_WORK, SUNDAY_WORK]                  # holiday outranks Sunday
```

Groups can be any length, e.g. `[CHRISTMAS_WORK, HOLIDAY_WORK, SUNDAY_WORK]`.

For each day (or week, or month), the first wage in the group with a non-zero value keeps it, and the rest become 0. Rules that refer to a lower-priority wage see the value **after** precedence is applied. For example, a `SUNDAY_PREMIUM: SUNDAY_WORK * 0.5` is 0 on a holiday Sunday.

The engine checks groups when it loads the file:
- every member exists
- all members have the same period
- a wage belongs to at most one group
- a group has at least two wages

Internally, each lower-priority wage depends on the higher-priority ones, so ordering and cycle detection need nothing new. A higher-priority wage that uses a lower-priority one is reported as a cycle, with a hint.

Without groups, the same result can be written by hand: `when: 'weekday == "SUN" && !holiday'`. But every lower wage has to negate every higher one, and forgetting one silently pays twice.

### What a rule can use

| | DAY rules | WEEK rules | MONTH rules |
|---|---|---|---|
| Built-in values | `attendance`, `expected`, `attendance_inside_window`, `attendance_outside_window` (durations); `weekday` (`"MON"`…`"SUN"`), `date` (`"2026-12-07"`), `holiday` (bool) | `week` (`"2026-W50"`), `start`, `end`, `days_count` (int), `partial` (bool) | `month` (`"2026-12"`), `start`, `end`, `days_count`, `partial` |
| Other DAY wages | as a duration | as a **list** of that week's daily values | as a **list** of that month's daily values |
| Other WEEK wages | no | as a duration | no (see [trade-offs](#trade-offs)) |
| Other MONTH wages | no | no | as a duration |

| Function or operator | Meaning |
|---|---|
| `duration("8h")`, `duration("30m")` | duration literal (CEL syntax) |
| `+`, `-`, `<`, `>`, `==`, `&&`, `\|\|`, `!`, `in`, `? :` | standard CEL |
| `sum(LIST)` | total of a list of durations, e.g. `sum(DAILY_OT)` in a WEEK rule |
| `max(a, b)`, `min(a, b)` | larger or smaller of two durations, e.g. `max(duration("0s"), x)` to clamp at zero |
| `d * 1.5`, `d * 2` | scale a duration, rounded to whole minutes |
| `attendance_between("22:00", "06:00")` | DAY only: attendance within a time range of that day; a range whose start is after its end wraps midnight (22:00–24:00 plus 00:00–06:00) |
| `LIST.exists(d, d > duration("10h"))`, `.all`, `.filter`, `.size()` | standard CEL list macros |

### Checked when loading, before any data is read
The engine rejects the rules file, listing every problem, for:
- syntax errors
- type errors (an `expr` that isn't a duration, a `when` that isn't a bool)
- references to unknown wages
- references the period can't see, with a hint
- cycles (`A → B → A`)
- a loop variable named like a wage (e.g. `DAILY_OT.exists(ATTENDANCE, ...)`), which would hide that wage inside the loop
- invalid names or periods
- duplicate names

Some mistakes are invisible to type checking and only show up when an expression runs, such as `duration("8x")` or `attendance_between("22:00", "6am")`. Two further checks catch them at load time:
- **Literal calls.** Every function call whose arguments are all literals is evaluated on its own, **in every branch**, so `holiday ? duration("8x") : ...` is caught even though the dry run's sample day is not a holiday.
- **Dry run.** Each whole rule is run once against sample values, which catches the rest of the evaluated path.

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
$ java -jar target/time-evaluation-engine.jar --rules examples/rules-all.yaml --input examples/input-scenario5.yaml \
       --columns ATTENDANCE,DAILY_OT,WEEKLY_OT,DAILY_OT_TOTAL
DAY         ATTENDANCE  DAILY_OT
2026-12-07         10h        2h
2026-12-08         10h        2h
...
2026-12-19          4h         -
2026-12-20           -         -

WEEK      WEEKLY_OT  DAILY_OT_TOTAL
2026-W50          -              4h      <- example A: 4h daily, 0h weekly
2026-W51         4h              2h      <- example B: 2h daily, 4h weekly
```

## The five scenarios

All five are covered by [`examples/rules-all.yaml`](examples/rules-all.yaml) and tested in `TimeEvaluatorTest` and `ExamplesEndToEndTest`.

| # | Requirement | Rule |
|---|---|---|
| 1 | Attendance, excluding gaps | `ATTENDANCE: attendance` |
| 2 | Daily overtime, minimum zero | `max(duration("0s"), ATTENDANCE - expected)` ([rules-expected-ot.yaml](examples/rules-expected-ot.yaml)), or a fixed threshold `- duration("8h")` |
| 3 | Time outside the expected window | `attendance_outside_window` |
| 4 | Sunday vs. holiday work; holiday wins | `HOLIDAY_WORK when: holiday`, `SUNDAY_WORK when: weekday == "SUN"`, `exclusive: [[HOLIDAY_WORK, SUNDAY_WORK]]` |
| 5 | Weekly overtime reduced by daily overtime | `WEEKLY_OT_RAW` (hidden), then `max(duration("0s"), WEEKLY_OT_RAW - sum(DAILY_OT))` |

[`examples/rules-extended.yaml`](examples/rules-extended.yaml) adds wages **by configuration only**: night work, a 25% night premium, holiday night work, Saturday work, undertime, hours on long days, and a split of one day's hours between two wages (holiday pay for the first 8h, Sunday pay beyond that). They are deliberately listed out of dependency order.

| Example input | Shows |
|---|---|
| `input-basic.yaml` | gaps, time before and after the window, a part-time day, early and late shifts |
| `input-sunday-holiday.yaml` | an ordinary Sunday, weekday holidays, Sunday holidays (short and over 8h) |
| `input-scenario5.yaml` / `.json` | examples A and B as two consecutive weeks |
| `input-scenario5-template.yaml` | the same, with a weekly template instead of listing every day |

## Design

```
timeeval
├── rules/      generic rule core: knows nothing about attendance
│   ├── RuleDefinition, RuleEnvironment      what a domain supplies (variables, functions, types per scope)
│   ├── RuleSetCompiler                      CEL compile + type check, dependencies, literal checks, dry run, all problems at once
│   ├── RuleGraph                            dependency ordering (Kahn) and cycle reporting
│   └── CompiledRule(Set), StructuredFiles   executable rules; YAML/JSON reading
├── time/       the time-evaluation domain
│   ├── TimeRuleEnvironment                  DAY/WEEK/MONTH vocabulary, sum/max/min/*, attendance_between
│   ├── TimeEvaluator                        the DAY → WEEK → MONTH passes
│   ├── TimeMath                             interval totals and clipping to a window or range
│   ├── InputLoader, WageRules               validated input; wage rule files
│   └── model/                               Day, TimeRange, Period, PeriodKey, WageResult
├── TimeEvaluationEngine                     library facade
└── Main, ResultFormatter                    CLI, table and JSON output
```

**Three layers.**
1. The **rule core** (`rules/`) is generic. It compiles, checks and orders named CEL rules in scopes.
2. The **domain** (`time/`) defines the vocabulary: which variables and functions exist in each period, and how periods are evaluated.
3. **Rules** are configuration.

`RuleCoreReuseTest` drives the same core with an unrelated SLA-ticket domain, with no change to `rules/`.

**Why CEL instead of a hand-written expression language.**
- It is typed and checked before evaluation, so mistakes surface when the file loads.
- It is sandboxed: rules cannot run arbitrary code or loop forever.
- It is standardized and maintained, with Go, C++ and JS implementations.
- It can be extended with custom functions and operator overloads.

A small CEL test (`CelSpikeTest`) confirmed every CEL feature the engine relies on before the rest was built on it. Alternatives considered:
- **JEXL:** untyped, so errors would only appear at runtime.
- **SpEL/MVEL:** they can call arbitrary Java methods, which is hard to sandbox.
- **Drools:** a heavy rules engine with salience-based ordering, a poor fit for period aggregation.

No library covers the time domain itself (intervals, Monday–Sunday weeks, reconciliation), so that part is our own code.

**Why DAY wages are lists in WEEK and MONTH rules.** Aggregation stays explicit (`sum(DAILY_OT)`). Using a daily value as if it were weekly becomes a **type error caught at load time**. CEL's list macros (`exists`, `filter`, `size`) also work on the lists for free.

## Assumptions
- One employee. Intervals are valid, don't overlap, and stay within a single day. Minute precision.
- Weeks run Monday–Sunday and are labelled by ISO week-based year (Mon 2026-12-28 to Sun 2027-01-03 is `2026-W53`). Months are calendar months.
- Periods are evaluated over the days present in the input. A week or month that isn't fully covered is still evaluated, but flagged `partial`.
- A day without an expected window has **all** its attendance outside the window. On such days, inside-window attendance is 0.
- Wage values may be negative if a rule allows it (for example a monthly balance). Rules clamp with `max(duration("0s"), …)` where needed.
- Scaling (`d * 1.5`) rounds to the nearest whole minute.

## Trade-offs
- **CEL syntax.** CEL is more verbose than a custom language: `duration("8h")` rather than `8h`, and `&&`/`!` rather than `and`/`not`. In exchange, users get a documented standard, and we maintain no parser. CEL also pulls in protobuf and Guava, so the runnable jar is about 10 MB.
- **Exclusivity is "first non-zero wins", per period.** Groups decide which wage is paid; they don't split time between wages. If a business rule needs part of a day as one wage and the rest as another (e.g. holiday hours up to 8h, Sunday hours beyond), that is written as expressions, not as a group: see `HOLIDAY_WORK` and `SUNDAY_WORK` in [rules-extended.yaml](examples/rules-extended.yaml). A negative value counts as non-zero.
- **WEEK wages are not visible in MONTH rules.** Weeks cross month boundaries, so a weekly value has no single correct month. Monthly totals are built from DAY wages, which always belong to exactly one month. Attributing weekly values by week start or by day share would be possible, but would hide a business decision inside the engine.
- **Only durations as results.** Every `expr` must produce a duration, which matches the definition of a wage. The generic core supports a different result type per scope, if another domain needs one.
- **Values built at runtime are not checked at load time.** Literal arguments are checked in every branch, but a duration built from a computed string (e.g. `duration(string(x) + "h")`) can only fail during evaluation. It is then reported with the rule's name.

## Not done / possible extensions
- **Intervals across midnight** (one 22:00–06:00 shift spanning two dates). Today such a shift is two intervals on two dates.
- **Multiple employees.** The model would gain an employee id, and evaluation would group by it.
- **Attributing weekly wages to months**, if the business defines a rule for it.
- **A field schema in configuration**, so that simple domains could declare their input fields in YAML and need no Java at all. Today, a new domain implements `RuleEnvironment` (see `RuleCoreReuseTest`).
- A REST API or GUI. The library facade makes either a thin layer.
- Rounding rules (e.g. to 15 minutes), and break deductions as built-in functions.
