# Design

A short account of the design, assumptions and trade-offs. Setup, input and output formats, and how to write rules are in the [README](README.md).

## Overview

```
timeeval
├── rules/   generic rule core: compiles, type-checks, orders and validates named CEL rules; knows nothing about time
├── time/    the time domain: DAY/WEEK/MONTH vocabulary, input loading, the DAY → WEEK → MONTH passes
└── Main, TimeEvaluationEngine     CLI and library facade
```

1. The **rule core** handles everything that is about rules: CEL compilation, dependencies, ordering, cycles, exclusive groups and load-time errors. Keeping it separate keeps CEL plumbing out of the time logic. `RuleCoreReuseTest` drives it with an unrelated domain, which shows the boundary is real.
2. The **time domain** says which values and functions exist in each period, and runs the periods.
3. **Rules** are configuration. A new wage, threshold or combination is a YAML entry, not new code.

## The five scenarios

All five are in [`examples/rules-all.yaml`](examples/rules-all.yaml) and tested in `TimeEvaluatorTest` and `ExamplesEndToEndTest`.

| # | Requirement | Rule |
|---|---|---|
| 1 | Attendance, excluding gaps | `ATTENDANCE: attendance` |
| 2 | Daily overtime above the expected duration, minimum zero | `max(duration("0s"), ATTENDANCE - expected)`, Mon–Fri |
| 3 | Time outside the expected window | `attendance_outside_window` |
| 4 | Sunday vs. holiday work; holiday wins | `HOLIDAY_WORK when: holiday`, `SUNDAY_WORK when: weekday == "SUN"`, `exclusive: [[HOLIDAY_WORK, SUNDAY_WORK]]` |
| 5 | Weekly overtime reduced by daily overtime | hidden `WEEKLY_OT_RAW`, then `max(duration("0s"), WEEKLY_OT_RAW - sum(DAILY_OT))` |

## Key decisions

- **CEL as the rule language.** It is typed, so mistakes are found when the rules load, not during evaluation. It is sandboxed: no arbitrary code and no endless loops. It is a maintained standard, so there is no parser of our own. JEXL is untyped, SpEL/MVEL can call arbitrary Java, and Drools is heavy and a poor fit for period aggregation.
- **DAY wages are lists in WEEK and MONTH rules.** Aggregation is explicit (`sum(DAILY_OT)`), and using a daily value as if it were weekly is a type error at load time.
- **Built-in time primitives, rules on top.** Summing intervals and clipping them to the day's window are done in Java and exposed as `attendance`, `attendance_inside_window` and `attendance_outside_window`, much as `sum` is a built-in function. Rules combine these values freely, but they don't see raw intervals. So a new time *range*, such as night work from 22:00 to 06:00, needs a new built-in (see Not done).
- **Exclusive groups for precedence.** In `[HOLIDAY_WORK, SUNDAY_WORK]`, the first wage whose `when` holds is paid, and the others are 0 for that day, week or month. This follows the scenario's wording ("if a day is both"): a holiday wage that comes to 0 still suppresses the Sunday wage. Every member but the last must have a `when`, which is checked at load time. Writing `&& !holiday` by hand also works, but with more wages every lower one has to negate every higher one, and forgetting one silently pays twice. A suppressed wage is 0 everywhere: in the output, in other rules, and in weekly sums.

## Assumptions

- One employee. Intervals are valid, don't overlap, and stay within one day. Minute precision.
- Weeks run Monday–Sunday and are labelled by ISO week (`2026-W53` can contain January days). Months are calendar months.
- A day without a window has all its attendance outside the window.
- Wages are independent measures and may overlap: hours on a holiday weekday, where 0h is expected, count as both `HOLIDAY_WORK` and `DAILY_OT`. Only an exclusive group stops two wages from being paid for the same time. A rule author who wants otherwise adds `&& !holiday` to `DAILY_OT`.
- Wages may be negative if a rule allows it (e.g. a monthly balance). Rules clamp with `max(duration("0s"), …)` where needed.

## Trade-offs

- **Partial periods are evaluated, not hidden.** A week or month the input doesn't fully cover is still computed, against the same thresholds, and marked `(partial)`. Whether to suppress or prorate is a business decision, so it belongs in a rule, e.g. `when: '!partial'` on `WEEKLY_OT`.
- **WEEK wages are not visible in MONTH rules.** Weeks cross month boundaries, so a weekly value has no single month. Monthly totals are built from DAY wages.
- **Load-time checks cover one path.** Each rule is dry-run once against sample values to catch runtime-only errors such as `duration("8x")`. A mistake in a branch those values don't reach is found at evaluation and reported with the rule's name. A check of every branch was built and then removed to keep the compiler simple.
- **The weekly template is an optional convenience.** Daily information can be given once per weekday, plus holidays and exceptions. It also means days without attendance exist, so weeks are complete. The plain per-date list still works, and a test checks that both give the same results.
- **CEL is verbose** (`duration("8h")`, `&&`), and its dependencies make the jar about 10 MB.
- **Only durations as results**, matching the definition of a wage. The core supports other result types per scope.

## Not done

- Arbitrary time ranges as functions, e.g. `total(clip(intervals, "22:00-06:00"))` for night work, and intervals across midnight.
- Multiple employees: an employee id, with evaluation grouped by it.
- Attributing weekly wages to months, once the business defines how.
- Rounding and break deductions as built-in functions; multiplying durations for premiums.
- JSON input and output, and a REST API or GUI. The library facade makes each a thin layer.
