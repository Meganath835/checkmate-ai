package com.checkmateai.progress;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.checkmateai.intelligence.PatternRates.Count;
import com.checkmateai.progress.ProgressService.Trend;

class ProgressTrendTest {

    @Test
    void refusesToClaimATrendWithTooLittleData() {
        assertThat(ProgressService.trend(2, new Count(5, 100, 2), 5, new Count(1, 100, 1))).isEqualTo(Trend.INSUFFICIENT_DATA);
        assertThat(ProgressService.trend(5, new Count(5, 10, 3), 5, new Count(1, 100, 1))).isEqualTo(Trend.INSUFFICIENT_DATA);
    }

    @Test
    void comparesRatesNotRawCounts() {
        // Raw counts rise (4 -> 6) but opportunities tripled: the rate fell from 4% to 2%.
        assertThat(ProgressService.trend(5, new Count(4, 100, 3), 5, new Count(6, 300, 4))).isEqualTo(Trend.IMPROVING);
        assertThat(ProgressService.trend(5, new Count(4, 100, 3), 5, new Count(8, 100, 4))).isEqualTo(Trend.WORSENING);
        assertThat(ProgressService.trend(5, new Count(4, 100, 3), 5, new Count(4, 110, 3))).isEqualTo(Trend.STABLE);
    }
}
