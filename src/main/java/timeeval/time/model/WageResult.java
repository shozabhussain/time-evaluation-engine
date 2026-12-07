package timeeval.time.model;

import java.time.Duration;

/**
 * One output wage: a named duration for a day, week or month.
 *
 * @param partial true when the input did not cover every day of the week or month
 */
public record WageResult(PeriodKey period, String wage, Duration value, boolean partial) {
}
